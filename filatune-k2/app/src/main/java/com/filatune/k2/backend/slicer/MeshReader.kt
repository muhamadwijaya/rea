package com.filatune.k2.backend.slicer

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/** Kesalahan membaca file model; pesan ditampilkan langsung ke pengguna. */
class MeshFormatException(message: String) : Exception(message)

/**
 * Membaca STL (biner & ASCII), 3MF, dan OBJ menjadi [Mesh].
 * Satuan diasumsikan milimeter seperti di Creality Print.
 */
object MeshReader {
    /** Batas jumlah segitiga agar memori ponsel tetap aman (± 36 MB data segitiga). */
    const val MAX_TRIANGLES = 1_000_000

    fun read(fileName: String, bytes: ByteArray): Mesh {
        val name = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "model" }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mesh = when {
            bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> read3mf(name, bytes)
            ext == "obj" -> readObj(name, bytes)
            ext == "3mf" -> throw MeshFormatException("File 3MF rusak (bukan arsip zip).")
            isBinaryStl(bytes) -> readBinaryStl(name, bytes)
            looksAscii(bytes) && String(bytes, 0, minOf(bytes.size, 512)).trimStart().startsWith("solid") -> readAsciiStl(name, bytes)
            looksAscii(bytes) && ext != "stl" -> readObj(name, bytes)
            bytes.size >= 84 -> readBinaryStl(name, bytes)
            else -> throw MeshFormatException("Format file tidak dikenali. Gunakan STL, 3MF, atau OBJ.")
        }
        if (mesh.triangleCount == 0) throw MeshFormatException("Model tidak berisi segitiga.")
        return mesh
    }

    private fun looksAscii(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 1024)
        for (i in 0 until n) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0 || (b < 9) || (b in 14..31)) return false
        }
        return true
    }

    private fun isBinaryStl(bytes: ByteArray): Boolean {
        if (bytes.size < 84) return false
        val n = ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        return 84L + n * 50L == bytes.size.toLong()
    }

    private fun readBinaryStl(name: String, bytes: ByteArray): Mesh {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = (buf.getInt(80).toLong() and 0xFFFFFFFFL)
        val available = (bytes.size - 84) / 50
        val n = minOf(count, available.toLong()).toInt()
        if (n <= 0) throw MeshFormatException("STL biner kosong atau terpotong.")
        if (n > MAX_TRIANGLES) throw tooBig(n)
        val out = FloatArray(n * 9)
        var p = 84
        var o = 0
        repeat(n) {
            p += 12 // lewati normal; arah dihitung dari urutan titik
            repeat(9) { out[o++] = buf.getFloat(p); p += 4 }
            p += 2
        }
        return Mesh(name, out).also { checkFinite(it) }
    }

    private fun readAsciiStl(name: String, bytes: ByteArray): Mesh {
        val out = FloatList()
        String(bytes, Charsets.US_ASCII).lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("vertex")) {
                val parts = line.split(WS)
                if (parts.size < 4) throw MeshFormatException("Baris vertex STL tidak valid: $line")
                for (k in 1..3) out.add(parts[k].toFloatOrNull() ?: throw MeshFormatException("Angka STL tidak valid: $line"))
                if (out.size / 9 > MAX_TRIANGLES) throw tooBig(out.size / 9)
            }
        }
        if (out.size % 9 != 0) throw MeshFormatException("STL ASCII terpotong (segitiga tidak lengkap).")
        return Mesh(name, out.toArray()).also { checkFinite(it) }
    }

    private fun readObj(name: String, bytes: ByteArray): Mesh {
        val verts = FloatList()
        val out = FloatList()
        String(bytes, Charsets.UTF_8).lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("v ") -> {
                    val p = line.split(WS)
                    if (p.size < 4) throw MeshFormatException("Baris v OBJ tidak valid: $line")
                    for (k in 1..3) verts.add(p[k].toFloatOrNull() ?: throw MeshFormatException("Angka OBJ tidak valid: $line"))
                }
                line.startsWith("f ") -> {
                    val idx = line.split(WS).drop(1).map { token ->
                        val i = token.substringBefore('/').toIntOrNull() ?: throw MeshFormatException("Indeks face OBJ tidak valid: $line")
                        val count = verts.size / 3
                        val r = if (i < 0) count + i else i - 1
                        if (r !in 0 until count) throw MeshFormatException("Face OBJ menunjuk vertex yang tidak ada.")
                        r
                    }
                    for (k in 1 until idx.size - 1) {
                        for (v in intArrayOf(idx[0], idx[k], idx[k + 1])) {
                            out.add(verts[v * 3]); out.add(verts[v * 3 + 1]); out.add(verts[v * 3 + 2])
                        }
                    }
                    if (out.size / 9 > MAX_TRIANGLES) throw tooBig(out.size / 9)
                }
            }
        }
        return Mesh(name, out.toArray()).also { checkFinite(it) }
    }

    // ---------- 3MF ----------

    private class Obj3mf(val vertices: FloatList = FloatList(), val triangles: IntList = IntList(), val components: MutableList<Pair<String, DoubleArray>> = mutableListOf())

    /**
     * 3MF: model utama (3D/3dmodel.model) bisa merujuk objek di file .model lain lewat atribut p:path
     * (format proyek Creality Print/Orca/Bambu). Semua file .model dibaca; kunci objek = path + id.
     */
    private fun read3mf(name: String, bytes: ByteArray): Mesh {
        val models = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory || !e.name.endsWith(".model", ignoreCase = true)) continue
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val n = zip.read(chunk)
                        if (n < 0) break
                        total += n
                        if (total > MAX_3MF_XML_BYTES) throw MeshFormatException("Isi 3MF terlalu besar untuk ponsel (> ${MAX_3MF_XML_BYTES shr 20} MB XML).")
                        buf.write(chunk, 0, n)
                    }
                    models["/" + e.name.trimStart('/')] = buf.toByteArray()
                }
            }
        } catch (e: MeshFormatException) {
            throw e
        } catch (e: Exception) {
            throw MeshFormatException("File 3MF rusak: ${e.message}")
        }
        val rootPath = models.keys.firstOrNull { it.equals("/3D/3dmodel.model", ignoreCase = true) }
            ?: models.keys.firstOrNull { it.contains("3dmodel", ignoreCase = true) }
            ?: models.keys.firstOrNull()
            ?: throw MeshFormatException("File 3MF tidak berisi 3D/3dmodel.model.")
        val objects = HashMap<String, Obj3mf>()
        val items = mutableListOf<Pair<String, DoubleArray>>()
        var unitScale = 1.0
        fun key(path: String, id: String) = "$path#$id"
        for ((path, xml) in models) {
            val isRoot = path == rootPath
            val handler = object : DefaultHandler() {
                var current: Obj3mf? = null
                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    when (qName.substringAfter(':')) {
                        "model" -> if (isRoot) unitScale = unitToMm(attrs.getValue("unit"))
                        "object" -> current = Obj3mf().also { objects[key(path, attrs.getValue("id") ?: "")] = it }
                        "vertex" -> current?.vertices?.let { v ->
                            v.add(attrs.num("x")); v.add(attrs.num("y")); v.add(attrs.num("z"))
                        }
                        "triangle" -> current?.triangles?.let { t ->
                            t.add(attrs.int("v1")); t.add(attrs.int("v2")); t.add(attrs.int("v3"))
                            if (t.size / 3 > MAX_TRIANGLES) throw tooBig(t.size / 3)
                        }
                        "component" -> current?.components?.add(
                            key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform")),
                        )
                        "item" -> if (isRoot) items += key(refPath(attrs) ?: path, attrs.getValue("objectid") ?: "") to parseTransform(attrs.getValue("transform"))
                    }
                }
                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (qName.substringAfter(':') == "object") current = null
                }
            }
            try {
                val factory = SAXParserFactory.newInstance()
                factory.isNamespaceAware = false
                runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                factory.newSAXParser().parse(ByteArrayInputStream(xml), handler)
            } catch (e: MeshFormatException) {
                throw e
            } catch (e: Exception) {
                throw MeshFormatException("XML 3MF tidak valid: ${e.message}")
            }
        }
        val out = FloatList()
        fun emit(id: String, m: DoubleArray, depth: Int) {
            if (depth > 16) throw MeshFormatException("Komponen 3MF bersarang terlalu dalam.")
            val o = objects[id] ?: throw MeshFormatException("3MF menunjuk objek ${id.substringAfter('#')} yang tidak ada.")
            val v = o.vertices
            val t = o.triangles
            var k = 0
            while (k < t.size) {
                for (j in 0..2) {
                    val vi = t[k + j]
                    if (vi < 0 || vi * 3 + 2 >= v.size) throw MeshFormatException("Segitiga 3MF menunjuk vertex yang tidak ada.")
                    val x = v[vi * 3].toDouble(); val y = v[vi * 3 + 1].toDouble(); val z = v[vi * 3 + 2].toDouble()
                    out.add((m[0] * x + m[3] * y + m[6] * z + m[9]).toFloat())
                    out.add((m[1] * x + m[4] * y + m[7] * z + m[10]).toFloat())
                    out.add((m[2] * x + m[5] * y + m[8] * z + m[11]).toFloat())
                }
                k += 3
            }
            if (out.size / 9 > MAX_TRIANGLES) throw tooBig(out.size / 9)
            o.components.forEach { (cid, cm) -> emit(cid, multiply(m, cm), depth + 1) }
        }
        val roots = items.ifEmpty { objects.keys.filter { it.startsWith("$rootPath#") }.map { it to IDENTITY } }
        val unit = doubleArrayOf(unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0, unitScale, 0.0, 0.0, 0.0)
        roots.forEach { (id, m) -> emit(id, multiply(unit, m), 0) }
        return Mesh(name, out.toArray()).also { checkFinite(it) }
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

    private const val MAX_3MF_XML_BYTES = 400L shl 20

    private val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)

    /** Transform 3MF: "m00 m01 m02 m10 m11 m12 m20 m21 m22 m30 m31 m32" (baris vektor). */
    private fun parseTransform(s: String?): DoubleArray {
        if (s.isNullOrBlank()) return IDENTITY
        val v = s.trim().split(WS).map { it.toDoubleOrNull() ?: throw MeshFormatException("Transform 3MF tidak valid.") }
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

    private fun Attributes.num(key: String) = getValue(key)?.toFloatOrNull() ?: throw MeshFormatException("Atribut $key 3MF tidak valid.")
    private fun Attributes.int(key: String) = getValue(key)?.toIntOrNull() ?: throw MeshFormatException("Atribut $key 3MF tidak valid.")

    private fun checkFinite(mesh: Mesh) {
        if (mesh.tris.any { !it.isFinite() }) throw MeshFormatException("Model berisi koordinat tidak valid (NaN/tak hingga).")
    }

    private fun tooBig(n: Int) = MeshFormatException("Model terlalu detail (> ${MAX_TRIANGLES / 1000}k segitiga, terbaca $n). Sederhanakan mesh dulu.")

    private val WS = Regex("\\s+")
}

/** Daftar float yang tumbuh tanpa boxing. */
internal class FloatList(capacity: Int = 1024) {
    private var data = FloatArray(capacity)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]
    fun toArray(): FloatArray = data.copyOf(size)
}

internal class IntList(capacity: Int = 1024) {
    private var data = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]
}
