package com.filatune.k2

import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.SampleModels
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Warna model: 3MF (Creality Print / Orca / Bambu, PrusaSlicer, material 3MF inti), OBJ + MTL, STL berwarna. */
class ModelColorsTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Kubus sebagai elemen <mesh> 3MF; [triAttrs] = atribut tambahan per segitiga (12 segitiga). */
    private fun cubeMesh(x0: Float, size: Float = 10f, triAttrs: (Int) -> String = { "" }): String {
        val t = SampleModels.box(x0, 0f, 0f, x0 + size, size, size)
        val sb = StringBuilder("<mesh><vertices>")
        for (i in 0 until t.size / 3) sb.append("<vertex x=\"${t[i * 3]}\" y=\"${t[i * 3 + 1]}\" z=\"${t[i * 3 + 2]}\"/>")
        sb.append("</vertices><triangles>")
        for (k in 0 until t.size / 9) sb.append("<triangle v1=\"${k * 3}\" v2=\"${k * 3 + 1}\" v3=\"${k * 3 + 2}\" ${triAttrs(k)}/>")
        sb.append("</triangles></mesh>")
        return sb.toString()
    }

    private fun counts(m: Mesh): Map<String, Int> {
        val c = m.colors!!
        return c.ids.groupBy { c.palette[it.toInt()].name }.mapValues { it.value.size }
    }

    @Test
    fun orcaStyleProjectUsesPartFilamentsPaintAndFilamentColours() {
        // Objek 5 = dua part (objek 1 & 2 di file komponen); objek 6 = kubus dengan sebagian segitiga dicat filamen 3.
        val parts = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
            <object id="1" type="model">${cubeMesh(0f)}</object>
            <object id="2" type="model">${cubeMesh(20f)}</object>
            <object id="3" type="model">${cubeMesh(40f) { k -> if (k < 4) "paint_color=\"0C\"" else if (k < 6) "paint_color=\"0\"" else "" }}</object>
            </resources></model>"""
        val root = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:p="http://schemas.microsoft.com/3dmanufacturing/production/2015/06"><resources>
            <object id="5" type="model"><components>
              <component p:path="/3D/Objects/object_1.model" objectid="1"/>
              <component p:path="/3D/Objects/object_1.model" objectid="2"/>
            </components></object>
            <object id="6" type="model"><components><component p:path="/3D/Objects/object_1.model" objectid="3"/></components></object>
            </resources><build><item objectid="5"/><item objectid="6" transform="1 0 0 0 1 0 0 0 1 0 0 0"/></build></model>"""
        val settings = """<?xml version="1.0" encoding="UTF-8"?><config>
            <object id="5"><metadata key="name" value="Badan"/><metadata key="extruder" value="1"/>
              <part id="1" subtype="normal_part"><metadata key="extruder" value="1"/></part>
              <part id="2" subtype="normal_part"><metadata key="extruder" value="2"/></part>
            </object>
            <object id="6"><metadata key="extruder" value="2"/><part id="3" subtype="normal_part"/></object>
            <plate><metadata key="extruder" value="4"/></plate>
            </config>"""
        val project = """{ "filament_colour": ["#FFFFFF", "#FF0000", "#0000FF"], "nozzle_diameter": ["0.4"] }"""
        val bytes = zip(
            "Metadata/project_settings.config" to project,
            "3D/3dmodel.model" to root,
            "3D/Objects/object_1.model" to parts,
            "Metadata/model_settings.config" to settings,
        )
        val m = MeshReader.read("proyek.3mf", bytes)
        val c = assertNotNull(m.colors).let { m.colors!! }
        assertEquals(listOf("Filamen 1", "Filamen 2", "Filamen 3"), c.palette.map { it.name })
        assertEquals(listOf(0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF0000FF.toInt()), c.palette.map { it.argb })
        assertEquals(listOf(1, 2, 3), c.palette.map { it.extruder })
        // Part 1 = filamen 1 (12), part 2 = filamen 2 (12); objek 6: 4 dicat filamen 3, sisanya filamen objek (2).
        assertEquals(mapOf("Filamen 1" to 12, "Filamen 2" to 12 + 8, "Filamen 3" to 4), counts(m))
        // Warna mengikuti segitiganya: semua segitiga part kedua (x 20..30) berwarna filamen 2.
        for (k in 0 until m.triangleCount) {
            val x = m.tris[k * 9]
            if (x in 20f..30f) assertEquals("Filamen 2", c.palette[c.id(k)].name)
        }
    }

    @Test
    fun prusaVolumesAndMmuPainting() {
        // Satu objek berisi dua volume (segitiga 0–11 dan 12–23); volume kedua filamen 2; dua segitiga dicat filamen 3.
        val a = SampleModels.box(0f, 0f, 0f, 10f, 10f, 10f)
        val b = SampleModels.box(20f, 0f, 0f, 30f, 10f, 10f)
        val all = a + b
        val sb = StringBuilder("<mesh><vertices>")
        for (i in 0 until all.size / 3) sb.append("<vertex x=\"${all[i * 3]}\" y=\"${all[i * 3 + 1]}\" z=\"${all[i * 3 + 2]}\"/>")
        sb.append("</vertices><triangles>")
        // Dibaca dari karakter terakhir: "3" = dibagi menjadi 4, "C" lalu "0" = daun filamen 3 (×3), "4" = daun filamen 1.
        val paint = "4" + "0C" + "0C" + "0C" + "3"
        for (k in 0 until all.size / 9) {
            val extra = if (k == 0 || k == 1) " slic3rpe:mmu_segmentation=\"$paint\"" else ""
            sb.append("<triangle v1=\"${k * 3}\" v2=\"${k * 3 + 1}\" v3=\"${k * 3 + 2}\"$extra/>")
        }
        sb.append("</triangles></mesh>")
        val root = """<?xml version="1.0"?><model unit="millimeter" xmlns:slic3rpe="http://schemas.slic3r.org/3mf/2017/06"><resources>
            <object id="1" type="model">$sb</object></resources><build><item objectid="1"/></build></model>"""
        val model = """<?xml version="1.0"?><config><object id="1" instances_count="1">
            <metadata type="object" key="name" value="dua"/>
            <volume firstid="0" lastid="11"><metadata type="volume" key="extruder" value="0"/></volume>
            <volume firstid="12" lastid="23"><metadata type="volume" key="extruder" value="2"/></volume>
            </object></config>"""
        val config = "; extruder_colour = \"\";#00FF00;\n; filament_colour = #FF8000;#DB5182;#3366FF\n"
        val m = MeshReader.read("prusa.3mf", zip("3D/3dmodel.model" to root, "Metadata/Slic3r_PE_model.config" to model, "Metadata/Slic3r_PE.config" to config))
        val c = m.colors!!
        assertEquals(listOf("Filamen 1", "Filamen 2", "Filamen 3"), c.palette.map { it.name })
        // extruder_colour kosong untuk filamen 1 → filament_colour; filamen 2 memakai extruder_colour.
        assertEquals(listOf("#FF8000", "#00FF00", "#3366FF"), c.palette.map { it.hex })
        // Dua segitiga yang dicat dibagi jadi 4 daun: 3 daun filamen 3 + 1 daun (sudut v1) filamen 1.
        assertEquals(mapOf("Filamen 1" to 10 + 2, "Filamen 2" to 12, "Filamen 3" to 6), counts(m))
        val area = c.areas(m.tris)
        val painted = 2 * 50.0 // dua segitiga sisi 10 mm
        assertEquals(painted * 3 / 4, area[2], 1e-3)
    }

    @Test
    fun paintBoundaryFollowsTheBrushInsideATriangle() {
        // Satu segitiga besar (sisi 40 mm) dibagi 1 sisi: setengah dekat titik v0–v1 filamen 2, setengah lagi filamen 3.
        // Kode dibaca dari akhir: "1" = bagi 1 sisi (sisi khusus 0), anak terakhir "C" "0" = filamen 3, anak pertama "8" = filamen 2.
        val paint = "8" + "0C" + "1"
        val tri = """<mesh><vertices><vertex x="0" y="0" z="0"/><vertex x="40" y="0" z="0"/><vertex x="0" y="40" z="0"/>
            <vertex x="0" y="0" z="5"/></vertices><triangles>
            <triangle v1="0" v2="1" v3="2" paint_color="$paint"/>
            <triangle v1="0" v2="3" v3="1"/><triangle v1="1" v2="3" v3="2"/><triangle v1="2" v2="3" v3="0"/>
            </triangles></mesh>"""
        val root = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
            <object id="1" type="model">$tri</object></resources><build><item objectid="1"/></build></model>"""
        val m = MeshReader.read("cat.3mf", zip("3D/3dmodel.model" to root))
        assertEquals(5, m.triangleCount)
        val c = m.colors!!
        val area = c.areas(m.tris)
        val f2 = c.palette.indexOfFirst { it.name == "Filamen 2" }
        val f3 = c.palette.indexOfFirst { it.name == "Filamen 3" }
        assertEquals(400.0, area[f2], 1e-3)
        assertEquals(400.0, area[f3], 1e-3)
        // Daun filamen 2 = (v0, v1, tengah v1–v2): titik tengah (20, 20) dipakai kedua daun, tidak ada celah.
        for (k in 0 until m.triangleCount) {
            if (c.id(k) != f2) continue
            val xs = (0..2).map { m.tris[k * 9 + it * 3] to m.tris[k * 9 + it * 3 + 1] }.toSet()
            assertEquals(setOf(0f to 0f, 40f to 0f, 20f to 20f), xs)
        }
    }

    @Test
    fun paintFinerThanTheNozzleUsesTheWidestColour() {
        // Segitiga kecil (sisi 0,2 mm) yang dibagi: lebih halus dari garis nozzle, jadi tetap satu segitiga (warna terluas).
        val paint = "4" + "0C" + "0C" + "0C" + "3"
        val tri = """<mesh><vertices><vertex x="0" y="0" z="0"/><vertex x="0.2" y="0" z="0"/><vertex x="0" y="0.2" z="0"/>
            <vertex x="0" y="0" z="0.2"/><vertex x="30" y="0" z="0"/></vertices><triangles>
            <triangle v1="0" v2="1" v3="2" paint_color="$paint"/>
            <triangle v1="0" v2="3" v3="1"/><triangle v1="1" v2="3" v3="2"/><triangle v1="2" v2="3" v3="4"/>
            </triangles></mesh>"""
        val root = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
            <object id="1" type="model">$tri</object></resources><build><item objectid="1"/></build></model>"""
        val m = MeshReader.read("kecil.3mf", zip("3D/3dmodel.model" to root))
        assertEquals(4, m.triangleCount)
        assertEquals("Filamen 3", m.colors!!.palette[m.colors!!.id(0)].name)
    }

    @Test
    fun coreBaseMaterialsAndColorGroups() {
        val root = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:m="http://schemas.microsoft.com/3dmanufacturing/material/2015/02"><resources>
            <basematerials id="1"><base name="Putih" displaycolor="#F0F0F0FF"/><base name="Hitam" displaycolor="#101010"/></basematerials>
            <m:colorgroup id="2"><m:color color="#00AA00FF"/></m:colorgroup>
            <object id="3" type="model" pid="1" pindex="0">${cubeMesh(0f) { k -> if (k < 2) "pid=\"1\" p1=\"1\"" else if (k < 3) "pid=\"2\" p1=\"0\"" else "" }}</object>
            </resources><build><item objectid="3"/></build></model>"""
        val m = MeshReader.read("warna.3mf", zip("3D/3dmodel.model" to root))
        val c = m.colors!!
        assertEquals(mapOf("Putih" to 9, "Hitam" to 2, "#00AA00" to 1), counts(m))
        assertEquals("#F0F0F0", c.palette.first { it.name == "Putih" }.hex)
        assertNull(c.palette.first().extruder)
    }

    @Test
    fun singleColourModelsHaveNoPalette() {
        val root = """<?xml version="1.0"?><model unit="millimeter"><resources><object id="1">${cubeMesh(0f)}</object></resources><build><item objectid="1"/></build></model>"""
        val settings = """<config><object id="1"><metadata key="extruder" value="1"/></object></config>"""
        assertNull(MeshReader.read("satu.3mf", zip("3D/3dmodel.model" to root, "Metadata/model_settings.config" to settings)).colors)
        assertNull(MeshReader.read("kubus.stl", stl(SampleModels.box(0f, 0f, 0f, 5f, 5f, 5f)) { 0 }).colors)
    }

    @Test
    fun objMaterialsFromMtlAndVertexColours() {
        val t = SampleModels.box(0f, 0f, 0f, 10f, 10f, 10f)
        val obj = StringBuilder("mtllib warna.mtl\no kubus\n")
        for (i in 0 until t.size / 3) obj.append("v ${t[i * 3]} ${t[i * 3 + 1]} ${t[i * 3 + 2]}\n")
        obj.append("usemtl Merah\n")
        for (k in 0 until 4) obj.append("f ${k * 3 + 1} ${k * 3 + 2} ${k * 3 + 3}\n")
        obj.append("usemtl Biru\n")
        for (k in 4 until 12) obj.append("f ${k * 3 + 1} ${k * 3 + 2} ${k * 3 + 3}\n")
        val mtl = "newmtl Merah\nKd 1.0 0.0 0.0\n\nnewmtl Biru\nKd 0 0 1\n"
        val m = MeshReader.read("kubus.obj", obj.toString().toByteArray()) { name -> if (name == "warna.mtl") mtl.byteInputStream() else null }
        assertEquals(mapOf("Merah" to 4, "Biru" to 8), counts(m))
        assertEquals(listOf("#0000FF", "#FF0000"), m.colors!!.palette.map { it.hex }.sorted())

        // Tanpa MTL: material tetap terpisah dengan warna pengganti.
        val noMtl = MeshReader.read("kubus.obj", obj.toString().toByteArray())
        assertEquals(mapOf("Merah" to 4, "Biru" to 8), counts(noMtl))

        // Warna vertex (0..1): segitiga 0–5 kuning, 6–11 putih.
        val vc = StringBuilder()
        for (i in 0 until t.size / 3) vc.append("v ${t[i * 3]} ${t[i * 3 + 1]} ${t[i * 3 + 2]} ${if (i < 18) "1 1 0" else "1 1 1"}\n")
        for (k in 0 until 12) vc.append("f ${k * 3 + 1} ${k * 3 + 2} ${k * 3 + 3}\n")
        val v = MeshReader.read("vc.obj", vc.toString().toByteArray())
        assertEquals(mapOf("#FFFF00" to 6, "#FFFFFF" to 6), counts(v))
    }

    @Test
    fun stlColourConventions() {
        val t = SampleModels.box(0f, 0f, 0f, 10f, 10f, 10f)
        // VisCAM/SolidView: bit 15 = berwarna, merah di bit 10–14.
        val vis = MeshReader.read("vis.stl", stl(t) { k -> if (k < 6) 0x8000 or (31 shl 10) else 0 })
        assertEquals(mapOf("#FF0000" to 6, "Warna dasar" to 6), counts(vis))
        // Materialise: "COLOR=" di header + warna bawaan; bit 15 = 0 → warna sendiri (merah di bit 0–4).
        val mat = MeshReader.read("mat.stl", stl(t, header = "COLOR=".toByteArray() + byteArrayOf(0, 0, -1, -1)) { k -> if (k < 3) 31 else 0x8000 })
        assertEquals(mapOf("#FF0000" to 3, "#0000FF" to 9), counts(mat))
    }

    @Test
    fun coloursSurviveSimplificationAndSidecarFiles() {
        // Bola padat dua warna (belahan atas merah) dibaca dengan anggaran kecil → disederhanakan, warna tetap terpisah.
        val n = 160
        val tris = ArrayList<Float>()
        val attrs = ArrayList<Int>()
        for (i in 0 until n) for (j in 0 until 2 * n) {
            val t0 = Math.PI * i / n; val t1 = Math.PI * (i + 1) / n
            val p0 = 2 * Math.PI * j / (2 * n); val p1 = 2 * Math.PI * (j + 1) / (2 * n)
            fun pt(t: Double, p: Double) = floatArrayOf((20 * Math.sin(t) * Math.cos(p)).toFloat(), (20 * Math.sin(t) * Math.sin(p)).toFloat(), (20 * Math.cos(t)).toFloat())
            val a = pt(t0, p0); val b = pt(t1, p0); val c = pt(t1, p1); val d = pt(t0, p1)
            val red = i < n / 2
            for (q in listOf(listOf(a, b, c), listOf(a, c, d))) {
                q.forEach { v -> v.forEach { tris += it } }
                attrs += if (red) 0x8000 or (31 shl 10) else 0x8000 or 31
            }
        }
        val file = Files.createTempFile("bola", ".stl").toFile()
        try {
            file.writeBytes(stl(tris.toFloatArray()) { attrs[it] })
            val load = MeshReader.read(file, budget = 20_000)
            assertTrue(load.simplified)
            val m = load.mesh
            val c = m.colors!!
            assertEquals(setOf("#FF0000", "#0000FF"), c.palette.map { it.hex }.toSet())
            for (k in 0 until m.triangleCount) {
                val z = (m.tris[k * 9 + 2] + m.tris[k * 9 + 5] + m.tris[k * 9 + 8]) / 3
                if (z > 2f) assertEquals("#FF0000", c.palette[c.id(k)].hex)
                if (z < -2f) assertEquals("#0000FF", c.palette[c.id(k)].hex)
            }

            // File pendamping (sesi & riwayat): warna kembali utuh setelah mesh ditulis sebagai STL biner.
            val dir = Files.createTempDirectory("warna").toFile()
            try {
                val stl = File(dir, "model.stl")
                com.filatune.k2.backend.history.PrintHistory.writeStl(m, stl)
                MeshColors.writeSidecar(m, stl)
                val back = MeshColors.attach(MeshReader.read(stl).mesh, stl)
                assertEquals(c.palette, back.colors!!.palette)
                assertTrue(c.ids.contentEquals(back.colors!!.ids))
                // Model lain di file yang sama (jumlah segitiga berbeda): warna lama tidak dipakai.
                com.filatune.k2.backend.history.PrintHistory.writeStl(SampleModels.cube(), stl)
                assertNull(MeshColors.attach(MeshReader.read(stl).mesh, stl).colors)
            } finally {
                dir.deleteRecursively()
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun placedMeshKeepsColours() {
        val root = """<?xml version="1.0"?><model unit="millimeter"><resources>
            <basematerials id="1"><base name="A" displaycolor="#FF0000"/><base name="B" displaycolor="#00FF00"/></basematerials>
            <object id="3" pid="1" pindex="0">${cubeMesh(0f) { k -> if (k % 2 == 0) "p1=\"1\"" else "" }}</object>
            </resources><build><item objectid="3"/></build></model>"""
        val m = MeshReader.read("a.3mf", zip("3D/3dmodel.model" to root))
        val placed = m.placed(150.0, com.filatune.k2.backend.slicer.Orientation.NONE, 150.0, 150.0)
        assertTrue(m.colors!!.ids.contentEquals(placed.colors!!.ids))
    }

    private fun stl(t: FloatArray, header: ByteArray = ByteArray(0), attr: (Int) -> Int): ByteArray {
        val n = t.size / 9
        val b = ByteBuffer.allocate(84 + 50 * n).order(ByteOrder.LITTLE_ENDIAN)
        val h = ByteArray(80)
        System.arraycopy(header, 0, h, 0, header.size)
        b.put(h).putInt(n)
        for (k in 0 until n) {
            b.putFloat(0f).putFloat(0f).putFloat(0f)
            for (j in 0..8) b.putFloat(t[k * 9 + j])
            b.putShort(attr(k).toShort())
        }
        return b.array()
    }
}
