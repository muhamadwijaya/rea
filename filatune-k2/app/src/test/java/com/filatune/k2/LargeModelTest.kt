package com.filatune.k2

import com.filatune.k2.backend.slicer.LoadPhase
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshLoad
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.MeshSimplifier
import com.filatune.k2.backend.slicer.ModelFormat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Model yang lebih detail dari anggaran memori dibaca dari file secara streaming dan disederhanakan otomatis.
 * Anggaran di tes dibuat kecil (puluhan ribu segitiga) agar model "besar" cukup ratusan ribu segitiga.
 */
class LargeModelTest {
    private val dir: File = Files.createTempDirectory("large-model").toFile()

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    // ---------- Model uji ----------

    /** Bola UV tertutup, normal keluar. */
    private fun sphere(r: Double, slices: Int, stacks: Int, cx: Double = 0.0, cy: Double = 0.0, cz: Double = 0.0): Mesh {
        fun p(i: Int, j: Int): DoubleArray {
            val th = PI * i / stacks
            val ph = 2 * PI * (j % slices) / slices
            return doubleArrayOf(cx + r * sin(th) * cos(ph), cy + r * sin(th) * sin(ph), cz + r * cos(th))
        }
        val out = ArrayList<Float>()
        fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray) {
            for (v in arrayOf(a, b, c)) for (k in 0..2) out.add(v[k].toFloat())
        }
        for (i in 0 until stacks) for (j in 0 until slices) {
            val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
            if (i != 0) tri(a, b, d)
            if (i != stacks - 1) tri(b, c, d)
        }
        return Mesh("bola", out.toFloatArray())
    }

    /** Kotak [sx]×[sy]×[sz] mulai dari titik asal, setiap sisi dipotong grid [n]×[n] (12·n² segitiga). */
    private fun gridBox(sx: Double, sy: Double, sz: Double, n: Int): Mesh {
        val out = FloatArray(12 * n * n * 9)
        var o = 0
        // Setiap sisi: titik asal, dua sumbu (u, v) dengan u × v = normal keluar.
        val faces = arrayOf(
            doubleArrayOf(0.0, 0.0, 0.0, 0.0, sy, 0.0, sx, 0.0, 0.0), // bawah (−z)
            doubleArrayOf(0.0, 0.0, sz, sx, 0.0, 0.0, 0.0, sy, 0.0), // atas (+z)
            doubleArrayOf(0.0, 0.0, 0.0, sx, 0.0, 0.0, 0.0, 0.0, sz), // depan (−y)
            doubleArrayOf(0.0, sy, 0.0, 0.0, 0.0, sz, sx, 0.0, 0.0), // belakang (+y)
            doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, sz, 0.0, sy, 0.0), // kiri (−x)
            doubleArrayOf(sx, 0.0, 0.0, 0.0, sy, 0.0, 0.0, 0.0, sz), // kanan (+x)
        )
        for (f in faces) {
            fun put(i: Int, j: Int) {
                val a = i.toDouble() / n; val b = j.toDouble() / n
                for (k in 0..2) out[o++] = (f[k] + a * f[3 + k] + b * f[6 + k]).toFloat()
            }
            for (i in 0 until n) for (j in 0 until n) {
                put(i, j); put(i + 1, j); put(i + 1, j + 1)
                put(i, j); put(i + 1, j + 1); put(i, j + 1)
            }
        }
        return Mesh("kotak", out)
    }

    private fun volume(m: Mesh): Double {
        val t = m.tris
        var v = 0.0
        var i = 0
        while (i < t.size) {
            val ax = t[i].toDouble(); val ay = t[i + 1].toDouble(); val az = t[i + 2].toDouble()
            val bx = t[i + 3].toDouble(); val by = t[i + 4].toDouble(); val bz = t[i + 5].toDouble()
            val cx = t[i + 6].toDouble(); val cy = t[i + 7].toDouble(); val cz = t[i + 8].toDouble()
            v += ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx)
            i += 9
        }
        return v / 6
    }

    /** Setiap tepi berarah punya pasangan berlawanan arah (mesh tertutup & konsisten). */
    private fun assertClosed(m: Mesh) {
        val t = m.tris
        val ids = HashMap<Triple<Float, Float, Float>, Int>()
        fun id(i: Int) = ids.getOrPut(Triple(t[i], t[i + 1], t[i + 2])) { ids.size }
        val edges = HashMap<Long, Int>()
        var i = 0
        while (i < t.size) {
            val v = intArrayOf(id(i), id(i + 3), id(i + 6))
            for (k in 0..2) {
                val a = v[k].toLong(); val b = v[(k + 1) % 3].toLong()
                edges.merge((a shl 32) or b, 1, Int::plus)
            }
            i += 9
        }
        var open = 0
        for ((e, n) in edges) {
            val rev = ((e and 0xFFFFFFFFL) shl 32) or (e ushr 32)
            if (edges[rev] != n) open++
        }
        assertEquals("tepi tanpa pasangan", 0, open)
    }

    // ---------- Penulis file ----------

    private fun writeBinaryStl(m: Mesh, f: File): File {
        BufferedOutputStream(FileOutputStream(f), 1 shl 16).use { out ->
            out.write(ByteArray(80))
            val bb = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(m.triangleCount).array())
            for (t in 0 until m.triangleCount) {
                bb.clear()
                repeat(3) { bb.putFloat(0f) }
                for (k in 0 until 9) bb.putFloat(m.tris[t * 9 + k])
                bb.putShort(0)
                out.write(bb.array())
            }
        }
        return f
    }

    private fun writeAsciiStl(m: Mesh, f: File): File {
        f.bufferedWriter().use { w ->
            w.write("solid big\n")
            for (t in 0 until m.triangleCount) {
                w.write("  FACET NORMAL 0 0 0\n    outer loop\n")
                for (k in 0..2) {
                    val o = t * 9 + k * 3
                    w.write("      Vertex ${m.tris[o]} ${m.tris[o + 1]} ${m.tris[o + 2]}\r\n")
                }
                w.write("    endloop\n  endfacet\n")
            }
            w.write("endsolid big\n")
        }
        return f
    }

    /** OBJ dengan titik bersama (indeks negatif untuk separuh face). */
    private fun writeObj(m: Mesh, f: File): File {
        val ids = LinkedHashMap<Triple<Float, Float, Float>, Int>()
        val faces = IntArray(m.triangleCount * 3)
        for (i in faces.indices) {
            val o = i * 3
            faces[i] = ids.getOrPut(Triple(m.tris[o], m.tris[o + 1], m.tris[o + 2])) { ids.size }
        }
        f.bufferedWriter().use { w ->
            w.write("# uji\no big\n")
            for (p in ids.keys) w.write("v ${p.first} ${p.second} ${p.third}\n")
            w.write("vn 0 0 1\n")
            val n = ids.size
            for (t in 0 until m.triangleCount) {
                val a = faces[t * 3]; val b = faces[t * 3 + 1]; val c = faces[t * 3 + 2]
                if (t % 2 == 0) w.write("f ${a + 1}//1 ${b + 1}//1 ${c + 1}//1\n") else w.write("f ${a - n} ${b - n} ${c - n}\n")
            }
        }
        return f
    }

    /** 3MF: objek [m] dipasang [offsets].size kali lewat item build (dalam cm bila [cm]). */
    private fun write3mf(m: Mesh, f: File, offsets: List<Double>, cm: Boolean = false): File {
        val scale = if (cm) 0.1f else 1f
        ZipOutputStream(BufferedOutputStream(FileOutputStream(f))).use { z ->
            z.putNextEntry(ZipEntry("[Content_Types].xml")); z.write("<Types/>".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("3D/3dmodel.model"))
            val w = z.bufferedWriter()
            w.write("""<?xml version="1.0" encoding="UTF-8"?>
<model unit="${if (cm) "centimeter" else "millimeter"}" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
<object id="7" type="model"><mesh><vertices>
""")
            for (i in 0 until m.triangleCount * 3) {
                w.write("<vertex x=\"${m.tris[i * 3] * scale}\" y=\"${m.tris[i * 3 + 1] * scale}\" z=\"${m.tris[i * 3 + 2] * scale}\"/>\n")
            }
            w.write("</vertices><triangles>\n")
            for (t in 0 until m.triangleCount) w.write("<triangle v1=\"${t * 3}\" v2=\"${t * 3 + 1}\" v3=\"${t * 3 + 2}\"/>\n")
            w.write("</triangles></mesh></object></resources><build>\n")
            for (dx in offsets) w.write("<item objectid=\"7\" transform=\"1 0 0 0 1 0 0 0 1 ${dx * scale} 0 0\"/>\n")
            w.write("</build></model>\n")
            w.flush()
            z.closeEntry()
        }
        return f
    }

    private fun assertNearSphere(load: MeshLoad, r: Double, cx: Double = 0.0) {
        val dev = load.deviation ?: error("model tidak disederhanakan")
        val t = load.mesh.tris
        var worst = 0.0
        var i = 0
        while (i < t.size) {
            val d = sqrt((t[i] - cx) * (t[i] - cx) + t[i + 1].toDouble() * t[i + 1] + t[i + 2].toDouble() * t[i + 2])
            worst = maxOf(worst, abs(d - r))
            i += 3
        }
        // Titik asal di permukaan bola segi-banyak (paling dalam ± r·(1 − cos(π/slices))), ditambah pergeseran kubus.
        assertTrue("pergeseran $worst > batas $dev", worst <= dev + 0.05)
    }

    // ---------- Tes ----------

    @Test
    fun overBudgetBinaryStlIsSimplifiedClosedAndAccurate() {
        val src = sphere(40.0, 400, 250)
        val file = writeBinaryStl(src, File(dir, "bola.stl"))
        val budget = 30_000
        val load = MeshReader.read(file, budget = budget)
        assertEquals(ModelFormat.STL_BINARY, load.format)
        assertEquals(src.triangleCount.toLong(), load.sourceTriangles)
        assertTrue(load.simplified)
        val n = load.mesh.triangleCount
        assertTrue("hasil $n segitiga", n in budget / 4..budget)
        assertNearSphere(load, 40.0)
        // Jarak rata-rata ke permukaan asli jauh di bawah batas terburuk (diagonal kubus).
        val mean = load.meanError ?: error("tanpa galat rata-rata")
        assertTrue("rata-rata $mean vs batas ${load.deviation}", mean < load.deviation!! / 10)
        assertClosed(load.mesh)
        val v = volume(load.mesh)
        val ideal = volume(src)
        assertEquals(ideal, v, ideal * 0.01)
        assertEquals("nama dari file", "bola", load.mesh.name)
    }

    @Test
    fun underBudgetFileIsReadWhole() {
        val src = sphere(10.0, 60, 40)
        val load = MeshReader.read(writeBinaryStl(src, File(dir, "kecil.stl")))
        assertFalse(load.simplified)
        assertEquals(src.triangleCount, load.mesh.triangleCount)
        assertTrue(src.tris.contentEquals(load.mesh.tris))
    }

    @Test
    fun everyFormatSimplifiesTheSameModel() {
        val src = sphere(25.0, 300, 180)
        val budget = 20_000
        val loads = listOf(
            MeshReader.read(writeAsciiStl(src, File(dir, "a.stl")), budget = budget) to ModelFormat.STL_ASCII,
            MeshReader.read(writeObj(src, File(dir, "b.obj")), budget = budget) to ModelFormat.OBJ,
            MeshReader.read(writeBinaryStl(src, File(dir, "c.stl")), budget = budget) to ModelFormat.STL_BINARY,
        )
        for ((load, format) in loads) {
            assertEquals(format, load.format)
            assertEquals(src.triangleCount.toLong(), load.sourceTriangles)
            assertTrue(load.mesh.triangleCount <= budget)
            assertNearSphere(load, 25.0)
            assertClosed(load.mesh)
        }
    }

    @Test
    fun large3mfStreamsPerObjectAndKeepsInstancesAndUnits() {
        val src = sphere(20.0, 240, 160)
        // Dua salinan bergeser 60 mm, satuan cm; jauh di atas anggaran sehingga dibaca ulang per objek.
        val file = write3mf(src, File(dir, "proyek.3mf"), listOf(0.0, 60.0), cm = true)
        val budget = 15_000
        val load = MeshReader.read(file, budget = budget)
        assertEquals(ModelFormat.THREE_MF, load.format)
        assertEquals(2L * src.triangleCount, load.sourceTriangles)
        assertTrue(load.simplified)
        assertTrue(load.mesh.triangleCount <= budget)
        val b = load.mesh.bounds
        assertEquals(-20.0, b.minX, 0.2)
        assertEquals(80.0, b.maxX, 0.2)
        assertClosed(load.mesh)
        assertEquals(2 * volume(src), volume(load.mesh), 2 * volume(src) * 0.02)
    }

    @Test
    fun small3mfObjectRepeatedOverBudgetIsSimplifiedFromMemory() {
        val src = sphere(10.0, 120, 80) // 18.960 segitiga, tersimpan di lintasan pertama
        val file = write3mf(src, File(dir, "salinan.3mf"), listOf(0.0, 30.0, 60.0))
        val load = MeshReader.read(file, budget = 40_000)
        assertEquals(3L * src.triangleCount, load.sourceTriangles)
        assertTrue(load.simplified)
        assertTrue(load.mesh.triangleCount <= 40_000)
        assertEquals(70.0, load.mesh.bounds.maxX, 0.1)
        assertClosed(load.mesh)

        val whole = MeshReader.read(file, budget = 100_000)
        assertFalse(whole.simplified)
        assertEquals(3 * src.triangleCount, whole.mesh.triangleCount)
    }

    @Test
    fun sharpCornersSurviveSimplification() {
        val src = gridBox(30.0, 20.0, 10.0, 90) // 97.200 segitiga
        val load = MeshReader.read(writeBinaryStl(src, File(dir, "kotak.stl")), budget = 5_000)
        assertTrue(load.simplified)
        val b = load.mesh.bounds
        // Sudut kotak dipertahankan tepat (quadric), bukan dibulatkan ke rata-rata kubus.
        assertEquals(0.0, b.minX, 1e-3); assertEquals(30.0, b.maxX, 1e-3)
        assertEquals(0.0, b.minY, 1e-3); assertEquals(20.0, b.maxY, 1e-3)
        assertEquals(0.0, b.minZ, 1e-3); assertEquals(10.0, b.maxZ, 1e-3)
        assertEquals(6000.0, volume(load.mesh), 1.0)
        assertClosed(load.mesh)
    }

    @Test
    fun thinPlateIsNotLostWhenSimplified() {
        // Pelat 196 × 196 × 0,5 mm yang sangat rapat: sisi atas & bawah tidak boleh menyatu lalu hilang.
        val src = gridBox(196.0, 196.0, 0.5, 120)
        val load = MeshReader.read(writeBinaryStl(src, File(dir, "pelat.stl")), budget = 20_000)
        assertTrue(load.simplified)
        val b = load.mesh.bounds
        assertEquals(196.0, b.sizeX, 1e-3)
        assertEquals(0.5, b.sizeZ, 1e-3)
        assertEquals(196.0 * 196.0 * 0.5, volume(load.mesh), 196.0 * 196.0 * 0.5 * 0.01)
        assertClosed(load.mesh)
    }

    @Test
    fun progressIsReportedAndCanCancel() {
        val src = sphere(30.0, 300, 200)
        val file = writeBinaryStl(src, File(dir, "p.stl"))
        val seen = ArrayList<Pair<LoadPhase, Float>>()
        MeshReader.read(file, budget = 20_000) { phase, f -> seen += phase to f }
        assertTrue(seen.any { it.first == LoadPhase.READ })
        assertTrue(seen.any { it.first == LoadPhase.SIMPLIFY })
        assertTrue(seen.all { it.second in 0f..1f })
        assertEquals(1f, seen.last { it.first == LoadPhase.READ }.second, 0.02f)

        try {
            MeshReader.read(file, budget = 20_000) { _, f -> if (f > 0.3f) throw CancellationException("batal") }
            fail("harus dibatalkan")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun gpuSimplificationKeepsThinWalls() {
        val plate = gridBox(100.0, 100.0, 0.4, 60)
        val shown = MeshSimplifier.simplify(plate.tris, 4_000, cancelOpposite = false)
        assertTrue(shown.size / 9 in 1..4_000)
        val m = Mesh("tampil", shown)
        assertEquals(0.4, m.bounds.sizeZ, 1e-3)
    }
}
