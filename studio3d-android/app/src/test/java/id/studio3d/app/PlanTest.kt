package id.studio3d.app

import id.studio3d.app.ui.Spot
import id.studio3d.app.ui.arrange
import id.studio3d.app.ui.move
import id.studio3d.app.ui.rows
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanTest {
    private val home = listOf("a" to 0, "b" to 0, "c" to 0, "d" to 1, "e" to 1)
    private fun keys(s: List<Spot>, tab: Int) = s.filter { it.tab == tab }.map { it.key }

    @Test fun `kartu baru masuk sesudah tetangga bawaannya`() {
        assertEquals(listOf("a", "b", "c"), keys(arrange(emptyList(), home, 2), 0))
        val saved = listOf(Spot("c", 0), Spot("a", 0), Spot("d", 0))
        val all = arrange(saved, home, 2)
        assertEquals(listOf("c", "a", "b", "d"), keys(all, 0)); assertEquals(listOf("e"), keys(all, 1))
    }
    @Test fun `simpanan yang janggal dirapikan`() {
        val all = arrange(listOf(Spot("a", 9, tall = 5000), Spot("a", 0), Spot("hilang", -3, tall = -1)), home, 2)
        assertEquals(1, all.count { it.key == "a" }); assertEquals(1, all.first { it.key == "a" }.tab); assertEquals(1000, all.first { it.key == "a" }.tall)
        assertEquals(Spot("hilang", 0), all.first { it.key == "hilang" }); assertEquals(6, all.size)
    }
    @Test fun `pindah di jendela sama dan ke jendela lain`() {
        val s = arrange(emptyList(), home, 2)
        assertEquals(listOf("b", "a", "c"), keys(move(s, "a", 0, 1), 0)); assertEquals(listOf("c", "a", "b"), keys(move(s, "c", 0, 0), 0))
        assertEquals(listOf("b", "c", "a"), keys(move(s, "a", 0, 99), 0)); assertEquals(listOf("a", "b", "c"), keys(move(s, "a", 0, -1), 0))
        val t = move(s, "a", 1, 1); assertEquals(listOf("d", "a", "e"), keys(t, 1)); assertEquals(listOf("b", "c"), keys(t, 0))
        // Urutannya dihitung menurut yang tampak, yang disembunyikan tidak ikut.
        assertEquals(listOf("a", "c", "b"), keys(move(s.map { if (it.key == "a") it.copy(off = true) else it }, "b", 0, 1), 0))
    }
    @Test fun `setengah lebar berpasangan`() {
        fun h(k: String, half: Boolean = true) = Spot(k, 0, half)
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("d"), listOf("e", "f")), rows(listOf(h("a"), h("b"), h("c"), h("d", false), h("e"), h("f"))).map { r -> r.map { it.key } })
    }
}
