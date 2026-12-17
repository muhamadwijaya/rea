package com.filatune.k2

import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.ui.viewer.Geometry
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** G-code melebihi kapasitas memori tidak ditolak: gerakan hampir segaris digabung, layer & posisi file tetap tepat. */
class LiveTimelineMergeTest {
    /** [layers] layer × [rings] lingkaran 360 segmen (lengkungan halus seperti dinding model organik). */
    private fun gcode(layers: Int, rings: Int): ByteArray {
        val sb = StringBuilder(40 * layers * rings * 361)
        sb.append("G90\nM83\nM204 S10000\n")
        for (l in 1..layers) {
            val z = String.format(Locale.US, "%.2f", 0.2 * l)
            sb.append(";LAYER_CHANGE\n;Z:").append(z).append("\nG1 Z").append(z).append(" F600\n")
            for (r in 0 until rings) {
                val rad = 10.0 + r * 0.45
                sb.append("G1 X").append(String.format(Locale.US, "%.3f", 150 + rad)).append(" Y150 F18000\n;TYPE:")
                    .append(if (r == 0) "Outer wall" else "Sparse infill").append('\n')
                for (k in 1..360) {
                    val a = 2 * Math.PI * k / 360
                    sb.append("G1 X").append(String.format(Locale.US, "%.3f", 150 + rad * Math.cos(a)))
                        .append(" Y").append(String.format(Locale.US, "%.3f", 150 + rad * Math.sin(a))).append(" E0.01 F12000\n")
                }
            }
        }
        return sb.toString().toByteArray()
    }

    @Test
    fun gcodeBeyondMemoryBudgetIsMergedNotRejected() {
        val b = gcode(layers = 40, rings = 30)
        val exact = GcodeTimeline.parse(b.inputStream(), b.size.toLong(), budget = 10_000_000)
        val budget = 50_000
        val merged = GcodeTimeline.parse(b.inputStream(), b.size.toLong(), budget = budget)

        assertEquals(0f, exact.mergeTolerance)
        assertEquals(exact.moveCount.toLong(), exact.sourceMoves)
        assertTrue("toleransi ${merged.mergeTolerance}", merged.mergeTolerance > 0f && merged.mergeTolerance <= 0.5f)
        assertTrue("${merged.moveCount} gerakan", merged.moveCount <= budget)
        assertEquals(exact.sourceMoves, merged.sourceMoves)
        assertEquals(exact.extrusionMoves, merged.extrusionMoves)

        // Layer, tinggi, dan posisi file awal tiap layer tetap sama (dipakai untuk mengikuti printer).
        assertEquals(exact.layerCount, merged.layerCount)
        assertArrayEquals(exact.layerZ, merged.layerZ, 0f)
        for (l in 0 until exact.layerCount) {
            assertEquals(exact.offset(exact.layerStart(l)), merged.offset(merged.layerStart(l)))
        }
        for (i in 1 until merged.moveCount) {
            assertTrue(merged.offset(i) >= merged.offset(i - 1))
            assertTrue(merged.startTime(i) >= merged.startTime(i - 1))
        }
        // Posisi printer di tengah file jatuh ke gerakan gabungan yang memuat baris itu.
        val mid = exact.offset(exact.moveCount / 2).toLong()
        val m = merged.moveAtOffset(mid)
        assertTrue(merged.offset(m) <= mid && (m + 1 >= merged.moveCount || merged.offset(m + 1) > mid))

        // Waktu & kotak model hampir sama dengan pembacaan penuh.
        assertTrue("durasi ${merged.duration} vs ${exact.duration}", abs(merged.duration - exact.duration) / exact.duration < 0.15)
        val eb = exact.objectBounds; val mb = merged.objectBounds
        for (k in eb.indices) assertTrue("kotak $k: ${mb[k]} vs ${eb[k]}", abs(mb[k] - eb[k]) <= merged.mergeTolerance + 1e-3f)

        // Tampilan live dibangun dari gerakan gabungan.
        assertEquals(merged.moveCount * 2, Geometry.live(merged).vertexCount)
    }
}
