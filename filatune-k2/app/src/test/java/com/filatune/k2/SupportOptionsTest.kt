package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.InterfacePattern
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceProgress
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.SliceStage
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPattern
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Pilihan support & raft benar-benar mengubah G-code yang dihasilkan slicer internal. */
class SupportOptionsTest {

    /** Folder baru per slicing: nama file G-code sama untuk model & profil yang sama. */
    private val out: File get() = Files.createTempDirectory("support").toFile()

    private fun profile(option: ResultOption = ResultOption.STANDARD): ProfileValues =
        (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, option) as ProfileResult.Ready).values

    private fun slice(
        mesh: Mesh,
        so: SupportOptions,
        progress: (SliceProgress) -> Unit = {},
        cancelled: () -> Boolean = { false },
        threads: Int = 1,
    ): SliceResult =
        Slicer(SliceSettings(profile(), support = so), threads).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out, progress, cancelled)

    private fun SliceResult.mm(f: Feature) = stats.featureMm[f] ?: 0.0
    private fun SliceResult.supportMm() = mm(Feature.SUPPORT) + mm(Feature.SUPPORT_INTERFACE)
    private fun segLength(seg: FloatArray): Double {
        var len = 0.0
        for (k in 0 until seg.size / 4) len += Math.hypot((seg[4 * k + 2] - seg[4 * k]).toDouble(), (seg[4 * k + 3] - seg[4 * k + 1]).toDouble())
        return len
    }

    private fun SliceResult.header() = gcode.readText().substringBefore(";LAYER_CHANGE")

    /** Lempeng di atas lempeng: dek atas menjorok di atas permukaan model (bukan di atas plat). */
    private fun shelf(): Mesh = Mesh(
        "rak",
        SampleModels.box(0f, 0f, 0f, 40f, 20f, 4f) +
            SampleModels.box(0f, 0f, 4f, 8f, 20f, 20f) +
            SampleModels.box(0f, 0f, 20f, 40f, 20f, 23f),
    )

    /** Jembatan pendek: bentang 8 mm di antara dua pilar. */
    private fun shortBridge(): Mesh = Mesh(
        "jembatan-pendek",
        SampleModels.box(0f, 0f, 0f, 10f, 20f, 12f) +
            SampleModels.box(18f, 0f, 0f, 28f, 20f, 12f) +
            SampleModels.box(0f, 0f, 12f, 28f, 20f, 15f),
    )

    @Test
    fun treeSupportUsesLessMaterialThanNormal() {
        val bridge = SampleModels.bridge()
        val normal = slice(bridge, SupportOptions(type = SupportType.NORMAL))
        val tree = slice(bridge, SupportOptions().withStyle(SupportStyle.TREE_SLIM))
        assertTrue("normal ${normal.mm(Feature.SUPPORT)}", normal.mm(Feature.SUPPORT) > 500)
        assertTrue("tree ${tree.mm(Feature.SUPPORT)}", tree.mm(Feature.SUPPORT) > 50)
        // Cabang menyatu ke beberapa batang: jejak support di plat jauh lebih kecil dari kolom normal.
        fun footprintMm(r: SliceResult) = r.preview.first().lines[Feature.SUPPORT]?.let { segLength(it) } ?: 0.0
        assertTrue("jejak tree ${footprintMm(tree)} vs normal ${footprintMm(normal)}", footprintMm(tree) < footprintMm(normal) * 0.5)
        println("support normal=${normal.mm(Feature.SUPPORT)} tree=${tree.mm(Feature.SUPPORT)} jejak ${footprintMm(normal)} / ${footprintMm(tree)}")
        assertTrue(tree.mm(Feature.SUPPORT_INTERFACE) > 50)
        assertTrue(tree.header().contains("; support_type = tree(auto)"))
        assertTrue(tree.header().contains("; support_style = tree_slim"))
        assertTrue(normal.header().contains("; support_type = normal(auto)"))
    }

    @Test
    fun everyStylePatternAndInterfaceSlices() {
        val bridge = SampleModels.bridge()
        for (style in SupportStyle.entries) {
            val r = slice(bridge, SupportOptions().withStyle(style))
            assertTrue("$style kosong", r.mm(Feature.SUPPORT) > 50)
        }
        for (pattern in SupportPattern.entries) {
            val r = slice(bridge, SupportOptions(type = SupportType.NORMAL, pattern = pattern, wallLoops = 1))
            assertTrue("$pattern kosong", r.mm(Feature.SUPPORT) > 50)
            assertTrue(r.header().contains("; support_base_pattern = ${pattern.name.lowercase()}"))
        }
        for (ip in InterfacePattern.entries) {
            val r = slice(bridge, SupportOptions(type = SupportType.NORMAL, interfacePattern = ip))
            assertTrue("$ip antarmuka kosong", r.mm(Feature.SUPPORT_INTERFACE) > 20)
        }
        // Isi lebih rapat = lebih banyak filamen support.
        val sparse = slice(bridge, SupportOptions(type = SupportType.NORMAL, patternSpacing = 4.0))
        val dense = slice(bridge, SupportOptions(type = SupportType.NORMAL, patternSpacing = 1.5))
        assertTrue(dense.mm(Feature.SUPPORT) > sparse.mm(Feature.SUPPORT) * 1.8)
        // Tanpa antarmuka atas: tidak ada lapisan rapat.
        val noIface = slice(bridge, SupportOptions(type = SupportType.NORMAL, topInterfaceLayers = 0, bottomInterfaceLayers = 0))
        assertEquals(0.0, noIface.mm(Feature.SUPPORT_INTERFACE), 1e-9)
    }

    @Test
    fun thresholdAngleControlsHowMuchIsSupported() {
        // Silinder rebah: sisi bawahnya melengkung dari datar ke tegak.
        val lying = SampleModels.cylinder(radius = 12f, height = 30f).placed(100.0, Orientation(90.0, 0.0, 0.0), 150.0, 150.0)
        fun run(angle: Int) = Slicer(SliceSettings(profile(), support = SupportOptions(type = SupportType.NORMAL, thresholdAngle = angle)))
            .slice(lying, out)
        val low = run(20)
        val high = run(70)
        assertTrue("20°: ${low.supportMm()} vs 70°: ${high.supportMm()}", high.supportMm() > low.supportMm() * 1.3)
    }

    @Test
    fun buildPlateOnlyKeepsSupportOffTheModel() {
        for (type in listOf(SupportType.NORMAL, SupportType.TREE)) {
            val anywhere = slice(shelf(), SupportOptions(onPlateOnly = false).withType(type))
            val plateOnly = slice(shelf(), SupportOptions(onPlateOnly = true).withType(type))
            assertTrue("$type di mana saja: ${anywhere.mm(Feature.SUPPORT)}", anywhere.mm(Feature.SUPPORT) > 100)
            assertTrue("$type hanya plat: ${plateOnly.mm(Feature.SUPPORT)}", plateOnly.mm(Feature.SUPPORT) < anywhere.mm(Feature.SUPPORT) * 0.25)
            assertTrue(plateOnly.warnings.any { "On build plate only" in it })
        }
    }

    @Test
    fun shortBridgesCanBeLeftUnsupported() {
        val supported = slice(shortBridge(), SupportOptions(type = SupportType.NORMAL))
        val skipped = slice(shortBridge(), SupportOptions(type = SupportType.NORMAL, supportBridges = false))
        assertTrue(supported.supportMm() > 50)
        assertEquals(0.0, skipped.supportMm(), 1e-9)
        assertTrue(skipped.warnings.any { "Don't support bridges" in it })
        assertTrue(skipped.mm(Feature.BRIDGE) > 20)
    }

    @Test
    fun raftLiftsModelAndPrintsUnderIt() {
        val p = profile()
        val plain = slice(SampleModels.cube(), SupportOptions())
        val raft = slice(SampleModels.cube(), SupportOptions(raftLayers = 3))
        assertEquals(plain.stats.layers + 3, raft.stats.layers)
        val g = raft.gcode.readText()
        assertTrue(g.contains("; raft_layers = 3"))
        // Layer pertama = dasar raft (support), skirt di sekelilingnya; tanpa brim.
        val first = g.substringAfter(";LAYER_CHANGE").substringBefore(";LAYER_CHANGE")
        assertTrue(first.contains(";TYPE:Support") && first.contains(";TYPE:Skirt"))
        assertTrue(!g.contains(";TYPE:Brim"))
        val shift = p.firstLayerHeight + 2 * p.layerHeight + p.support.topZ
        assertEquals(plain.stats.maxZ + shift, raft.stats.maxZ, 0.01)
        assertTrue(raft.mm(Feature.SUPPORT_INTERFACE) > 200)
    }

    @Test
    fun progressCoversEveryStageWithSampledOutlines() {
        val events = ArrayList<SliceProgress>()
        slice(SampleModels.bridge(), SupportOptions(type = SupportType.TREE), progress = { events += it })
        assertEquals(SliceStage.PREPARE, events.first().stage)
        assertEquals(1f, events.last().fraction, 1e-6f)
        assertTrue(events.zipWithNext().all { (a, b) -> b.fraction >= a.fraction - 1e-6f })
        val stages = events.map { it.stage }.distinct()
        assertEquals(listOf(SliceStage.PREPARE, SliceStage.CONTOURS, SliceStage.WALLS, SliceStage.SUPPORT, SliceStage.PATHS), stages)
        val outlines = events.mapNotNull { it.outline }
        assertTrue("${outlines.size} kontur", outlines.size in 10..Slicer.OUTLINE_SAMPLES + 1)
        assertTrue(outlines.zipWithNext().all { (a, b) -> b.z > a.z })
        assertTrue(outlines.all { o -> o.rings.sumOf { it.size } / 2 <= 400 })
        assertTrue(events.any { it.text == "Jalur & G-code 10/${it.layers}" })
    }

    @Test
    fun cancellingStopsSlicing() {
        for (threads in listOf(1, 4)) {
            var seen = 0
            try {
                slice(SampleModels.bridge(), SupportOptions(type = SupportType.NORMAL), progress = { seen++ }, cancelled = { seen > 20 }, threads = threads)
                fail("slicing harus berhenti ($threads thread)")
            } catch (e: CancellationException) {
                assertTrue("$threads thread: $seen", seen in 21..40)
            }
        }
    }

    @Test
    fun supportFootAddsAConnectedSolidPadOnThePlate() {
        val bridge = SampleModels.bridge()
        fun firstLayerSupport(r: SliceResult, layer: Int = 0) = r.preview[layer].lines[Feature.SUPPORT]?.let { segLength(it) } ?: 0.0
        val plain = slice(bridge, SupportOptions(type = SupportType.TREE, style = SupportStyle.TREE_SLIM).withStyle(SupportStyle.TREE_SLIM))
        val foot = slice(bridge, SupportOptions().withStyle(SupportStyle.TREE_SLIM).copy(footLayers = 2, footMargin = 2.0))
        val loose = slice(bridge, SupportOptions().withStyle(SupportStyle.TREE_SLIM).copy(footLayers = 2, footMargin = 2.0, footConnect = false))
        // Foot = isi padat: jauh lebih banyak garis support di layer plat, hanya di layer foot.
        assertTrue("${firstLayerSupport(foot)} vs ${firstLayerSupport(plain)}", firstLayerSupport(foot) > firstLayerSupport(plain) * 2)
        assertTrue(firstLayerSupport(foot, 1) > firstLayerSupport(plain, 1) * 2)
        assertEquals(firstLayerSupport(plain, 4), firstLayerSupport(foot, 4), firstLayerSupport(plain, 4) * 0.02)
        // Disambung = alas lebih luas daripada kaki terpisah.
        assertTrue(firstLayerSupport(foot) > firstLayerSupport(loose))
        assertTrue(foot.header().contains("; support_foot_layers = 2"))
        // Raft aktif → foot dilewati.
        val raft = slice(bridge, SupportOptions().withStyle(SupportStyle.TREE_SLIM).copy(footLayers = 2, raftLayers = 2))
        assertTrue(raft.warnings.any { it.startsWith("Support foot dilewati") })
        assertTrue(!raft.header().contains("support_foot_layers"))
    }

    @Test
    fun pillarAndOrganicStylesShapeSupportDifferently() {
        val bridge = SampleModels.bridge()
        val snug = slice(bridge, SupportOptions().withStyle(SupportStyle.SNUG))
        val pillar = slice(bridge, SupportOptions().withStyle(SupportStyle.PILLAR))
        val slim = slice(bridge, SupportOptions().withStyle(SupportStyle.TREE_SLIM))
        val organic = slice(bridge, SupportOptions().withStyle(SupportStyle.ORGANIC))
        // Di tengah ketinggian Pillar berupa banyak tiang bulat kecil (banyak segmen pendek), Snug beberapa garis panjang;
        // Organic menebal lebih cepat dari Tree Slim.
        fun midSegments(r: SliceResult) = (r.preview[r.preview.size / 4].lines[Feature.SUPPORT]?.size ?: 0) / 4
        assertTrue("${midSegments(pillar)} vs ${midSegments(snug)}", midSegments(pillar) > midSegments(snug) * 5)
        assertTrue("${organic.supportMm()} vs ${slim.supportMm()}", organic.supportMm() != slim.supportMm())
        assertTrue(pillar.header().contains("; support_style = pillar"))
    }

    @Test
    fun parallelSlicingWritesTheSameGcode() {
        // Pekerja paralel hanya menyiapkan geometri; urutan jalur tetap berurutan → file identik.
        val cases = listOf(
            SupportOptions().withStyle(SupportStyle.TREE_STRONG).copy(raftLayers = 2),
            SupportOptions(type = SupportType.NORMAL, onPlateOnly = true, bottomInterfaceLayers = 2),
        )
        for (so in cases) {
            val single = slice(SampleModels.bridge(), so, threads = 1)
            val multi = slice(SampleModels.bridge(), so, threads = 4)
            assertTrue(single.gcode.readText() == multi.gcode.readText())
            assertEquals(single.warnings, multi.warnings)
        }
    }
}
