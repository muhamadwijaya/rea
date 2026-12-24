package com.filatune.k2

import com.filatune.k2.backend.slicer.ColorSplit
import com.filatune.k2.backend.slicer.EntryDir
import com.filatune.k2.backend.slicer.Geo
import com.filatune.k2.backend.slicer.MeshSlicer
import com.filatune.k2.backend.slicer.PolygonBuilder
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SplitJoint
import com.filatune.k2.backend.slicer.SplitOptions
import com.filatune.k2.backend.slicer.SplitResult
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.slicer.ToolSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class ColorSplitTest {
    private val red = ModelColor(0xFFE53935.toInt(), "Merah")
    private val blue = ModelColor(0xFF1E88E5.toInt(), "Biru")
    private val two = ToolPlan(listOf(0, 1), listOf(ToolSpec("1A", "#E53935", "PLA"), ToolSpec("1B", "#1E88E5", "PLA")))

    private fun colored(tris: FloatArray, firstCount: Int) =
        Mesh("uji", tris, MeshColors(ByteArray(tris.size / 9) { if (it < firstCount) 0 else 1 }, listOf(red, blue)))

    private fun split(mesh: Mesh, o: SplitOptions = SplitOptions(enabled = true)): SplitResult =
        requireNotNull(ColorSplit.compute(mesh, two, o, layerHeight = 0.2, firstLayer = 0.2, lineWidth = 0.42))

    @Test
    fun stackedPartsGetVerticalPegsWithClearance() {
        val bottom = SampleModels.box(100f, 100f, 0f, 130f, 130f, 10f)
        val top = SampleModels.box(100f, 100f, 10f, 130f, 130f, 20f)
        val r = split(colored(bottom + top, 12))
        assertEquals(2, r.parts.size)
        assertTrue("ada pasak tegak", r.joints.isNotEmpty() && r.joints.none { it.side })
        assertTrue(r.joints.all { it.peg == 0 && it.socket == 1 })
        val lower = r.parts.first { it.tool == 0 }
        val upper = r.parts.first { it.tool == 1 }
        // Pasak menonjol dari bagian bawah ke atas bidang sambungan (z = 10), sedalam ±4 mm.
        assertTrue("puncak pasak ${lower.bounds[5]}", lower.bounds[5] in 13.5f..14.8f)
        assertTrue(lower.volume > 30.0 * 30 * 10)
        // Lubang di bagian atas sedikit lebih besar daripada pasak (celah per sisi).
        val pegVol = lower.volume - 30.0 * 30 * 10
        val holeVol = 30.0 * 30 * 10 - upper.volume
        assertTrue("lubang $holeVol > pasak $pegVol", holeVol > pegVol)
        assertEquals(1, r.pairs.size)
        assertTrue(r.pairs[0].pegs >= 2)
    }

    @Test
    fun sideBySidePartsGetDiamondKeys() {
        val left = SampleModels.box(100f, 100f, 0f, 120f, 130f, 20f)
        val right = SampleModels.box(120f, 100f, 0f, 140f, 130f, 20f)
        val r = split(colored(left + right, 12))
        assertEquals(2, r.parts.size)
        assertTrue("ada kunci samping", r.joints.isNotEmpty() && r.joints.all { it.side })
        val keyed = r.parts.first { it.pegs > 0 }
        val other = r.parts.first { it.sockets > 0 }
        assertTrue(keyed.tool != other.tool)
        // Kunci menonjol melewati bidang sambungan x = 120.
        if (keyed.tool == 0) assertTrue(keyed.bounds[3] > 121f) else assertTrue(keyed.bounds[0] < 119f)
    }

    @Test
    fun flatJointKeepsPartsExact() {
        val bottom = SampleModels.box(100f, 100f, 0f, 130f, 130f, 10f)
        val top = SampleModels.box(100f, 100f, 10f, 130f, 130f, 20f)
        val r = split(colored(bottom + top, 12), SplitOptions(enabled = true, joint = SplitJoint.FLAT))
        assertTrue(r.joints.isEmpty())
        assertEquals(1, r.pairs.size)
        // Tanpa pasak: volume total sama dengan model; bidang sambungan bisa bergeser paling banyak satu layer.
        assertTrue(abs(r.parts.sumOf { it.volume } - 18000.0) < 1.0)
        for (p in r.parts) assertTrue("volume ${p.volume}", abs(p.volume - 9000.0) <= 30.0 * 30 * 0.2 + 1)
    }

    @Test
    fun twoColourSampleSplitsIntoTwoPrintableParts() {
        val mesh = SampleModels.byId("two-color")!!.build().placed(100.0, com.filatune.k2.backend.slicer.Orientation.NONE, 175.0, 175.0)
        val r = split(mesh)
        assertEquals(2, r.parts.size)
        assertTrue(r.parts.all { it.tris.isNotEmpty() && it.tris.size % 9 == 0 })
        assertTrue(r.joints.isNotEmpty())
    }

    /** Benda putar tertutup: jari-jari [r0] di z0 sampai [r1] di z1, dengan tutup bawah & atas. */
    private fun frustum(r0: Float, z0: Float, r1: Float, z1: Float, cx: Float = 150f, cy: Float = 150f, seg: Int = 96): FloatArray {
        val out = ArrayList<Float>()
        fun p(r: Float, a: Int, z: Float) = floatArrayOf(cx + r * kotlin.math.cos(2 * Math.PI * a / seg).toFloat(), cy + r * kotlin.math.sin(2 * Math.PI * a / seg).toFloat(), z)
        fun tri(a: FloatArray, b: FloatArray, c: FloatArray) { a.forEach { out += it }; b.forEach { out += it }; c.forEach { out += it } }
        for (a in 0 until seg) {
            val b0 = p(r0, a, z0); val b1 = p(r0, a + 1, z0); val t0 = p(r1, a, z1); val t1 = p(r1, a + 1, z1)
            tri(b0, b1, t1); tri(b0, t1, t0)
            tri(floatArrayOf(cx, cy, z0), b1, b0)
            tri(floatArrayOf(cx, cy, z1), t0, t1)
        }
        return out.toFloatArray()
    }

    /** Selisih terbesar jari-jari titik permukaan luar bagian atas dari kerucut aslinya. */
    private fun coneError(tris: FloatArray, r0: Float, z0: Float, r1: Float, z1: Float): Double {
        var worst = 0.0
        var k = 0
        while (k < tris.size) {
            val x = tris[k] - 150.0; val y = tris[k + 1] - 150.0; val z = tris[k + 2].toDouble()
            k += 3
            if (z < z0 + 0.5 || z > z1 - 0.5) continue
            val ideal = r0 + (r1 - r0) * (z - z0) / (z1 - z0)
            val r = kotlin.math.hypot(x, y)
            if (r < ideal - 0.6) continue // titik dalam (lubang pasak, bidang sambungan)
            worst = maxOf(worst, kotlin.math.abs(r - ideal))
        }
        return worst
    }

    @Test
    fun smoothingFollowsTheOriginalSurfaceInsteadOfLayerSteps() {
        val lower = frustum(15f, 0f, 15f, 10f)
        val upper = frustum(15f, 10f, 3f, 25f)
        val mesh = colored(lower + upper, lower.size / 9)
        val smooth = split(mesh)
        val stepped = split(mesh, SplitOptions(enabled = true, smooth = false))
        val top = { r: SplitResult -> r.parts.first { it.tool == 1 }.tris }
        val eSmooth = coneError(top(smooth), 15f, 10f, 3f, 25f)
        val eStep = coneError(top(stepped), 15f, 10f, 3f, 25f)
        assertTrue("bertangga $eStep", eStep > 0.06)
        assertTrue("halus $eSmooth", eSmooth < 0.03)
        // Volume & sambungan sama: penghalusan hanya menggeser permukaan luar.
        assertEquals(stepped.joints.size, smooth.joints.size)
    }

    @Test
    fun autoLayoutFlipsAnOverhangingPartOntoItsWideFace() {
        // Bagian atas melebar seperti corong (overhang 56°): dibalik agar sisi lebarnya di plat.
        val lower = frustum(5f, 0f, 5f, 10f)
        val upper = frustum(5f, 10f, 20f, 20f)
        val r = split(colored(lower + upper, lower.size / 9))
        val funnel = r.parts.first { it.tool == 1 }
        assertTrue("overhang tegak ${funnel.overhangUpright}", funnel.overhangUpright > 500)
        assertTrue("overhang ${funnel.overhang}", funnel.overhang < funnel.overhangUpright * 0.1)
        assertTrue(!funnel.best.isNone)
        // Bagian halus yang dibalik tetap utuh saat dipotong ulang: penampang sesuai corong (sisi lebar di plat).
        val placed = Mesh("corong", funnel.tris).placed(100.0, funnel.best, 150.0, 150.0)
        val geo = com.filatune.k2.backend.slicer.Geo()
        val ms = com.filatune.k2.backend.slicer.MeshSlicer(placed)
        for (z in listOf(1.0, 3.0, 4.5)) {
            val area = geo.clean(com.filatune.k2.backend.slicer.PolygonBuilder.build(ms.slice(z), geo.gf, 0.01), minArea = 0.05).area
            val r = 20 - 1.5 * z
            assertTrue("z=$z luas $area", abs(area - Math.PI * r * r) < Math.PI * r * r * 0.02)
        }
        // Bagian bawah (silinder dengan pasak di atas) sudah baik dalam posisi tegak.
        assertTrue(r.parts.first { it.tool == 0 }.best.isNone)
        assertStraight(r)
    }

    /** Semua posisi otomatis rebah lurus di plat: putaran kelipatan 90°, tidak miring. */
    private fun assertStraight(r: SplitResult) {
        for (p in r.parts) for (a in listOf(p.best.x, p.best.y, p.best.z)) assertEquals("sudut $a", 0.0, Math.IEEEremainder(a, 90.0), 1e-9)
    }

    @Test
    fun tallPartStandingOnTopIsLaidFlatOnThePlate() {
        // Tiang tinggi di atas alas lebar: berdiri tegak hanya bertumpu di bidang sambungan kecil, jadi direbahkan
        // ke sisi datarnya yang lebar (tetap tanpa support).
        val base = SampleModels.box(0f, 0f, 0f, 40f, 40f, 4f)
        val pillar = SampleModels.box(14f, 14f, 4f, 26f, 26f, 44f)
        val r = split(colored(base + pillar, base.size / 9))
        val top = r.parts.first { it.tool == 1 }
        assertTrue(!top.best.isNone)
        // Hanya langit-langit lubang pasak yang perlu support, kira-kira sama dengan posisi tegak.
        assertTrue("overhang ${top.overhang} vs ${top.overhangUpright}", top.overhang <= top.overhangUpright + 25.0)
        assertTrue(r.parts.first { it.tool == 0 }.best.isNone)
        assertStraight(r)
        // Rebah: tinggi cetak sama dengan lebar tiang, bukan tingginya.
        val placed = Mesh("tiang", top.tris).placed(100.0, top.best, 150.0, 150.0)
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (k in 2 until placed.tris.size step 3) { lo = minOf(lo, placed.tris[k]); hi = maxOf(hi, placed.tris[k]) }
        assertEquals(0f, lo, 1e-3f)
        assertEquals(12f, hi - lo, 0.5f)
    }

    private fun sphere(cx: Float, cy: Float, cz: Float, r: Float, seg: Int, rings: Int): FloatArray {
        val out = ArrayList<Float>()
        fun p(i: Int, j: Int): FloatArray {
            val th = PI * j / rings; val ph = 2 * PI * i / seg
            return floatArrayOf(cx + (r * sin(th) * cos(ph)).toFloat(), cy + (r * sin(th) * sin(ph)).toFloat(), cz + (r * cos(th)).toFloat())
        }
        for (j in 0 until rings) for (i in 0 until seg) {
            val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
            if (j != 0) { a.forEach { out += it }; d.forEach { out += it }; b.forEach { out += it } }
            if (j != rings - 1) { b.forEach { out += it }; d.forEach { out += it }; c.forEach { out += it } }
        }
        return out.toFloatArray()
    }

    @Test
    fun embeddedEyeGetsAStraightHiddenEntry() {
        // Bola mata hitam terbenam di bola putih: bagian dalamnya lebih lebar dari lubangnya (terkunci). Bagian yang
        // terhalang dipangkas di dalam saja, jadi mata menjadi colokan lurus keluar ke belakang (+y) tanpa mengubah
        // warna luar, dan tidak ada baji hitam panjang ke tengah bola.
        val ball = sphere(150f, 150f, 20f, 20f, 96, 48)
        val eye = sphere(150f, 167.5f, 24f, 4f, 32, 16)
        val mesh = colored(ball + eye, ball.size / 9)
        val r = split(mesh)
        assertEquals(2, r.parts.size)
        assertEquals(0, r.baseTool)
        val black = r.parts.first { it.tool == 1 }
        val e = requireNotNull(black.entry)
        assertEquals(EntryDir.BACK, e.dir)
        assertTrue("dipangkas ${e.moved}", e.moved > 1.0)
        assertTrue("warna luar ${e.visible}", e.visible < 1.0)
        assertTrue("tanpa baji ke tengah: y ${black.bounds[1]}", black.bounds[1] > 158f)
        assertTrue(black.bounds[4] > 170.5f)
    }

    @Test
    fun beltBetweenTwoCapsIsStackedWithPegs() {
        // Sabuk hitam di tengah bola putih: putih menjadi dua keping. Dirakit bertumpuk (keping atas setelah sabuk),
        // jadi kedua bidang sambungan mendapat pasak tegak.
        val ball = sphere(150f, 150f, 20f, 20f, 96, 48)
        val ids = ByteArray(ball.size / 9) { t ->
            val z = (ball[t * 9 + 2] + ball[t * 9 + 5] + ball[t * 9 + 8]) / 3
            if (z in 16f..23f) 1 else 0
        }
        val r = split(Mesh("sabuk", ball, MeshColors(ids, listOf(red, blue))))
        val belt = r.parts.first { it.tool == 1 }
        val caps = r.parts.first { it.tool == 0 }
        assertTrue("pasak sabuk ${belt.pegs}/${belt.sockets}", belt.pegs > 0 && belt.sockets > 0)
        assertTrue("pasak putih ${caps.pegs}/${caps.sockets}", caps.pegs > 0 && caps.sockets > 0)
        assertTrue(requireNotNull(belt.entry).dir.vertical)
        assertTrue(requireNotNull(caps.entry).base)
        assertTrue(r.joints.none { it.side })
    }

    /** Isi (mm³) yang ditempati dua bagian sekaligus, dari irisan tiap 0,1 mm. */
    private fun overlap(a: FloatArray, b: FloatArray, z0: Double, z1: Double): Double {
        val geo = Geo()
        val sa = MeshSlicer(Mesh("a", a)); val sb = MeshSlicer(Mesh("b", b))
        var v = 0.0
        var z = z0 + 0.05
        while (z < z1) {
            val pa = PolygonBuilder.build(sa.slice(z), geo.gf, 0.0)
            val pb = PolygonBuilder.build(sb.slice(z), geo.gf, 0.0)
            if (!pa.isEmpty && !pb.isEmpty) v += geo.inter(pa, pb).area * 0.1
            z += 0.1
        }
        return v
    }

    @Test
    fun wavyColourBorderGivesSmoothPartsThatDoNotCollide() {
        // Tutup hijau dengan batas bergelombang di bola putih: batas warna miring landai melintasi banyak layer.
        // Bagian dalam mengikuti jarak 3D ke permukaan, jadi bidang sambungan di layer berurutan hanya bergeser
        // sedikit (tidak melompat/bergerigi), dan kedua bagian tidak saling tembus.
        val ball = sphere(150f, 150f, 20f, 20f, 96, 48)
        val ids = ByteArray(ball.size / 9) { t ->
            val x = (ball[t * 9] + ball[t * 9 + 3] + ball[t * 9 + 6]) / 3 - 150f
            val y = (ball[t * 9 + 1] + ball[t * 9 + 4] + ball[t * 9 + 7]) / 3 - 150f
            val z = (ball[t * 9 + 2] + ball[t * 9 + 5] + ball[t * 9 + 8]) / 3
            if (z > 30f + 3f * sin(5 * kotlin.math.atan2(y, x))) 1 else 0
        }
        val mesh = Mesh("daun", ball, MeshColors(ids, listOf(red, blue)))
        val r = split(mesh)
        assertEquals(2, r.parts.size)
        val a = r.parts[0]; val b = r.parts[1]
        val both = overlap(a.tris, b.tris, 0.0, 40.0)
        assertTrue("tumpang tindih $both mm³", both < 0.5)
        // Bidang sambungan tidak bergerigi: dari layer ke layer penampang hijau hanya tumbuh (tidak maju-mundur) dan
        // tumbuhnya merata. Pembagian per irisan 2D dulu melompat beberapa mm di banyak layer (anak tangga); sekarang
        // paling banyak satu bidang datar (tempat dua sisi bertemu).
        val geo = Geo()
        val green = MeshSlicer(Mesh("hijau", r.parts.first { it.tool == 1 }.tris))
        val whole = MeshSlicer(mesh)
        var last: org.locationtech.jts.geom.Geometry? = null
        var back = 0.0
        var jumps = 0
        var z = 25.1
        while (z < 39.0) {
            val cur = PolygonBuilder.build(green.slice(z), geo.gf, 0.0)
            val inside = PolygonBuilder.build(whole.slice(z), geo.gf, 0.0)
            last?.let {
                back = maxOf(back, geo.diff(geo.inter(it, inside), cur).area)
                if (geo.diff(cur, it).area > 50.0) jumps++
            }
            last = cur
            z += 0.2
        }
        assertTrue("penampang hijau mundur $back mm²", back < 1.0)
        assertTrue("lompatan $jumps", jumps <= 1)
    }
}
