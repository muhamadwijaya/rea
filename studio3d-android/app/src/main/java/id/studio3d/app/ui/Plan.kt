package id.studio3d.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import id.studio3d.app.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Tempat satu kartu di halamannya: jendela (tab), setengah lebar, tinggi dalam dp (0 = mengikuti isi), dan disembunyikan. */
@Serializable data class Spot(val key: String, val tab: Int, val half: Boolean = false, val tall: Int = 0, val off: Boolean = false)

/** Satu bagian halaman yang bisa ditata pemilik. [here] salah selama tidak ada isinya. [base] diisi kartu yang mengatur tingginya sendiri. */
class Widget(val key: String, val title: String, val tab: Int, val here: Boolean, val base: Dp?, val content: @Composable () -> Unit)

/** Isi semua jendela satu halaman menurut susunan bawaannya. */
class Cards {
    val all = mutableListOf<Widget>(); private var tab = 0
    fun tab(at: Int, fill: Cards.() -> Unit) { tab = at; fill() }
    fun card(key: String, title: String, here: Boolean = true, base: Dp? = null, content: @Composable () -> Unit) { all += Widget(key, title, tab, here, base, content) }
}

const val LOWEST = 120
const val HIGHEST = 1000

/** Susunan pemilik dilengkapi kartu yang belum dikenalnya, misalnya dari versi baru: ditaruh di jendela asalnya, sesudah tetangga bawaannya. */
fun arrange(saved: List<Spot>, all: List<Pair<String, Int>>, tabs: Int): List<Spot> {
    val out = saved.distinctBy { it.key }.map { it.copy(tab = it.tab.coerceIn(0, maxOf(tabs - 1, 0)), tall = if (it.tall <= 0) 0 else it.tall.coerceIn(LOWEST, HIGHEST)) }.toMutableList()
    val known = out.map { it.key }.toMutableSet()
    for ((i, x) in all.withIndex()) {
        val (key, tab) = x; if (!known.add(key)) continue
        val before = all.take(i).filter { it.second == tab }.map { it.first }
        val after = out.indexOfLast { it.tab == tab && it.key in before }
        val first = out.indexOfFirst { it.tab == tab }
        out.add(if (after >= 0) after + 1 else if (first >= 0) first else out.size, Spot(key, tab))
    }
    return out
}

/** Memindahkan [key] ke urutan [index] di antara kartu yang tampak ([seen]) di jendela [tab]. */
fun move(spots: List<Spot>, key: String, tab: Int, index: Int, seen: (Spot) -> Boolean = { !it.off }): List<Spot> {
    val mine = spots.firstOrNull { it.key == key } ?: return spots
    val rest = spots.filter { it.key != key }.toMutableList()
    val there = rest.filter { it.tab == tab && seen(it) }
    val next = there.getOrNull(index.coerceAtLeast(0))
    rest.add(if (next != null) rest.indexOf(next) else rest.indexOfLast { it.tab == tab }.let { if (it >= 0) it + 1 else rest.size }, mine.copy(tab = tab))
    return rest
}

/** Kartu setengah lebar yang berurutan dipasangkan sebaris. */
fun rows(spots: List<Spot>): List<List<Spot>> = buildList {
    var i = 0
    while (i < spots.size) { val pair = spots[i].half && spots.getOrNull(i + 1)?.half == true; add(spots.subList(i, i + if (pair) 2 else 1)); i += if (pair) 2 else 1 }
}

/** Halaman yang sedang ditata pemilik; kosong bila tidak ada. */
object Tidy { var page by mutableStateOf<String?>(null) }

/** Susunan pribadi satu halaman, disimpan di ponsel ini. */
class Plan(private val kept: SharedPreferences, val page: String) {
    var spots by mutableStateOf(runCatching { AppJson.decodeFromString<List<Spot>>(kept.getString("tata-$page", null) ?: "[]") }.getOrDefault(emptyList())); private set
    private val past = mutableStateListOf<List<Spot>>()
    val undoable get() = past.isNotEmpty()
    val own get() = spots.isNotEmpty()

    private fun put(next: List<Spot>) { spots = next; write(page) }
    private fun write(to: String) = kept.edit().run { if (spots.isEmpty()) remove("tata-$to") else putString("tata-$to", AppJson.encodeToString(spots)); apply() }
    fun change(next: List<Spot>) { if (next == spots) return; past += spots; if (past.size > 50) past.removeAt(0); put(next) }
    fun undo() { if (past.isNotEmpty()) put(past.removeAt(past.lastIndex)) }
    fun reset() = change(emptyList())
    fun forget() = past.clear()
    fun share(pages: List<String>) = pages.forEach(::write)

    /** Jendela tempat kartu [key] sekarang; -1 bila disembunyikan. */
    fun tabOf(key: String, home: Int): Int = spots.firstOrNull { it.key == key }.let { if (it == null) home else if (it.off) -1 else it.tab }
}

@Composable
fun rememberPlan(page: String): Plan { val c = LocalContext.current; return remember(page) { Plan(c.getSharedPreferences("tampilan", Context.MODE_PRIVATE), page) } }
