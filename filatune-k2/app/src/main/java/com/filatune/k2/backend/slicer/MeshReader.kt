package com.filatune.k2.backend.slicer

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.coroutines.cancellation.CancellationException
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Kesalahan membaca file model; pesan ditampilkan langsung ke pengguna. */
class MeshFormatException(message: String) : Exception(message)

/** Format file model yang terbaca dari isinya. */
enum class ModelFormat(val ext: String, val label: String) {
    STL_BINARY("stl", "STL biner"),
    STL_ASCII("stl", "STL ASCII"),
    OBJ("obj", "OBJ"),
    THREE_MF("3mf", "3MF"),
}

/** Tahap membaca: lintasan pertama, atau lintasan penyederhanaan untuk model yang melebihi anggaran memori. */
enum class LoadPhase { READ, SIMPLIFY }

/**
 * Hasil membaca file model. [sourceTriangles] = jumlah segitiga di file. Model yang lebih detail dari anggaran
 * memori disederhanakan saat dibaca; [deviation] = batas pergeseran titik akibatnya (mm), null bila mesh utuh;
 * [meanError] = jarak rata-rata titik baru ke permukaan asli (mm).
 */
class MeshLoad(val mesh: Mesh, val format: ModelFormat, val sourceTriangles: Long, val deviation: Double?, val meanError: Double? = null) {
    val simplified: Boolean get() = deviation != null
}

/**
 * Membaca STL (biner & ASCII), 3MF, dan OBJ menjadi [Mesh] secara streaming: file tidak pernah dimuat utuh ke memori,
 * jadi ukurannya tidak dibatasi. Model hingga [defaultBudget] segitiga dibaca utuh; model yang lebih detail
 * disederhanakan saat dibaca ([VertexClusterer]) sehingga memori tetap sebanding dengan anggaran, bukan dengan file.
 * Satuan diasumsikan milimeter seperti di Creality Print (3MF mengikuti atribut unit).
 */
object MeshReader {
    /** Anggaran terkecil saat memori ponsel habis dan pembacaan diulang dengan anggaran lebih kecil. */
    const val MIN_BUDGET = 200_000
    const val MAX_BUDGET = 2_000_000

    /**
     * Segitiga yang disimpan utuh, menurut memori aplikasi: ± 100 byte per segitiga selama membaca, men-slice, dan
     * menampilkan, dengan sisa untuk bagian lain aplikasi (heap 256 MB → ± 1 juta, 512 MB → 2 juta).
     */
    fun defaultBudget(): Int = (Runtime.getRuntime().maxMemory() / 256).coerceIn(2L * MIN_BUDGET, MAX_BUDGET.toLong()).toInt()

    /**
     * Baca [file] ([fileName] menentukan nama mesh & membantu mengenali format). [progress] dipanggil dari thread
     * pembaca (± setiap 1%) dan boleh melempar CancellationException untuk membatalkan. Bila memori habis, pembacaan
     * diulang dengan anggaran setengahnya.
     */
    fun read(
        file: File,
        fileName: String = file.name,
        budget: Int = defaultBudget(),
        progress: (LoadPhase, Float) -> Unit = { _, _ -> },
    ): MeshLoad {
        var b = budget
        while (true) {
            try {
                return read(Source(file.length(), file) { FileInputStream(file) }, fileName, b, progress)
            } catch (e: OutOfMemoryError) {
                if (b / 2 < MIN_BUDGET) throw e
                b /= 2
            }
        }
    }

    /** Model kecil yang sudah ada di memori (model contoh, tes). */
    fun read(fileName: String, bytes: ByteArray): Mesh =
        read(Source(bytes.size.toLong(), null) { ByteArrayInputStream(bytes) }, fileName, defaultBudget()) { _, _ -> }.mesh

    /** Isi file model; [file] ada bila isinya di disk (3MF lalu dibaca lewat ZipFile, yang mendukung semua jenis zip). */
    private class Source(val length: Long, val file: File?, val open: () -> InputStream)

    private fun read(src: Source, fileName: String, budget: Int, progress: (LoadPhase, Float) -> Unit): MeshLoad {
        val name = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "model" }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val head = ByteArray(1024)
        val headLen = src.open().use { readUpTo(it, head) }
        val format = detect(head, headLen, src.length, ext)
        if (format == ModelFormat.THREE_MF) return read3mf(src, name, budget, progress)
        val expected = if (format == ModelFormat.STL_BINARY) binaryCount(head, headLen, src.length) else -1L
        val emit: (TriangleSink, LoadPhase) -> Unit = { sink, phase ->
            counting(src, phase, progress).use { input ->
                when (format) {
                    ModelFormat.STL_BINARY -> readBinaryStl(input, expected, sink)
                    ModelFormat.STL_ASCII -> readAsciiStl(input, sink)
                    else -> readObj(input, sink)
                }
            }
        }
        val col = Collector(budget, expected)
        emit(col, LoadPhase.READ)
        return finish(name, format, col.stats, budget, if (col.complete) col.toArray() else null) { emit(it, LoadPhase.SIMPLIFY) }
    }

    /** Mesh utuh bila [whole] ada; selain itu disederhanakan dari segitiga yang dikirim ulang oleh [again]. */
    private fun finish(name: String, format: ModelFormat, stats: MeshStats, budget: Int, whole: FloatArray?, again: (TriangleSink) -> Unit): MeshLoad {
        if (stats.count == 0L) throw MeshFormatException("Model tidak berisi segitiga.")
        if (whole != null) return MeshLoad(Mesh(name, whole), format, stats.count, null)
        val r = MeshSimplifier.simplify(stats, budget, emit = again)
        if (r.tris.isEmpty()) throw MeshFormatException("Model menjadi kosong setelah disederhanakan.")
        return MeshLoad(Mesh(name, r.tris), format, stats.count, r.maxDeviation, r.meanError)
    }

    private fun counting(src: Source, phase: LoadPhase, progress: (LoadPhase, Float) -> Unit): InputStream =
        CountingInput(src.open(), 0, src.length) { progress(phase, it) }

    // ---------- Pengenalan format ----------

    private fun detect(head: ByteArray, n: Int, length: Long, ext: String): ModelFormat = when {
        n >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> ModelFormat.THREE_MF
        ext == "obj" -> ModelFormat.OBJ
        ext == "3mf" -> throw MeshFormatException("File 3MF rusak (bukan arsip zip).")
        n >= 84 && 84L + binaryDeclared(head) * 50L == length -> ModelFormat.STL_BINARY
        looksAscii(head, n) && String(head, 0, min(n, 512), Charsets.US_ASCII).trimStart().startsWith("solid", ignoreCase = true) -> ModelFormat.STL_ASCII
        looksAscii(head, n) && ext != "stl" -> ModelFormat.OBJ
        length >= 84 -> ModelFormat.STL_BINARY
        else -> throw MeshFormatException("Format file tidak dikenali. Gunakan STL, 3MF, atau OBJ.")
    }

    private fun binaryDeclared(head: ByteArray): Long = ByteBuffer.wrap(head, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

    /** Segitiga di STL biner: jumlah di header, dibatasi data yang benar-benar ada. */
    private fun binaryCount(head: ByteArray, n: Int, length: Long): Long {
        if (n < 84) throw MeshFormatException("STL biner kosong atau terpotong.")
        val count = min(binaryDeclared(head), (length - 84) / 50)
        if (count <= 0) throw MeshFormatException("STL biner kosong atau terpotong.")
        return count
    }

    private fun looksAscii(bytes: ByteArray, n: Int): Boolean {
        for (i in 0 until n) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0 || b < 9 || b in 14..31) return false
        }
        return true
    }

    // ---------- STL ----------

    private fun readBinaryStl(input: InputStream, count: Long, sink: TriangleSink) {
        readFully(input, ByteArray(84), 84)
        val per = 4096
        val chunk = ByteArray(50 * per)
        val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
        val t = FloatArray(9)
        var left = count
        while (left > 0) {
            val k = min(per.toLong(), left).toInt()
            readFully(input, chunk, k * 50)
            for (i in 0 until k) {
                val p = i * 50 + 12 // lewati normal; arah dihitung dari urutan titik
                for (j in 0..8) t[j] = bb.getFloat(p + j * 4)
                sink.add(t)
            }
            left -= k
        }
    }

    private fun readAsciiStl(input: InputStream, sink: TriangleSink) {
        val tokens = Tokens(input)
        val t = FloatArray(9)
        var k = 0
        while (tokens.next()) {
            if (!tokens.isWord("vertex")) continue
            for (j in 0..2) {
                if (!tokens.next()) throw MeshFormatException("STL ASCII terpotong (segitiga tidak lengkap).")
                t[k * 3 + j] = tokens.number().toFloat()
            }
            if (++k == 3) {
                sink.add(t)
                k = 0
            }
        }
        if (k != 0) throw MeshFormatException("STL ASCII terpotong (segitiga tidak lengkap).")
    }

    // ---------- OBJ ----------

    private fun readObj(input: InputStream, sink: TriangleSink) {
        val lines = Lines(input)
        val verts = FloatChunks()
        var face = IntArray(16)
        val t = FloatArray(9)
        while (lines.next()) {
            val b = lines.line
            val n = lines.len
            var i = 0
            while (i < n && isBlank(b[i])) i++
            if (i + 1 >= n || !isBlank(b[i + 1])) continue
            when (b[i]) {
                'v'.code.toByte() -> {
                    i += 2
                    for (k in 0..2) {
                        while (i < n && isBlank(b[i])) i++
                        val s = i
                        while (i < n && !isBlank(b[i])) i++
                        if (s == i) throw MeshFormatException("Baris v OBJ tidak valid: ${lines.text()}")
                        verts.add(Numbers.parse(b, s, i).toFloat())
                    }
                }
                'f'.code.toByte() -> {
                    i += 2
                    var m = 0
                    val count = verts.size / 3
                    while (true) {
                        while (i < n && isBlank(b[i])) i++
                        if (i >= n) break
                        val s = i
                        while (i < n && !isBlank(b[i])) i++
                        var e = s
                        while (e < i && b[e] != '/'.code.toByte()) e++
                        val idx = Numbers.parseInt(b, s, e) ?: throw MeshFormatException("Indeks face OBJ tidak valid: ${lines.text()}")
                        val r = if (idx < 0) count + idx else idx - 1
                        if (r !in 0 until count) throw MeshFormatException("Face OBJ menunjuk vertex yang tidak ada.")
                        if (m == face.size) face = face.copyOf(m * 2)
                        face[m++] = r
                    }
                    for (k in 1 until m - 1) {
                        put(verts, face[0], t, 0); put(verts, face[k], t, 3); put(verts, face[k + 1], t, 6)
                        sink.add(t)
                    }
                }
            }
        }
    }

    private fun put(verts: FloatChunks, v: Int, t: FloatArray, o: Int) {
        t[o] = verts[v * 3]; t[o + 1] = verts[v * 3 + 1]; t[o + 2] = verts[v * 3 + 2]
    }

    private fun isBlank(c: Byte) = c == ' '.code.toByte() || c == '\t'.code.toByte()

    // ---------- 3MF ----------

    /** Objek 3MF: ukuran & luas di ruang objek, komponen, dan (selama masih dalam anggaran) titik & segitiganya. */
    private class Obj3mf {
        var triangles = 0L
        var area = 0.0
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        val components = ArrayList<Pair<String, DoubleArray>>()
        var verts: FloatChunks? = null
        var tris: IntList? = null
    }

    /**
     * 3MF: model utama (3D/3dmodel.model) bisa merujuk objek di file .model lain lewat atribut p:path (format proyek
     * Creality Print/Orca/Bambu). Lintasan pertama membaca struktur (objek, komponen, item, unit) dan, selama masih
     * dalam anggaran, titik & segitiganya. Model yang lebih detail dibaca lagi per objek sambil disederhanakan, jadi
     * yang ditahan di memori hanya titik satu objek.
     */
    private fun read3mf(src: Source, name: String, budget: Int, progress: (LoadPhase, Float) -> Unit): MeshLoad {
        val objects = LinkedHashMap<String, Obj3mf>()
        val itemsByPath = HashMap<String, MutableList<Pair<String, DoubleArray>>>()
        val unitByPath = HashMap<String, Double>()
        val paths = ArrayList<String>()
        var keep = true
        var stored = 0L
        fun drop() {
            keep = false
            objects.values.forEach { it.verts = null; it.tris = null }
        }
        forEachModel(src, LoadPhase.READ, progress) { path ->
            paths += path
            object : DefaultHandler() {
                var cur: Obj3mf? = null
                var verts: FloatChunks? = null
                var tris: IntList? = null
                val t = FloatArray(9)

                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    when (qName.substringAfter(':')) {
                        "model" -> unitByPath[path] = unitToMm(attrs.getValue("unit"))
                        "object" -> {
                            cur = Obj3mf().also { objects[key(path, attrs.getValue("id") ?: "")] = it }
                            verts = FloatChunks()
                            tris = if (keep) IntList(1024) else null
                        }
                        "vertex" -> {
                            val o = cur ?: return
                            val x = attrs.num("x"); val y = attrs.num("y"); val z = attrs.num("z")
                            verts!!.add(x); verts!!.add(y); verts!!.add(z)
                            o.minX = min(o.minX, x.toDouble()); o.maxX = max(o.maxX, x.toDouble())
                            o.minY = min(o.minY, y.toDouble()); o.maxY = max(o.maxY, y.toDouble())
                            o.minZ = min(o.minZ, z.toDouble()); o.maxZ = max(o.maxZ, z.toDouble())
                        }
                        "triangle" -> {
                            val o = cur ?: return
                            val v = verts!!
                            val a = attrs.int("v1"); val b = attrs.int("v2"); val c = attrs.int("v3")
                            vertexAt(v, a, t, 0); vertexAt(v, b, t, 3); vertexAt(v, c, t, 6)
                            o.area += MeshStats.triangleArea(t)
                            o.triangles++
                            tris?.let { list ->
                                list.add(a); list.add(b); list.add(c)
                                if (++stored > budget) {
                                    drop()
                                    tris = null
                                }
                            }
                        }
                        "component" -> cur?.components?.add(key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform")))
                        "item" -> itemsByPath.getOrPut(path) { mutableListOf() } += key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform"))
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (qName.substringAfter(':') != "object") return
                    cur?.let { o ->
                        if (keep && tris != null) {
                            o.verts = verts
                            o.tris = tris
                        }
                    }
                    cur = null; verts = null; tris = null
                }
            }
        }
        val rootPath = paths.firstOrNull { it.equals("/3D/3dmodel.model", ignoreCase = true) }
            ?: paths.firstOrNull { it.contains("3dmodel", ignoreCase = true) }
            ?: paths.firstOrNull()
            ?: throw MeshFormatException("File 3MF tidak berisi 3D/3dmodel.model.")
        val unitScale = unitByPath[rootPath] ?: 1.0
        val items = itemsByPath[rootPath].orEmpty()
        // Setiap objek bersegitiga beserta semua transform dunianya (item × komponen bersarang × satuan).
        val instances = LinkedHashMap<String, MutableList<DoubleArray>>()
        var instanceCount = 0
        fun expand(id: String, m: DoubleArray, depth: Int) {
            if (depth > 16) throw MeshFormatException("Komponen 3MF bersarang terlalu dalam.")
            val o = objects[id] ?: throw MeshFormatException("3MF menunjuk objek ${id.substringAfter('#')} yang tidak ada.")
            if (o.triangles > 0) {
                if (++instanceCount > MAX_3MF_INSTANCES) throw MeshFormatException("3MF berisi terlalu banyak salinan objek.")
                instances.getOrPut(id) { mutableListOf() } += m
            }
            o.components.forEach { (cid, cm) -> expand(cid, multiply(m, cm), depth + 1) }
        }
        val roots = items.ifEmpty { objects.keys.filter { it.startsWith("$rootPath#") }.map { it to IDENTITY } }
        val unit = doubleArrayOf(unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0)
        roots.forEach { (id, m) -> expand(id, multiply(unit, m), 0) }

        val stats = MeshStats()
        for ((id, list) in instances) {
            val o = objects.getValue(id)
            for (m in list) stats.include(transformedBounds(o, m), o.triangles, o.area * areaScale(m))
        }
        val t = FloatArray(9)
        val fromMemory: (TriangleSink) -> Unit = { sink ->
            for ((id, list) in instances) {
                val o = objects.getValue(id)
                val v = o.verts!!
                val tr = o.tris!!
                var k = 0
                while (k < tr.size) {
                    for (m in list) {
                        for (j in 0..2) transformVertex(v, tr[k + j], m, t, j * 3)
                        sink.add(t)
                    }
                    k += 3
                }
            }
        }
        val inMemory = keep && instances.keys.all { objects.getValue(it).tris != null }
        val again: (TriangleSink) -> Unit = if (inMemory) fromMemory else { sink -> stream3mf(src, instances, sink, progress) }
        if (stats.count <= budget) {
            val col = Collector(budget, stats.count)
            again(col)
            return finish(name, ModelFormat.THREE_MF, col.stats, budget, col.toArray()) { }
        }
        return finish(name, ModelFormat.THREE_MF, stats, budget, null, again)
    }

    /** Lintasan kedua 3MF: titik satu objek ditahan, setiap segitiganya dikirim untuk setiap salinan objek itu. */
    private fun stream3mf(src: Source, instances: Map<String, List<DoubleArray>>, sink: TriangleSink, progress: (LoadPhase, Float) -> Unit) {
        forEachModel(src, LoadPhase.SIMPLIFY, progress) { path ->
            object : DefaultHandler() {
                var list: List<DoubleArray>? = null
                var verts: FloatChunks? = null
                val t = FloatArray(9)

                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    when (qName.substringAfter(':')) {
                        "object" -> {
                            list = instances[key(path, attrs.getValue("id") ?: "")]
                            verts = if (list != null) FloatChunks() else null
                        }
                        "vertex" -> verts?.let { v -> v.add(attrs.num("x")); v.add(attrs.num("y")); v.add(attrs.num("z")) }
                        "triangle" -> {
                            val v = verts ?: return
                            val a = attrs.int("v1"); val b = attrs.int("v2"); val c = attrs.int("v3")
                            for (m in list!!) {
                                transformVertex(v, a, m, t, 0); transformVertex(v, b, m, t, 3); transformVertex(v, c, m, t, 6)
                                sink.add(t)
                            }
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (qName.substringAfter(':') == "object") {
                        list = null
                        verts = null
                    }
                }
            }
        }
    }

    /** Baca setiap file .model di arsip 3MF secara berurutan dengan handler dari [handlerFor] (argumen: path entri). */
    private fun forEachModel(src: Source, phase: LoadPhase, progress: (LoadPhase, Float) -> Unit, handlerFor: (String) -> DefaultHandler) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        fun isModel(name: String, dir: Boolean) = !dir && name.endsWith(".model", ignoreCase = true)
        fun parse(input: InputStream, name: String) = factory.newSAXParser().parse(input, handlerFor("/" + name.trimStart('/')))
        try {
            val file = src.file
            if (file != null) {
                ZipFile(file).use { zip ->
                    val entries = zip.entries().toList().filter { isModel(it.name, it.isDirectory) }
                    val total = entries.sumOf { max(it.size, 0L) }
                    var base = 0L
                    for (e in entries) {
                        CountingInput(zip.getInputStream(e), base, total) { progress(phase, it) }.use { parse(it, e.name) }
                        base += max(e.size, 0L)
                    }
                }
            } else {
                ZipInputStream(counting(src, phase, progress)).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (!isModel(e.name, e.isDirectory)) continue
                        // Parser menutup stream di akhir dokumen; arsipnya harus tetap terbuka untuk entri berikutnya.
                        parse(object : FilterInputStream(zip) { override fun close() {} }, e.name)
                    }
                }
            }
        } catch (e: Exception) {
            throw translate3mf(e)
        }
    }

    private fun translate3mf(e: Throwable): Throwable = when (e) {
        is MeshFormatException, is CancellationException -> e
        is SAXException -> e.exception?.let { translate3mf(it) } ?: MeshFormatException("XML 3MF tidak valid: ${e.message}")
        is ZipException -> MeshFormatException("File 3MF rusak: ${e.message}")
        is EOFException -> MeshFormatException("File 3MF terpotong.")
        is IOException -> e
        else -> MeshFormatException("XML 3MF tidak valid: ${e.message}")
    }

    private fun key(path: String, id: String) = "$path#$id"

    private fun vertexAt(v: FloatChunks, i: Int, t: FloatArray, o: Int) {
        if (i < 0 || i * 3 + 2 >= v.size) throw MeshFormatException("Segitiga 3MF menunjuk vertex yang tidak ada.")
        t[o] = v[i * 3]; t[o + 1] = v[i * 3 + 1]; t[o + 2] = v[i * 3 + 2]
    }

    /** Transform 3MF (baris vektor): x' = m0·x + m3·y + m6·z + m9, dst. */
    private fun transformVertex(v: FloatChunks, i: Int, m: DoubleArray, t: FloatArray, o: Int) {
        if (i < 0 || i * 3 + 2 >= v.size) throw MeshFormatException("Segitiga 3MF menunjuk vertex yang tidak ada.")
        val x = v[i * 3].toDouble(); val y = v[i * 3 + 1].toDouble(); val z = v[i * 3 + 2].toDouble()
        t[o] = (m[0] * x + m[3] * y + m[6] * z + m[9]).toFloat()
        t[o + 1] = (m[1] * x + m[4] * y + m[7] * z + m[10]).toFloat()
        t[o + 2] = (m[2] * x + m[5] * y + m[8] * z + m[11]).toFloat()
    }

    /** Kotak pembatas dunia dari 8 sudut kotak objek (sedikit lebih besar dari aslinya bila diputar). */
    private fun transformedBounds(o: Obj3mf, m: DoubleArray): Bounds {
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        for (c in 0 until 8) {
            val x = if (c and 1 == 0) o.minX else o.maxX
            val y = if (c and 2 == 0) o.minY else o.maxY
            val z = if (c and 4 == 0) o.minZ else o.maxZ
            val wx = m[0] * x + m[3] * y + m[6] * z + m[9]
            val wy = m[1] * x + m[4] * y + m[7] * z + m[10]
            val wz = m[2] * x + m[5] * y + m[8] * z + m[11]
            minX = min(minX, wx); maxX = max(maxX, wx)
            minY = min(minY, wy); maxY = max(maxY, wy)
            minZ = min(minZ, wz); maxZ = max(maxZ, wz)
        }
        return Bounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    /** Perkiraan perubahan luas oleh transform (tepat untuk putaran & skala seragam). */
    private fun areaScale(m: DoubleArray): Double {
        val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
        return abs(det).pow(2.0 / 3.0)
    }

    /** Atribut p:path (production extension) menunjuk file .model lain dalam arsip. */
    private fun refPath(attrs: Attributes): String? {
        for (i in 0 until attrs.length) {
            if (attrs.getQName(i).substringAfter(':') == "path") return "/" + attrs.getValue(i).trimStart('/')
        }
        return null
    }

    private fun unitToMm(unit: String?): Double = when (unit?.lowercase()) {
        null, "", "millimeter" -> 1.0
        "micron" -> 0.001
        "centimeter" -> 10.0
        "inch" -> 25.4
        "foot" -> 304.8
        "meter" -> 1000.0
        else -> throw MeshFormatException("Satuan 3MF \"$unit\" tidak dikenal.")
    }

    private const val MAX_3MF_INSTANCES = 100_000

    private val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)

    /** Transform 3MF: "m00 m01 m02 m10 m11 m12 m20 m21 m22 m30 m31 m32" (baris vektor). */
    private fun parseTransform(s: String?): DoubleArray {
        if (s.isNullOrBlank()) return IDENTITY
        val v = s.trim().split(WS).map { it.toDoubleOrNull()?.takeIf { d -> d.isFinite() } ?: throw MeshFormatException("Transform 3MF tidak valid.") }
        if (v.size != 12) throw MeshFormatException("Transform 3MF harus 12 angka.")
        return v.toDoubleArray()
    }

    /** Gabungan transform: titik dikali [inner] dulu, lalu [outer]. */
    private fun multiply(outer: DoubleArray, inner: DoubleArray): DoubleArray {
        fun col(m: DoubleArray, r: Int, c: Int) = m[r * 3 + c]
        val out = DoubleArray(12)
        for (r in 0..3) for (c in 0..2) {
            var sum = if (r == 3) col(outer, 3, c) else 0.0
            for (k in 0..2) sum += col(inner, r, k) * col(outer, k, c)
            out[r * 3 + c] = sum
        }
        return out
    }

    /** Angka atribut 3MF; parseFloat langsung (toFloatOrNull memeriksa dengan regex, lambat untuk jutaan titik). */
    private fun Attributes.num(key: String): Float {
        val s = getValue(key) ?: throw MeshFormatException("Atribut $key 3MF tidak ada.")
        val v = try {
            java.lang.Float.parseFloat(s)
        } catch (_: NumberFormatException) {
            throw MeshFormatException("Atribut $key 3MF tidak valid: ${s.take(40)}")
        }
        if (!v.isFinite()) throw MeshFormatException("Atribut $key 3MF tidak valid: ${s.take(40)}")
        return v
    }

    private fun Attributes.int(key: String) = getValue(key)?.toIntOrNull() ?: throw MeshFormatException("Atribut $key 3MF tidak valid.")

    private val WS = Regex("\\s+")

    // ---------- Stream ----------

    private fun readUpTo(input: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int) {
        var n = 0
        while (n < len) {
            val r = input.read(buf, n, len - n)
            if (r < 0) throw MeshFormatException("File terpotong.")
            n += r
        }
    }
}

/** Menyimpan segitiga selama jumlahnya ≤ [budget]; lewat dari itu hanya ringkasannya yang dihitung. */
internal class Collector(private val budget: Int, expected: Long) : TriangleSink {
    val stats = MeshStats()
    private var exact: FloatArray? = if (expected in 1..budget.toLong()) FloatArray((expected * 9).toInt()) else null

    /** Jumlah belum diketahui (STL ASCII, OBJ): simpan dalam blok; sudah pasti melebihi anggaran: tidak disimpan. */
    private var chunks: FloatChunks? = if (exact == null && expected <= budget) FloatChunks() else null
    private var filled = 0

    val complete: Boolean get() = stats.count in 1..budget.toLong()

    override fun add(t: FloatArray) {
        stats.add(t)
        if (stats.count > budget) {
            exact = null
            chunks = null
            return
        }
        val e = exact
        if (e != null && filled + 9 <= e.size) {
            System.arraycopy(t, 0, e, filled, 9)
            filled += 9
            return
        }
        if (e != null) {
            // Lebih banyak dari perkiraan: lanjut di blok.
            chunks = FloatChunks().also { c -> for (i in 0 until filled) c.add(e[i]) }
            exact = null
        }
        chunks?.let { c -> for (j in 0..8) c.add(t[j]) }
    }

    fun toArray(): FloatArray = exact?.let { if (filled == it.size) it else it.copyOf(filled) } ?: chunks!!.toArray()
}

/** Melaporkan bagian [total] yang sudah dibaca, mulai dari [base] (± setiap 1%). */
private class CountingInput(input: InputStream, private val base: Long, private val total: Long, private val report: (Float) -> Unit) : FilterInputStream(input) {
    private var count = 0L
    private var next = 0L
    private val step = max(total / 100, 256L * 1024)

    override fun read(): Int {
        val r = super.read()
        if (r >= 0) moved(1)
        return r
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val r = super.read(b, off, len)
        if (r > 0) moved(r.toLong())
        return r
    }

    override fun skip(n: Long): Long = super.skip(n).also { if (it > 0) moved(it) }

    override fun close() {
        try {
            report(fraction())
        } finally {
            super.close()
        }
    }

    private fun fraction() = if (total > 0) ((base + count).toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f

    private fun moved(n: Long) {
        count += n
        if (count >= next) {
            next = count + step
            report(fraction())
        }
    }
}

/** Token dipisah spasi/baris baru dari stream byte (STL ASCII), tanpa membuat String per baris. */
private class Tokens(private val input: InputStream) {
    private val buf = ByteArray(1 shl 16)
    private var pos = 0
    private var lim = 0
    var tok = ByteArray(64)
        private set
    var len = 0
        private set

    fun next(): Boolean {
        while (true) {
            if (pos >= lim && !fill()) return false
            if ((buf[pos].toInt() and 0xFF) > 0x20) break
            pos++
        }
        len = 0
        while (true) {
            if (pos >= lim && !fill()) break
            val c = buf[pos]
            if ((c.toInt() and 0xFF) <= 0x20) break
            if (len == tok.size) {
                if (len >= MAX_TOKEN) throw MeshFormatException("STL ASCII tidak valid (token terlalu panjang).")
                tok = tok.copyOf(len * 2)
            }
            tok[len++] = c
            pos++
        }
        return true
    }

    fun isWord(w: String): Boolean {
        if (len != w.length) return false
        for (i in 0 until len) if ((tok[i].toInt() or 0x20) != w[i].code) return false
        return true
    }

    fun number(): Double = Numbers.parse(tok, 0, len)

    private fun fill(): Boolean {
        val n = input.read(buf)
        pos = 0
        lim = if (n > 0) n else 0
        return n > 0
    }

    private companion object {
        const val MAX_TOKEN = 1 shl 16
    }
}

/** Baris dari stream byte (OBJ); "\r\n" dan "\n" sama-sama mengakhiri baris. */
private class Lines(private val input: InputStream) {
    private val buf = ByteArray(1 shl 16)
    private var pos = 0
    private var lim = 0
    var line = ByteArray(256)
        private set
    var len = 0
        private set

    fun next(): Boolean {
        len = 0
        var any = false
        while (true) {
            if (pos >= lim) {
                val n = input.read(buf)
                if (n <= 0) return any
                pos = 0
                lim = n
            }
            any = true
            val c = buf[pos++]
            if (c == '\n'.code.toByte()) break
            if (c == '\r'.code.toByte()) continue
            if (len == line.size) {
                if (len >= MAX_LINE) throw MeshFormatException("Baris OBJ terlalu panjang.")
                line = line.copyOf(len * 2)
            }
            line[len++] = c
        }
        return true
    }

    fun text(): String = String(line, 0, min(len, 120), Charsets.UTF_8)

    private companion object {
        const val MAX_LINE = 1 shl 24
    }
}

/** Pengurai angka desimal dari byte tanpa membuat String (jalur cepat; bentuk lain lewat String.toDouble). */
internal object Numbers {
    private val POW10 = DoubleArray(23) { 10.0.pow(it) }

    fun parse(b: ByteArray, s: Int, e: Int): Double {
        var i = s
        var neg = false
        if (i < e && (b[i] == '-'.code.toByte() || b[i] == '+'.code.toByte())) {
            neg = b[i] == '-'.code.toByte()
            i++
        }
        var mant = 0L
        var digits = 0
        var exp = 0
        var any = false
        while (i < e && b[i] in ZERO..NINE) {
            val d = b[i] - ZERO
            if (digits < 18) {
                if (mant != 0L || d != 0) digits++
                mant = mant * 10 + d
            } else {
                exp++
            }
            any = true
            i++
        }
        if (i < e && b[i] == '.'.code.toByte()) {
            i++
            while (i < e && b[i] in ZERO..NINE) {
                val d = b[i] - ZERO
                if (digits < 18) {
                    if (mant != 0L || d != 0) digits++
                    mant = mant * 10 + d
                    exp--
                }
                any = true
                i++
            }
        }
        if (!any) return slow(b, s, e)
        if (i < e && (b[i] == 'e'.code.toByte() || b[i] == 'E'.code.toByte())) {
            i++
            var eneg = false
            if (i < e && (b[i] == '-'.code.toByte() || b[i] == '+'.code.toByte())) {
                eneg = b[i] == '-'.code.toByte()
                i++
            }
            var x = 0
            var ed = false
            while (i < e && b[i] in ZERO..NINE) {
                if (x < 10000) x = x * 10 + (b[i] - ZERO)
                ed = true
                i++
            }
            if (!ed) return slow(b, s, e)
            exp += if (eneg) -x else x
        }
        if (i != e) return slow(b, s, e)
        var v = mant.toDouble()
        v = when {
            exp == 0 || v == 0.0 -> v
            exp in 1..22 -> v * POW10[exp]
            exp in -22..-1 -> v / POW10[-exp]
            else -> v * 10.0.pow(exp)
        }
        if (!v.isFinite()) throw MeshFormatException("Angka tidak valid: ${String(b, s, min(e - s, 40), Charsets.US_ASCII)}")
        return if (neg) -v else v
    }

    /** Bilangan bulat bertanda; null bila bukan angka. */
    fun parseInt(b: ByteArray, s: Int, e: Int): Int? {
        var i = s
        var neg = false
        if (i < e && (b[i] == '-'.code.toByte() || b[i] == '+'.code.toByte())) {
            neg = b[i] == '-'.code.toByte()
            i++
        }
        if (i >= e) return null
        var v = 0L
        while (i < e) {
            val c = b[i]
            if (c !in ZERO..NINE) return null
            v = v * 10 + (c - ZERO)
            if (v > Int.MAX_VALUE) return null
            i++
        }
        return (if (neg) -v else v).toInt()
    }

    private fun slow(b: ByteArray, s: Int, e: Int): Double {
        val text = String(b, s, e - s, Charsets.US_ASCII)
        return text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw MeshFormatException("Angka tidak valid: ${text.take(40)}")
    }

    private const val ZERO = '0'.code.toByte()
    private const val NINE = '9'.code.toByte()
}
