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
        /** File pendamping (mis. .mtl untuk OBJ) menurut nama; bawaan: file di folder yang sama. */
        resource: (String) -> InputStream? = { name -> sibling(file, name)?.let { FileInputStream(it) } },
        progress: (LoadPhase, Float) -> Unit = { _, _ -> },
    ): MeshLoad {
        var b = budget
        while (true) {
            try {
                return read(Source(file.length(), file, resource) { FileInputStream(file) }, fileName, b, progress)
            } catch (e: OutOfMemoryError) {
                if (b / 2 < MIN_BUDGET) throw e
                b /= 2
            }
        }
    }

    /** Model kecil yang sudah ada di memori (model contoh, tes). */
    fun read(fileName: String, bytes: ByteArray, resource: (String) -> InputStream? = { null }): Mesh =
        read(Source(bytes.size.toLong(), null, resource) { ByteArrayInputStream(bytes) }, fileName, defaultBudget()) { _, _ -> }.mesh

    /**
     * Isi file model; [file] ada bila isinya di disk (3MF lalu dibaca lewat ZipFile, yang mendukung semua jenis zip).
     * [resource] membuka file pendamping (MTL) menurut nama.
     */
    private class Source(val length: Long, val file: File?, val resource: (String) -> InputStream?, val open: () -> InputStream)

    /** File bernama [name] (tanpa folder, huruf besar/kecil diabaikan) di folder yang sama dengan [file]. */
    private fun sibling(file: File, name: String): File? {
        val base = name.replace('\\', '/').substringAfterLast('/').trim()
        if (base.isEmpty() || base == "." || base == "..") return null
        val dir = file.absoluteFile.parentFile ?: return null
        File(dir, base).takeIf { it.isFile }?.let { return it }
        return dir.listFiles()?.firstOrNull { it.isFile && it.name.equals(base, ignoreCase = true) }
    }

    private fun read(src: Source, fileName: String, budget: Int, progress: (LoadPhase, Float) -> Unit): MeshLoad {
        val name = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "model" }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val head = ByteArray(1024)
        val headLen = src.open().use { readUpTo(it, head) }
        val format = detect(head, headLen, src.length, ext)
        if (format == ModelFormat.THREE_MF) return read3mf(src, name, budget, progress)
        val expected = if (format == ModelFormat.STL_BINARY) binaryCount(head, headLen, src.length) else -1L
        val table = MaterialTable()
        val emit: (TriangleSink, LoadPhase) -> Unit = { sink, phase ->
            counting(src, phase, progress).use { input ->
                when (format) {
                    ModelFormat.STL_BINARY -> readBinaryStl(input, expected, table, sink)
                    ModelFormat.STL_ASCII -> readAsciiStl(input, sink)
                    else -> readObj(input, table, src.resource, sink)
                }
            }
        }
        val col = Collector(budget, expected)
        emit(col, LoadPhase.READ)
        val whole = if (col.complete) col.toArray() else null
        return finish(name, format, col.stats, budget, whole, col.materials(), table, emptyList()) { emit(it, LoadPhase.SIMPLIFY) }
    }

    /**
     * Mesh utuh bila [whole] ada (warna mentah [wholeMaterials]); selain itu disederhanakan dari segitiga yang dikirim
     * ulang oleh [again]. Warna mentah dijadikan palet lewat [table].
     */
    private fun finish(
        name: String,
        format: ModelFormat,
        stats: MeshStats,
        budget: Int,
        whole: FloatArray?,
        wholeMaterials: IntArray?,
        table: MaterialTable,
        filamentColors: List<Int>,
        again: (TriangleSink) -> Unit,
    ): MeshLoad {
        if (stats.count == 0L) throw MeshFormatException("Model tidak berisi segitiga.")
        if (whole != null) return MeshLoad(Mesh(name, whole, table.resolve(whole, wholeMaterials, filamentColors)), format, stats.count, null)
        val r = MeshSimplifier.simplify(stats, budget, materials = table.size > 1, emit = again)
        if (r.tris.isEmpty()) throw MeshFormatException("Model menjadi kosong setelah disederhanakan.")
        val colors = table.resolve(r.tris, r.materials, filamentColors)
        return MeshLoad(Mesh(name, r.tris, colors), format, stats.count, r.maxDeviation, r.meanError)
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

    /**
     * STL biner. Warna per segitiga di 2 byte atribut, dua konvensi: Materialise (header berisi "COLOR=" + warna
     * bawaan RGBA; bit 15 = 0 berarti segitiga berwarna sendiri, merah di bit 0–4) dan VisCAM/SolidView (bit 15 = 1
     * berarti berwarna, biru di bit 0–4). Komponen 5 bit dilebarkan ke 8 bit.
     */
    private fun readBinaryStl(input: InputStream, count: Long, table: MaterialTable, sink: TriangleSink) {
        val header = ByteArray(84)
        readFully(input, header, 84)
        val text = String(header, 0, 80, Charsets.ISO_8859_1)
        val at = text.indexOf("COLOR=")
        val materialise = at >= 0 && at + 10 <= 80
        val baseKey = if (materialise) {
            val r = header[at + 6].toInt() and 0xFF; val g = header[at + 7].toInt() and 0xFF; val b = header[at + 8].toInt() and 0xFF
            table.color((r shl 16) or (g shl 8) or b)
        } else 0
        val per = 4096
        val chunk = ByteArray(50 * per)
        val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
        val t = FloatArray(9)
        var left = count
        var lastAttr = -1
        var lastKey = 0
        while (left > 0) {
            val k = min(per.toLong(), left).toInt()
            readFully(input, chunk, k * 50)
            for (i in 0 until k) {
                val p = i * 50 + 12 // lewati normal; arah dihitung dari urutan titik
                for (j in 0..8) t[j] = bb.getFloat(p + j * 4)
                val attr = bb.getShort(p + 36).toInt() and 0xFFFF
                val key = if (attr == lastAttr) lastKey else {
                    val valid = if (materialise) attr and 0x8000 == 0 else attr and 0x8000 != 0
                    val k5 = if (!valid) -1 else if (materialise) {
                        (x5(attr) shl 16) or (x5(attr shr 5) shl 8) or x5(attr shr 10)
                    } else {
                        (x5(attr shr 10) shl 16) or (x5(attr shr 5) shl 8) or x5(attr)
                    }
                    (if (k5 < 0) baseKey else table.color(k5)).also { lastAttr = attr; lastKey = it }
                }
                sink.add(t, key)
            }
            left -= k
        }
    }

    /** Komponen warna 5 bit → 8 bit. */
    private fun x5(v: Int): Int = (v and 31).let { (it shl 3) or (it shr 2) }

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
                sink.add(t, 0)
                k = 0
            }
        }
        if (k != 0) throw MeshFormatException("STL ASCII terpotong (segitiga tidak lengkap).")
    }

    // ---------- OBJ ----------

    /**
     * OBJ. Warna: material "usemtl" (warna Kd dari file MTL "mtllib" bila tersedia lewat [resource]), atau warna
     * vertex "v x y z r g b" bila tidak ada usemtl (rata-rata tiga titik, dibulatkan ke 4 bit per komponen).
     */
    private fun readObj(input: InputStream, table: MaterialTable, resource: (String) -> InputStream?, sink: TriangleSink) {
        val lines = Lines(input)
        val verts = FloatChunks()
        var vcolors: IntList? = null
        var face = IntArray(16)
        val t = FloatArray(9)
        val mtl = HashMap<String, Int>()
        var material = 0
        var usesMaterials = false
        while (lines.next()) {
            val b = lines.line
            val n = lines.len
            var i = 0
            while (i < n && isBlank(b[i])) i++
            if (startsWord(b, i, n, "usemtl")) {
                val name = String(b, i + 6, n - i - 6, Charsets.UTF_8).trim()
                usesMaterials = true
                material = if (name.isEmpty()) 0 else table.named(name, mtl[name])
                continue
            }
            if (startsWord(b, i, n, "mtllib")) {
                String(b, i + 6, n - i - 6, Charsets.UTF_8).trim().split(WS).filter { it.isNotEmpty() }.forEach { f ->
                    runCatching { resource(f)?.use { readMtl(it, mtl) } }
                }
                continue
            }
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
                    // Warna vertex (ekstensi umum: tiga angka sesudah posisi, 0..1 atau 0..255).
                    val rgb = DoubleArray(3)
                    var got = 0
                    while (got < 3) {
                        while (i < n && isBlank(b[i])) i++
                        if (i >= n) break
                        val s = i
                        while (i < n && !isBlank(b[i])) i++
                        rgb[got++] = try { Numbers.parse(b, s, i) } catch (_: MeshFormatException) { break }
                    }
                    val index = verts.size / 3 - 1
                    if (got == 3) {
                        val list = vcolors ?: IntList(max(1024, index + 1)).also { l -> repeat(index) { l.add(-1) }; vcolors = l }
                        val scale = if (rgb.any { it > 1.0 }) 1.0 else 255.0
                        val c = IntArray(3) { (rgb[it] * scale).toInt().coerceIn(0, 255) }
                        list.add((c[0] shl 16) or (c[1] shl 8) or c[2])
                    } else {
                        vcolors?.add(-1)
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
                    val vc = vcolors
                    for (k in 1 until m - 1) {
                        put(verts, face[0], t, 0); put(verts, face[k], t, 3); put(verts, face[k + 1], t, 6)
                        val key = if (!usesMaterials && vc != null) vertexColorKey(table, vc, face[0], face[k], face[k + 1]) else material
                        sink.add(t, key)
                    }
                }
            }
        }
    }

    private fun startsWord(b: ByteArray, i: Int, n: Int, w: String): Boolean {
        if (i + w.length >= n || !isBlank(b[i + w.length])) return false
        for (k in w.indices) if (b[i + k] != w[k].code.toByte()) return false
        return true
    }

    /** Rata-rata warna tiga vertex, dibulatkan ke 4 bit per komponen (warna gradasi tidak membuat ribuan kunci). */
    private fun vertexColorKey(table: MaterialTable, vc: IntList, a: Int, b: Int, c: Int): Int {
        var r = 0; var g = 0; var bl = 0; var k = 0
        for (v in intArrayOf(a, b, c)) {
            if (v >= vc.size) continue
            val col = vc[v]
            if (col < 0) continue
            r += (col shr 16) and 0xFF; g += (col shr 8) and 0xFF; bl += col and 0xFF; k++
        }
        if (k == 0) return 0
        fun q(x: Int) = ((x / k) shr 4).let { (it shl 4) or it }
        return table.color((q(r) shl 16) or (q(g) shl 8) or q(bl))
    }

    /** MTL: "newmtl nama" lalu "Kd r g b" (0..1). */
    private fun readMtl(input: InputStream, out: MutableMap<String, Int>) {
        var current: String? = null
        input.bufferedReader().useLines { seq ->
            for (raw in seq.take(1_000_000)) {
                val line = raw.trim()
                when {
                    line.startsWith("newmtl ") || line.startsWith("newmtl\t") -> current = line.substring(7).trim()
                    line.startsWith("Kd ") || line.startsWith("Kd\t") -> {
                        val name = current ?: continue
                        val v = line.substring(3).trim().split(WS).mapNotNull { it.toDoubleOrNull() }
                        if (v.size >= 3) {
                            val c = IntArray(3) { (v[it].coerceIn(0.0, 1.0) * 255 + 0.5).toInt() }
                            out[name] = (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
                        }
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
        /** Warna mentah per segitiga (−1 = warna bawaan salinan); null bila tidak ada segitiga berwarna sendiri. */
        var mats: IntList? = null
        /** Properti bawaan objek (pid/pindex) sebagai kunci warna, 0 = tidak ada. */
        var propKey = 0
        var pid: String? = null
        var pindex: String? = null
    }

    /** Satu salinan objek bersegitiga: transform dunia dan warna bawaannya (filamen objek/part atau properti objek). */
    private class Inst(val m: DoubleArray, val material: Int)

    /**
     * Pengaturan proyek di arsip 3MF yang menentukan warna: filamen per objek & part (Creality Print / Orca / Bambu:
     * Metadata/model_settings.config), filamen per volume (PrusaSlicer: Metadata/Slic3r_PE_model.config, rentang
     * indeks segitiga), dan warna filamen (project_settings.config / Slic3r_PE.config).
     */
    private class Meta3mf {
        val objectExtruder = HashMap<String, Int>()
        val partExtruder = HashMap<String, Int>()
        val volumes = HashMap<String, MutableList<IntArray>>()
        var filamentColors: List<Int> = emptyList()
        val hasExtruders get() = objectExtruder.isNotEmpty() || partExtruder.isNotEmpty() || volumes.isNotEmpty()
    }

    /** Penentu warna segitiga 3MF yang sama untuk lintasan pertama dan kedua. */
    private class Colorer(val table: MaterialTable, val meta: Meta3mf) {
        /** Grup properti (basematerials / colorgroup) → kunci warna per indeks. */
        val groups = HashMap<String, IntArray>()

        fun group(path: String, pid: String?, index: String?): Int? {
            val g = groups[key(path, pid ?: return null)] ?: return null
            return g.getOrNull(index?.toIntOrNull() ?: 0)
        }

        /** Daun cat segitiga terakhir bila catnya campuran (batas warna di dalam segitiga), dengan kunci per daun. */
        var leaves: PaintCode.Leaves? = null
            private set
        var leafKeys: IntArray = IntArray(0)
            private set

        /**
         * Kunci warna segitiga sendiri, −1 = pakai warna bawaan salinan objek. Cat yang membagi segitiga ([corners] =
         * titik sudutnya, [unit] = mm per satuan file) mengisi [leaves]: segitiga diganti daun-daunnya agar batas warna
         * mengikuti sapuan kuas, bukan tepi segitiga.
         */
        fun triangle(attrs: Attributes, path: String, o: Obj3mf?, objectId: String, index: Int, corners: FloatArray? = null, unit: Double = 1.0): Int {
            leaves = null
            var paint: String? = null
            var pid: String? = null
            var p1: String? = null
            if (attrs.length > 3) {
                for (i in 0 until attrs.length) {
                    when (attrs.getQName(i).substringAfter(':')) {
                        "paint_color", "mmu_segmentation" -> paint = attrs.getValue(i)
                        "pid" -> pid = attrs.getValue(i)
                        "p1" -> p1 = attrs.getValue(i)
                    }
                }
            }
            val base = base(path, o, objectId, index, pid, p1)
            if (paint == null) return base
            if (corners != null) {
                PaintCode.leaves(paint, corners, PaintCode.MIN_LEAF_EDGE / unit.coerceAtLeast(1e-6))?.let { l ->
                    leaves = l
                    leafKeys = IntArray(l.count) { k -> l.states[k].let { st -> if (st > 0) table.extruder(st) else base } }
                }
            }
            val state = PaintCode.majority(paint)
            return if (state > 0) table.extruder(state) else base
        }

        private fun base(path: String, o: Obj3mf?, objectId: String, index: Int, pid: String?, p1: String?): Int {
            if (pid != null || p1 != null) group(path, pid ?: o?.pid, p1 ?: o?.pindex)?.let { return it }
            if (isRoot(path)) meta.volumes[objectId]?.firstOrNull { index in it[0]..it[1] }?.let { return table.extruder(it[2]) }
            return -1
        }
    }

    private fun isRoot(path: String) = path.equals("/3D/3dmodel.model", ignoreCase = true)

    /**
     * 3MF: model utama (3D/3dmodel.model) bisa merujuk objek di file .model lain lewat atribut p:path (format proyek
     * Creality Print/Orca/Bambu). Lintasan pertama membaca struktur (objek, komponen, item, unit) dan, selama masih
     * dalam anggaran, titik & segitiganya. Model yang lebih detail dibaca lagi per objek sambil disederhanakan, jadi
     * yang ditahan di memori hanya titik satu objek. Warna per segitiga: cat MMU, material/warna 3MF inti,
     * atau filamen objek/part/volume dari pengaturan proyek.
     */
    private fun read3mf(src: Source, name: String, budget: Int, progress: (LoadPhase, Float) -> Unit): MeshLoad {
        val meta = readMeta(src)
        val table = MaterialTable()
        val colorer = Colorer(table, meta)
        val objects = LinkedHashMap<String, Obj3mf>()
        val itemsByPath = HashMap<String, MutableList<Pair<String, DoubleArray>>>()
        val unitByPath = HashMap<String, Double>()
        val paths = ArrayList<String>()
        var keep = true
        var stored = 0L
        fun drop() {
            keep = false
            objects.values.forEach { it.verts = null; it.tris = null; it.mats = null }
        }
        forEachModel(src, LoadPhase.READ, progress) { path ->
            paths += path
            object : DefaultHandler() {
                var cur: Obj3mf? = null
                var curId = ""
                var verts: FloatChunks? = null
                var tris: IntList? = null
                var mats: IntList? = null
                var index = 0
                var group: IntList? = null
                var groupId: String? = null
                val t = FloatArray(9)
                val leaf = FloatArray(9)

                fun keepTriangle(a: Int, b: Int, c: Int, mat: Int) {
                    val list = tris ?: return
                    list.add(a); list.add(b); list.add(c)
                    if (mat >= 0 && mats == null) mats = IntList(max(1024, list.size / 3)).also { m -> repeat(list.size / 3 - 1) { m.add(-1) } }
                    mats?.add(mat)
                    if (++stored > budget) {
                        drop()
                        tris = null
                        mats = null
                    }
                }

                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    when (qName.substringAfter(':')) {
                        "model" -> unitByPath[path] = unitToMm(attrs.getValue("unit"))
                        "basematerials", "colorgroup" -> {
                            groupId = attrs.getValue("id")
                            group = IntList(16)
                        }
                        "base" -> group?.add(MeshColors.parseHex(attrs.getValue("displaycolor"))?.let { table.color(it, attrs.getValue("name")) } ?: 0)
                        "color" -> group?.add(MeshColors.parseHex(attrs.getValue("color"))?.let { table.color(it) } ?: 0)
                        "object" -> {
                            curId = attrs.getValue("id") ?: ""
                            cur = Obj3mf().also { o ->
                                objects[key(path, curId)] = o
                                o.pid = attrs.getValue("pid")
                                o.pindex = attrs.getValue("pindex")
                                o.propKey = colorer.group(path, o.pid, o.pindex) ?: 0
                            }
                            verts = FloatChunks()
                            tris = if (keep) IntList(1024) else null
                            mats = null
                            index = 0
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
                            val mat = colorer.triangle(attrs, path, o, curId, index++, t, unitByPath[path] ?: 1.0)
                            o.area += MeshStats.triangleArea(t)
                            val leaves = colorer.leaves
                            if (leaves == null) {
                                o.triangles++
                                keepTriangle(a, b, c, mat)
                            } else {
                                // Cat membagi segitiga: simpan daun-daunnya sebagai segitiga sendiri (titik baru di akhir daftar).
                                o.triangles += leaves.count
                                val keys = colorer.leafKeys
                                for (k in 0 until leaves.count) {
                                    if (tris == null) break
                                    PaintCode.place(leaves, k, t, leaf)
                                    val first = v.size / 3
                                    for (x in leaf) v.add(x)
                                    keepTriangle(first, first + 1, first + 2, keys[k])
                                }
                            }
                        }
                        "component" -> cur?.components?.add(key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform")))
                        "item" -> itemsByPath.getOrPut(path) { mutableListOf() } += key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform"))
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    when (qName.substringAfter(':')) {
                        "basematerials", "colorgroup" -> {
                            val g = group
                            if (g != null && groupId != null) colorer.groups[key(path, groupId!!)] = g.toArray()
                            group = null
                            groupId = null
                        }
                        "object" -> {
                            cur?.let { o ->
                                if (keep && tris != null) {
                                    o.verts = verts
                                    o.tris = tris
                                    o.mats = mats
                                }
                            }
                            cur = null; verts = null; tris = null; mats = null
                        }
                    }
                }
            }
        }
        val rootPath = paths.firstOrNull { isRoot(it) }
            ?: paths.firstOrNull { it.contains("3dmodel", ignoreCase = true) }
            ?: paths.firstOrNull()
            ?: throw MeshFormatException("File 3MF tidak berisi 3D/3dmodel.model.")
        val unitScale = unitByPath[rootPath] ?: 1.0
        val items = itemsByPath[rootPath].orEmpty()
        // Setiap objek bersegitiga beserta semua transform dunianya (item × komponen bersarang × satuan) dan warna bawaannya.
        val instances = LinkedHashMap<String, MutableList<Inst>>()
        var instanceCount = 0
        fun expand(id: String, m: DoubleArray, depth: Int, root: String) {
            if (depth > 16) throw MeshFormatException("Komponen 3MF bersarang terlalu dalam.")
            val o = objects[id] ?: throw MeshFormatException("3MF menunjuk objek ${id.substringAfter('#')} yang tidak ada.")
            if (o.triangles > 0) {
                if (++instanceCount > MAX_3MF_INSTANCES) throw MeshFormatException("3MF berisi terlalu banyak salinan objek.")
                val objectId = root.substringAfter('#')
                val ext = meta.partExtruder["$objectId/${id.substringAfter('#')}"] ?: meta.objectExtruder[objectId]
                    ?: if (meta.hasExtruders) 1 else null
                val material = when {
                    ext != null && ext > 0 -> table.extruder(ext)
                    else -> o.propKey
                }
                instances.getOrPut(id) { mutableListOf() } += Inst(m, material)
            }
            o.components.forEach { (cid, cm) -> expand(cid, multiply(m, cm), depth + 1, root) }
        }
        val roots = items.ifEmpty { objects.keys.filter { it.startsWith("$rootPath#") }.map { it to IDENTITY } }
        val unit = doubleArrayOf(unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0)
        roots.forEach { (id, m) -> expand(id, multiply(unit, m), 0, id) }

        val stats = MeshStats()
        for ((id, list) in instances) {
            val o = objects.getValue(id)
            for (inst in list) stats.include(transformedBounds(o, inst.m), o.triangles, o.area * areaScale(inst.m))
        }
        val t = FloatArray(9)
        val fromMemory: (TriangleSink) -> Unit = { sink ->
            for ((id, list) in instances) {
                val o = objects.getValue(id)
                val v = o.verts!!
                val tr = o.tris!!
                val mats = o.mats
                var k = 0
                while (k < tr.size) {
                    val own = mats?.get(k / 3) ?: -1
                    for (inst in list) {
                        for (j in 0..2) transformVertex(v, tr[k + j], inst.m, t, j * 3)
                        sink.add(t, if (own >= 0) own else inst.material)
                    }
                    k += 3
                }
            }
        }
        val inMemory = keep && instances.keys.all { objects.getValue(it).tris != null }
        val again: (TriangleSink) -> Unit = if (inMemory) fromMemory else { sink -> stream3mf(src, instances, colorer, sink, progress) }
        if (stats.count <= budget) {
            val col = Collector(budget, stats.count)
            again(col)
            return finish(name, ModelFormat.THREE_MF, col.stats, budget, col.toArray(), col.materials(), table, meta.filamentColors) { }
        }
        return finish(name, ModelFormat.THREE_MF, stats, budget, null, null, table, meta.filamentColors, again)
    }

    /** Lintasan kedua 3MF: titik satu objek ditahan, setiap segitiganya dikirim untuk setiap salinan objek itu. */
    private fun stream3mf(src: Source, instances: Map<String, List<Inst>>, colorer: Colorer, sink: TriangleSink, progress: (LoadPhase, Float) -> Unit) {
        forEachModel(src, LoadPhase.SIMPLIFY, progress) { path ->
            object : DefaultHandler() {
                var list: List<Inst>? = null
                var verts: FloatChunks? = null
                var obj: Obj3mf? = null
                var objId = ""
                var index = 0
                var unit = 1.0
                val t = FloatArray(9)
                val corners = FloatArray(9)
                val leaf = FloatArray(9)

                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    when (qName.substringAfter(':')) {
                        "model" -> unit = unitToMm(attrs.getValue("unit"))
                        "object" -> {
                            objId = attrs.getValue("id") ?: ""
                            list = instances[key(path, objId)]
                            verts = if (list != null) FloatChunks() else null
                            obj = Obj3mf().also { it.pid = attrs.getValue("pid"); it.pindex = attrs.getValue("pindex") }
                            index = 0
                        }
                        "vertex" -> verts?.let { v -> v.add(attrs.num("x")); v.add(attrs.num("y")); v.add(attrs.num("z")) }
                        "triangle" -> {
                            val v = verts ?: return
                            val a = attrs.int("v1"); val b = attrs.int("v2"); val c = attrs.int("v3")
                            vertexAt(v, a, corners, 0); vertexAt(v, b, corners, 3); vertexAt(v, c, corners, 6)
                            val own = colorer.triangle(attrs, path, obj, objId, index++, corners, unit)
                            val leaves = colorer.leaves
                            val keys = colorer.leafKeys
                            for (inst in list!!) {
                                transformVertex(v, a, inst.m, t, 0); transformVertex(v, b, inst.m, t, 3); transformVertex(v, c, inst.m, t, 6)
                                if (leaves == null) {
                                    sink.add(t, if (own >= 0) own else inst.material)
                                } else {
                                    for (k in 0 until leaves.count) {
                                        PaintCode.place(leaves, k, t, leaf)
                                        sink.add(leaf, if (keys[k] >= 0) keys[k] else inst.material)
                                    }
                                }
                            }
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (qName.substringAfter(':') == "object") {
                        list = null
                        verts = null
                        obj = null
                    }
                }
            }
        }
    }

    /** Baca pengaturan proyek (kecil) sebelum model; file yang rusak/tidak dikenal diabaikan (warna saja yang hilang). */
    private fun readMeta(src: Source): Meta3mf {
        val meta = Meta3mf()
        fun handle(entry: String, input: InputStream) {
            val text = String(readBounded(input, MAX_META_BYTES), Charsets.UTF_8)
            when (entry.lowercase().trimStart('/')) {
                "metadata/model_settings.config" -> parseXml(text, modelSettingsHandler(meta))
                "metadata/slic3r_pe_model.config" -> parseXml(text, prusaModelHandler(meta))
                "metadata/project_settings.config" -> jsonColors(text).takeIf { it.isNotEmpty() }?.let { meta.filamentColors = it }
                "metadata/slic3r_pe.config" -> if (meta.filamentColors.isEmpty()) meta.filamentColors = prusaColors(text)
            }
        }
        fun wanted(name: String) = name.lowercase().trimStart('/') in META_FILES
        try {
            val file = src.file
            if (file != null) {
                ZipFile(file).use { zip ->
                    for (e in zip.entries().toList()) if (!e.isDirectory && wanted(e.name)) runCatching { zip.getInputStream(e).use { handle(e.name, it) } }
                }
            } else {
                ZipInputStream(src.open()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (!e.isDirectory && wanted(e.name)) runCatching { handle(e.name, zip) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Arsip rusak dilaporkan oleh pembacaan model sesudah ini.
        }
        return meta
    }

    private val META_FILES = setOf(
        "metadata/model_settings.config", "metadata/slic3r_pe_model.config",
        "metadata/project_settings.config", "metadata/slic3r_pe.config",
    )
    private const val MAX_META_BYTES = 16 shl 20

    private fun readBounded(input: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (out.size() < max) {
            val n = input.read(buf, 0, min(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun parseXml(text: String, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        factory.newSAXParser().parse(org.xml.sax.InputSource(java.io.StringReader(text)), handler)
    }

    /** model_settings.config: <object id> berisi metadata extruder dan <part id> (= objek komponen) dengan extruder-nya. */
    private fun modelSettingsHandler(meta: Meta3mf) = object : DefaultHandler() {
        var obj: String? = null
        var part: String? = null
        var plate = 0

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            when (qName.substringAfter(':')) {
                "plate" -> plate++
                "object" -> if (plate == 0) obj = attrs.getValue("id")
                "part" -> if (plate == 0 && obj != null) part = attrs.getValue("id")
                "metadata" -> {
                    if (plate > 0 || attrs.getValue("key") != "extruder") return
                    val n = attrs.getValue("value")?.trim()?.toIntOrNull() ?: return
                    val o = obj ?: return
                    val p = part
                    if (p != null) meta.partExtruder["$o/$p"] = n else meta.objectExtruder[o] = n
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName.substringAfter(':')) {
                "plate" -> plate--
                "part" -> part = null
                "object" -> { obj = null; part = null }
            }
        }
    }

    /** Slic3r_PE_model.config: <object id> dengan <volume firstid lastid> (indeks segitiga) dan metadata extruder. */
    private fun prusaModelHandler(meta: Meta3mf) = object : DefaultHandler() {
        var obj: String? = null
        var volume: IntArray? = null

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            when (qName.substringAfter(':')) {
                "object" -> obj = attrs.getValue("id")
                "volume" -> {
                    val first = attrs.getValue("firstid")?.toIntOrNull() ?: return
                    val last = attrs.getValue("lastid")?.toIntOrNull() ?: return
                    volume = intArrayOf(first, last, 0)
                }
                "metadata" -> {
                    if (attrs.getValue("key") != "extruder") return
                    val n = attrs.getValue("value")?.trim()?.toIntOrNull() ?: return
                    val v = volume
                    if (v != null) v[2] = n else obj?.let { meta.objectExtruder[it] = n }
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName.substringAfter(':')) {
                "volume" -> {
                    val v = volume
                    val o = obj
                    if (v != null && o != null && v[2] > 0) meta.volumes.getOrPut(o) { mutableListOf() } += v
                    volume = null
                }
                "object" -> obj = null
            }
        }
    }

    /** "filament_colour": ["#RRGGBB", …] dari project_settings.config (JSON). */
    private fun jsonColors(text: String): List<Int> {
        val m = Regex("\"filament_colou?r\"\\s*:\\s*\\[([^\\]]*)]").find(text) ?: return emptyList()
        return Regex("\"([^\"]*)\"").findAll(m.groupValues[1]).map { MeshColors.parseHex(it.groupValues[1]) ?: MaterialTable.BASE_COLOR }.toList()
    }

    /** "; extruder_colour = #..;#.." (dipakai bila diisi) atau "; filament_colour = …" dari Slic3r_PE.config. */
    private fun prusaColors(text: String): List<Int> {
        fun list(key: String): List<String> = Regex("^;\\s*$key\\s*=\\s*(.*)$", RegexOption.MULTILINE).find(text)
            ?.groupValues?.get(1)?.split(';')?.map { it.trim().trim('"') }.orEmpty()
        val ext = list("extruder_colour")
        val fil = list("filament_colour")
        return List(max(ext.size, fil.size)) { i ->
            MeshColors.parseHex(ext.getOrNull(i)) ?: MeshColors.parseHex(fil.getOrNull(i)) ?: MeshColors.DEFAULTS[i % MeshColors.DEFAULTS.size]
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

    /** Warna mentah per segitiga; dibuat saat warna pertama muncul (model satu warna tidak memakai memori ini). */
    private var materials: IntList? = null

    fun materials(): IntArray? = if (complete) materials?.toArray() else null

    override fun add(t: FloatArray, material: Int) {
        stats.add(t, material)
        if (stats.count > budget) {
            exact = null
            chunks = null
            materials = null
            return
        }
        if (material != 0 && materials == null) {
            materials = IntList(max(1024, min(budget, if (exact != null) exact!!.size / 9 else 1024))).also { m -> repeat((stats.count - 1).toInt()) { m.add(0) } }
        }
        materials?.add(material)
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
