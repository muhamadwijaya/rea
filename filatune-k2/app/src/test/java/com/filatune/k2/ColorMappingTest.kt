package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.ColorMapping
import com.filatune.k2.backend.printer.CrealityLink
import com.filatune.k2.backend.printer.FeedPlan
import com.filatune.k2.backend.printer.FeedTarget
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.slicer.GcodeTools
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.ToolSpec
import com.filatune.k2.ui.viewer.Geometry
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pemetaan warna model → slot CFS, rencana kirim multi-warna, dan warna di tampilan 3D. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ColorMappingTest {
    private val pla = FilamentCatalog.byId("hyper-pla")!!
    private val red = ModelColor(0xFFE53935.toInt(), "Merah")
    private val green = ModelColor(0xFF43A047.toInt(), "Hijau")
    private val blue = ModelColor(0xFF1E88E5.toInt(), "Biru")

    /** Satu unit CFS: 1A merah PLA, 1B hijau PLA, 1C biru PETG, 1D kosong. */
    private val cfs = CfsInfo.parse(
        JSONObject(
            """{"boxsInfo":{"materialBoxs":[{"id":1,"state":1,"type":0,"materials":[
                {"id":0,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0FF0000"},
                {"id":1,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#000FF00"},
                {"id":2,"state":1,"vendor":"Creality","type":"PETG","name":"Hyper PETG","color":"#00000FF"},
                {"id":3,"state":0,"vendor":"","type":"","name":"","color":""}]}]}}""",
        ),
    )!!

    @Test
    fun suggestionsFollowCfsColoursOrSlotOrder() {
        val palette = listOf(blue, red, green)
        // Tanpa data CFS: berurutan.
        assertEquals(listOf("1A", "1B", "1C"), ColorMapping.suggest(palette, null, null, pla))
        // Dengan CFS: warna terdekat, satu slot per warna (biru ke 1C walau PETG karena tidak ada biru lain).
        assertEquals(listOf("1C", "1A", "1B"), ColorMapping.suggest(palette, doubleArrayOf(0.2, 0.5, 0.3), cfs, pla))
        // Lebih banyak warna daripada slot terisi: slot dipakai ulang, bukan slot kosong.
        val four = ColorMapping.suggest(palette + ModelColor(0xFFFFFFFF.toInt(), "Putih"), null, cfs, pla)
        assertTrue(four.all { it in setOf("1A", "1B", "1C") })
    }

    @Test
    fun planGroupsColoursSharingASlot() {
        val palette = listOf(red, green, blue)
        val plan = ColorMapping.plan(palette, listOf("1B", "1A", "1B"), cfs, pla)!!
        // Satu alat per slot, urut slot: T0 = 1A (hijau model), T1 = 1B.
        assertEquals(listOf("1A", "1B"), plan.tools.map { it.slot })
        assertEquals(listOf(1, 0, 1), plan.toolOf)
        // Warna & jenis alat dari isi CFS.
        assertEquals(ToolSpec("1A", "#FF0000", "PLA"), plan.tools[0])
        // Tanpa CFS: warna model dan jenis dari profil.
        val offline = ColorMapping.plan(palette, listOf("2A", "2A", "1D"), null, pla)!!
        assertEquals(listOf(ToolSpec("1D", blue.hex, "PLA"), ToolSpec("2A", red.hex, "PLA")), offline.tools)
        // Semua warna satu slot, atau multi-warna mati → cetak satu warna.
        assertNull(ColorMapping.plan(palette, listOf("1A", "1A", "1A"), cfs, pla))
        assertNull(ColorMapping.plan(palette, emptyList(), cfs, pla))
    }

    @Test
    fun sendPlanChecksEverySlot() {
        val tools = listOf(ToolSpec("1A", "#FF0000", "PLA"), ToolSpec("1C", "#0000FF", "PETG"))
        val ready = FilamentRouting.planTools(tools, cfs, pla) as FeedPlan.Ready
        assertEquals(
            FeedTarget.CfsTools(listOf(FeedTarget.Cfs(1, 0, "PLA", "#FF0000"), FeedTarget.Cfs(1, 2, "PETG", "#0000FF"))),
            ready.target,
        )
        assertTrue(ready.summary.contains("T1A→1A"))
        assertNotNull("1C berisi PETG, profil PLA", ready.warning)
        assertTrue(FilamentRouting.planTools(listOf(tools[0], ToolSpec("1D", "#FFFFFF", "PLA")), cfs, pla) is FeedPlan.Blocked) // kosong
        assertTrue(FilamentRouting.planTools(listOf(tools[0], ToolSpec("2A", "#FFFFFF", "PLA")), cfs, pla) is FeedPlan.Blocked) // unit tidak ada
        assertTrue(FilamentRouting.planTools(listOf(tools[0], tools[0]), cfs, pla) is FeedPlan.Blocked) // slot ganda
        assertTrue(FilamentRouting.planTools(tools, CfsInfo.NONE, pla) is FeedPlan.Blocked) // tanpa CFS
        val unknown = FilamentRouting.planTools(tools, null, pla) as FeedPlan.Ready
        assertNotNull(unknown.warning)
    }

    @Test
    fun startCommandsMapEveryToolToItsSlot() {
        val path = "/mnt/UDISK/printer_data/gcodes/dua-warna.gcode"
        val feed = FeedTarget.CfsTools(listOf(FeedTarget.Cfs(1, 0, "PLA", "#FF0000"), FeedTarget.Cfs(2, 3, "PLA", "#0000FF")))
        assertEquals(
            listOf(
                """{"method":"set","params":{"colorMatch":{"path":"$path","list":[""" +
                    """{"id":"T1A","type":"PLA","color":"#FF0000","boxId":1,"materialId":0},""" +
                    """{"id":"T1B","type":"PLA","color":"#0000FF","boxId":2,"materialId":3}]}}}""",
                """{"method":"set","params":{"multiColorPrint":{"gcode":"$path","enableSelfTest":0}}}""",
            ),
            CrealityLink.startCommands(path, feed, multiColor = true),
        )
    }

    @Test
    fun historyKeepsColourMappingAndGcodeKeepsTools() {
        val p = SliceParams("hyper-pla", 0.4, ResultOption.STANDARD, colorSlots = listOf("1A", "2C"))
        assertEquals(p.colorSlots, PrintHistory.decodeParams(PrintHistory.encode(p)).colorSlots)
        assertEquals(emptyList<String>(), PrintHistory.decodeParams(PrintHistory.encode(p.copy(colorSlots = emptyList()))).colorSlots)
        // Warna filamen pilihan ikut tersimpan di riwayat; nilai rusak dibuang.
        assertEquals("#E02424", PrintHistory.decodeParams(PrintHistory.encode(p.copy(filamentColor = "#E02424"))).filamentColor)
        assertEquals(null, PrintHistory.decodeParams(PrintHistory.encode(p)).filamentColor)
        assertEquals(null, PrintHistory.decodeParams(PrintHistory.encode(p.copy(filamentColor = "merah"))).filamentColor)
        // Cetak ulang dari riwayat membaca alat dari kepala G-code.
        val g = Files.createTempFile("tools", ".gcode").toFile()
        g.writeText("; generated\n; filament_colour = #FF0000;#0000FF\n; filament_type = PLA;PETG\n; filament_slot = 1A;2C\nG28\n")
        assertEquals(listOf(ToolSpec("1A", "#FF0000", "PLA"), ToolSpec("2C", "#0000FF", "PETG")), GcodeTools.read(g))
        g.writeText("; filament_colour = #FF0000\n; filament_slot = 1A\n")
        assertTrue(GcodeTools.read(g).isEmpty())
    }

    @Test
    fun viewerMeshCarriesColourOfEveryTriangle() {
        val sample = SampleModels.twoColorCube()
        val g = Geometry.mesh(sample)
        val pal = g.palette!!
        assertArrayEquals(floatArrayOf(0xE6 / 255f, 0xE6 / 255f, 0xE6 / 255f, 0xE5 / 255f, 0x39 / 255f, 0x35 / 255f), pal, 1e-6f)
        val ids = sample.colors!!.ids
        for (v in 0 until g.vertexCount) {
            assertEquals(ids[v / 3], g.data.get(v * Geometry.MESH_STRIDE + 11))
        }
        // Mesh besar yang disederhanakan untuk tampilan tetap membawa warnanya.
        val big = SampleModels.cylinder(segments = 2000)
        val half = big.triangleCount / 2
        val colored = Mesh("silinder", big.tris, MeshColors(ByteArray(big.triangleCount) { if (it < half) 0 else 1 }, listOf(red, blue)))
        val small = Geometry.mesh(colored, maxTris = 1000)
        assertTrue(small.decimated)
        assertNotNull(small.palette)
        val seen = (0 until small.vertexCount).map { small.data.get(it * Geometry.MESH_STRIDE + 11).toInt() }.toSet()
        assertEquals(setOf(0, 1), seen)
        // Model satu warna: tanpa palet, byte warna 0.
        assertNull(Geometry.mesh(SampleModels.cube()).palette)
    }
}
