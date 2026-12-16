package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.CrealityLink
import com.filatune.k2.backend.printer.FeedPlan
import com.filatune.k2.backend.printer.FeedTarget
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.printer.FilamentSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bentuk `boxsInfo` mengikuti klien OrcaSlicer (CrealityPrintAgent); bukan rekaman dari printer pengguna. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CfsTest {
    private val pla = FilamentCatalog.byId("hyper-pla")!!
    private val petg = FilamentCatalog.byId("hyper-petg")!!
    private val plaCf = FilamentCatalog.byId("hyper-pla-cf")!!

    private fun info(json: String) = CfsInfo.parse(JSONObject(json))!!

    /** Unit id 1 nonaktif, id 2 & 3 aktif → dinomori ulang 1 & 2; type 1 = spool holder luar. */
    private val twoBoxes = """
        {"boxsInfo":{"materialBoxs":[
          {"id":0,"state":1,"type":1,"materials":[{"id":0,"state":1,"vendor":"Generic","type":"TPU","name":"","color":"#0112233"}]},
          {"id":1,"state":0,"type":0,"materials":[{"id":0,"state":1,"vendor":"X","type":"ABS","name":"ABS","color":"#0000000"}]},
          {"id":3,"state":1,"type":0,"materials":[
             {"id":0,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0FF0000","percent":80},
             {"id":2,"state":1,"vendor":"Creality","type":"PETG","name":"Hyper PETG","color":"#000FF00"}]},
          {"id":2,"state":1,"type":0,"materials":[
             {"id":0,"state":0,"vendor":"","type":"","name":"","color":""},
             {"id":1,"state":1,"vendor":"Generic","type":"PLA-CF","name":"","color":"#0333333"},
             {"id":2,"state":1,"vendor":"Generic","type":"PETG","name":"","color":"#00000FF"},
             {"id":3,"state":0,"vendor":"","type":"","name":"","color":""}]}
        ]}}
    """.trimIndent()

    @Test
    fun parsesBoxesRenumbersAndNormalizesColors() {
        val i = info(twoBoxes)
        assertTrue(i.detected)
        assertEquals(2, i.boxCount)
        assertEquals(8, i.slots.size) // slot yang tidak dilaporkan tetap ada sebagai kosong
        // Unit id 2 → CFS 1, unit id 3 → CFS 2 (urut id, yang nonaktif dilewati).
        val s1b = i.slot(1, 1)!!
        assertTrue(s1b.loaded)
        assertEquals("PLA-CF", s1b.type)
        assertEquals("#333333", s1b.color)
        assertEquals("1B", s1b.label)
        assertFalse(i.slot(1, 0)!!.loaded)
        val s2a = i.slot(2, 0)!!
        assertEquals("Hyper PLA", s2a.content)
        assertEquals("#FF0000", s2a.color)
        assertEquals(80, s2a.percent)
        assertFalse(i.slot(2, 1)!!.loaded) // tidak dilaporkan
        assertEquals("Hyper PETG", i.slot(2, 2)!!.name)
        assertNull("firmware lama: status dipilih tidak diketahui", s2a.selected)
        val ext = i.external!!
        assertTrue(ext.external)
        assertEquals("Spool holder", ext.label)
        assertEquals("#112233", ext.color)
        assertEquals(listOf("1B", "1C", "2A", "2C"), i.loaded.map { it.label })
        // Diagnosis: data mentah & jumlah kotak yang dilaporkan disimpan.
        assertEquals(4, i.reportedBoxes)
        assertTrue(i.raw!!.contains("materialBoxs"))
        assertFalse(i.disconnectedFlag)
    }

    @Test
    fun distinguishesNoCfsReplies() {
        assertTrue(CfsInfo.NONE.disconnectedFlag)
        val onlyHolder = info("""{"boxsInfo":{"materialBoxs":[{"id":0,"state":1,"type":1,"materials":[]}]}}""")
        assertFalse(onlyHolder.detected)
        assertFalse(onlyHolder.disconnectedFlag)
        assertEquals(1, onlyHolder.reportedBoxes)
        assertFalse(onlyHolder.external!!.loaded)
    }

    @Test
    fun threeStateFirmwareMarksSelectedSlot() {
        val i = info(
            """{"boxsInfo":{"materialBoxs":[{"id":1,"state":1,"type":0,"materials":[
                {"id":0,"state":2,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0FFFFFF"},
                {"id":1,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0000000"}]}]}}""",
        )
        assertEquals(false, i.slot(1, 0)!!.selected)
        assertEquals(true, i.slot(1, 1)!!.selected)
        // Dua slot sama cocoknya: Otomatis memilih slot yang sedang aktif.
        val p = FilamentRouting.plan(FilamentSource.Auto, i, pla) as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(1, 1, "PLA", "#000000"), p.target)
    }

    @Test
    fun chosenFilamentColorPicksTheSlotWithThatColor() {
        val i = info(
            """{"boxsInfo":{"materialBoxs":[{"id":1,"state":1,"type":0,"materials":[
                {"id":0,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0FFFFFF"},
                {"id":1,"state":1,"vendor":"Generic","type":"PLA","name":"PLA","color":"#0D42020"},
                {"id":2,"state":1,"vendor":"Creality","type":"PETG","name":"Hyper PETG","color":"#02060E0"}]}]}}""",
        )
        // Tanpa pilihan warna: nama bahan yang sama persis (1A) menang.
        assertEquals(FeedTarget.Cfs(1, 0, "PLA", "#FFFFFF"), (FilamentRouting.plan(FilamentSource.Auto, i, pla) as FeedPlan.Ready).target)
        // Warna merah dipilih: slot PLA merah (1B) diutamakan walau namanya berbeda.
        val red = FilamentRouting.plan(FilamentSource.Auto, i, pla, "#e02424") as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(1, 1, "PLA", "#D42020"), red.target)
        assertNull(red.warning)
        assertTrue(red.summary.contains("Merah"))
        // Warna biru hanya ada di slot PETG: bahan tetap harus cocok, jadi PLA dipakai dengan peringatan warna.
        val blue = FilamentRouting.plan(FilamentSource.Auto, i, pla, "#2563EB") as FeedPlan.Ready
        assertEquals(1, (blue.target as FeedTarget.Cfs).box)
        assertTrue(blue.target.let { it is FeedTarget.Cfs && it.slot != 2 })
        assertTrue(blue.warning!!.contains("Biru"))
        // Isi CFS belum terbaca: colorMatch memakai warna pilihan.
        val manual = FilamentRouting.plan(FilamentSource.Slot(2, 3), null, pla, "#22c55e") as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(2, 3, "PLA", "#22C55E"), manual.target)
    }

    @Test
    fun printerWithoutCfsAndMalformedReplies() {
        val none = info("""{"boxsInfo":{"materialBoxs":[{"id":0,"state":1,"type":1,"materials":[]}]}}""")
        assertFalse(none.detected)
        assertNotNull(none.external)
        assertFalse(none.external!!.loaded)
        assertNull(CfsInfo.parse(JSONObject("""{"state":1}""")))
        assertEquals(null, CfsInfo.normalizeColor("merah"))
        assertEquals("#ABCDEF", CfsInfo.normalizeColor("abcdef"))
        assertEquals("#ABCDEF", CfsInfo.normalizeColor("#ABCDEF80"))
    }

    @Test
    fun automaticRoutingFallsBackToSpoolHolder() {
        val nothing = FilamentRouting.plan(FilamentSource.Auto, null, pla) as FeedPlan.Ready
        assertEquals(FeedTarget.SpoolHolder, nothing.target)
        assertTrue(nothing.summary.contains("spool holder"))
        val none = FilamentRouting.plan(FilamentSource.Auto, CfsInfo.NONE, pla) as FeedPlan.Ready
        assertEquals(FeedTarget.SpoolHolder, none.target)
    }

    @Test
    fun automaticRoutingPicksMatchingSlotOrBlocks() {
        val i = info(twoBoxes)
        // Nama persis (skor 3) mengalahkan jenis sama (skor 2): PETG → 2C, bukan 1C.
        val p = FilamentRouting.plan(FilamentSource.Auto, i, petg) as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(2, 2, "PETG", "#00FF00"), p.target)
        // Serat karbon harus sama: PLA-CF tidak boleh masuk slot PLA biasa.
        val cf = FilamentRouting.plan(FilamentSource.Auto, i, plaCf) as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(1, 1, "PLA-CF", "#333333"), cf.target)
        val abs = FilamentRouting.plan(FilamentSource.Auto, i, FilamentCatalog.byId("hyper-abs")!!)
        assertTrue(abs is FeedPlan.Blocked)
        assertTrue(abs.summary.contains("ABS"))
        assertTrue(FilamentRouting.plan(FilamentSource.Auto, i, null) is FeedPlan.Blocked)
    }

    @Test
    fun manualChoices() {
        val i = info(twoBoxes)
        assertEquals(FeedTarget.SpoolHolder, (FilamentRouting.plan(FilamentSource.SpoolHolder, i, pla) as FeedPlan.Ready).target)
        assertTrue(FilamentRouting.plan(FilamentSource.Slot(1, 0), i, pla) is FeedPlan.Blocked) // kosong
        assertTrue(FilamentRouting.plan(FilamentSource.Slot(3, 0), i, pla) is FeedPlan.Blocked) // unit tidak ada
        assertTrue(FilamentRouting.plan(FilamentSource.Slot(1, 0), CfsInfo.NONE, pla) is FeedPlan.Blocked)
        val mismatch = FilamentRouting.plan(FilamentSource.Slot(1, 2), i, pla) as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(1, 2, "PETG", "#0000FF"), mismatch.target)
        assertNotNull(mismatch.warning)
        val unknown = FilamentRouting.plan(FilamentSource.Slot(2, 3), null, pla) as FeedPlan.Ready
        assertEquals(FeedTarget.Cfs(2, 3, "PLA", "#FFFFFF"), unknown.target)
        assertNotNull(unknown.warning)
    }

    @Test
    fun sourcePreferenceRoundTrip() {
        listOf(FilamentSource.Auto, FilamentSource.SpoolHolder, FilamentSource.Slot(2, 3)).forEach {
            assertEquals(it, FilamentSource.decode(it.encode()))
        }
        assertEquals(FilamentSource.Auto, FilamentSource.decode("cfs:9:9"))
        assertEquals(FilamentSource.Auto, FilamentSource.decode(null))
    }

    @Test
    fun startCommandsMatchCrealityClient() {
        val path = "/mnt/UDISK/printer_data/gcodes/kubus.gcode"
        assertEquals(
            listOf(
                """{"method":"set","params":{"colorMatch":{"path":"$path","list":[{"id":"T1A","type":"PETG","color":"#00FF00","boxId":2,"materialId":2}]}}}""",
                """{"method":"set","params":{"multiColorPrint":{"gcode":"$path","enableSelfTest":0}}}""",
            ),
            CrealityLink.startCommands(path, FeedTarget.Cfs(2, 2, "PETG", "#00FF00"), multiColor = true),
        )
        assertEquals(
            listOf("""{"method":"set","params":{"opGcodeFile":"printprt:$path","enableSelfTest":0}}"""),
            CrealityLink.startCommands(path, FeedTarget.SpoolHolder, multiColor = true),
        )
        assertEquals(
            listOf("""{"method":"set","params":{"opGcodeFile":"printprt:$path"}}"""),
            CrealityLink.startCommands(path, FeedTarget.SpoolHolder, multiColor = false),
        )
    }
}
