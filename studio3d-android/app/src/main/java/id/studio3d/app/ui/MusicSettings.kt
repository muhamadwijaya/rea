package id.studio3d.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.MusicMood
import id.studio3d.app.core.MusicWay
import id.studio3d.app.core.Song
import id.studio3d.app.core.Songs
import id.studio3d.app.core.Tune
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

private const val MONTH = 30 * DateUtils.DAY_IN_MILLIS

/** Musik dan bunyi satu jenis video. [film]: garapan film panjang, yang suasananya ditentukan per bab. */
@Composable
fun MusicSettings(app: StudioApp, tune: Tune, film: Boolean, known: Songs? = null, set: ((Tune) -> Tune) -> Unit) {
    val scope = rememberCoroutineScope(); val listener = remember { Listener() }; DisposableEffect(Unit) { onDispose { listener.stop() } }
    var list by remember { mutableStateOf(known ?: Songs()) }; var busy by remember { mutableStateOf(false) }; var status by remember { mutableStateOf<String?>(null) }; var playing by remember { mutableStateOf<String?>(null) }; var work by remember { mutableStateOf<Job?>(null) }
    suspend fun load(fresh: Boolean) {
        busy = true; val before = list.at
        try { list = AppJson.decodeFromJsonElement(app.core.call("songs", args("fresh" to fresh))); if (fresh) status = if (list.at == before) "Sumber musiknya belum terjangkau. Daftar yang tersimpan tetap bisa dipakai." else "Daftar musik sudah yang terbaru." }
        catch (e: CancellationException) { throw e } catch (e: Exception) { status = e.message } finally { busy = false }
    }
    LaunchedEffect(Unit) { if (known == null) load(false) }
    /** Mengetuk yang sedang diputar menghentikannya. */
    fun hear(name: String, title: String, mood: MusicMood) {
        listener.stop(); work?.cancel(); status = null; if (playing == name) { playing = null; return }; playing = name
        work = scope.launch {
            try { status = "Menyiapkan $name"; val file = app.core.call("tryMusic", args("title" to title, "mood" to mood, "film" to film)).jsonPrimitive.content; listener.play(file) { playing = null; status = null }; status = "Memutar $name" }
            catch (e: CancellationException) { throw e } catch (e: Exception) { playing = null; status = e.message }
        }
    }
    Choices(MusicWay.entries, tune.way, { it.label }) { w -> set { it.copy(way = w) } }
    Body(when (tune.way) {
        MusicWay.OTOMATIS -> if (film) "Tiap bab mendapat lagu yang cocok dengan suasananya, lalu naik turun mengikuti ceritanya." else "Tiap video mendapat lagu yang cocok dengan isinya, dan tidak diulang selama masih ada yang lain."
        MusicWay.PILIHAN -> if (tune.picked.isEmpty()) "Centang lagu yang kamu suka. Selama belum ada yang dicentang, lagunya dipilih otomatis." else "${tune.picked.size} lagu dipakai bergantian."
        MusicWay.PONSEL -> "Musiknya dibuat ponsel sendiri, tanpa internet dan tanpa perlu menyebut pembuat lagu."
        MusicWay.TANPA -> "Hanya narasi dan bunyi."
    })
    if (tune.way == MusicWay.PILIHAN) SongPicker(list, tune.picked, playing, { s -> hear(s.title, s.title, s.moods.firstOrNull() ?: MusicMood.SANTAI) }) { next -> set { it.copy(picked = next) } }
    else if (tune.way != MusicWay.TANPA) {
        Note("Dengar contoh tiap suasana, lengkap dengan bunyinya:")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (m in MusicMood.entries) { val name = "suasana ${m.label.lowercase()}"; FilterChip(playing == name, { hear(name, "", m) }, { Text(m.label) }) } }
    }
    status?.let { Note(it) }
    if (tune.way != MusicWay.TANPA) { Body("Keras musik ${tune.loud}%"); Slider(tune.loud.toFloat(), { v -> set { it.copy(loud = (v / 10).roundToInt().coerceIn(2, 20) * 10) } }, valueRange = 20f..200f, steps = 17) }
    Toggle("Bunyi gerakan dan kejadian", if (film) "Slide, hujan, pintu, langkah kaki, dentuman, dan kejutan berbunyi tepat saat terlihat atau diceritakan" else "Perpindahan slide, benda yang bergerak, dan kejadian di naskah ikut berbunyi", tune.effects) { v -> set { it.copy(effects = v) } }
    if (tune.way == MusicWay.OTOMATIS || tune.way == MusicWay.PILIHAN) {
        TextButton({ scope.launch { load(true) } }, enabled = !busy) { Text(if (busy) "Memeriksa..." else "Cek musik baru") }
        Note((if (list.all.isEmpty()) "" else "${list.all.size} lagu, diperiksa ulang tiap hari. ") + "Lagu karya Kevin MacLeod dari incompetech.com, gratis dan boleh untuk video berpenghasilan (CC BY 4.0). Syaratnya nama pembuatnya disebut, dan aplikasi menulisnya sendiri di keterangan video. Jangan dihapus.")
    }
}

/** Daftar lagu dengan penyaring suasana dan pencarian, bergulir di dalam bingkainya sendiri. */
@Composable
private fun SongPicker(list: Songs, picked: List<String>, playing: String?, hear: (Song) -> Unit, change: (List<String>) -> Unit) {
    var mood by remember { mutableStateOf<MusicMood?>(null) }; var kind by remember { mutableStateOf("") }; var find by remember { mutableStateOf("") }
    val fresh = remember(list) { val from = System.currentTimeMillis() - MONTH; list.all.filter { it.seen > from }.map { it.title }.toSet() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (k in listOf("", "Dipilih") + (if (fresh.isEmpty()) emptyList() else listOf("Baru"))) FilterChip(mood == null && kind == k, { mood = null; kind = k }, { Text(k.ifEmpty { "Semua lagu" }) })
        for (m in MusicMood.entries) FilterChip(mood == m, { mood = m }, { Text(m.label) })
    }
    Field("Cari judul lagu", "") { find = it.trim() }
    val now = mood; val shown = remember(list, now, kind, find, if (kind == "Dipilih") picked else null) {
        list.all.filter { s -> (find.isEmpty() || s.title.contains(find, true)) && if (now != null) now in s.moods else when (kind) { "Dipilih" -> s.title in picked; "Baru" -> s.title in fresh; else -> true } }
    }
    if (shown.isEmpty()) Note(if (list.all.isEmpty()) "Daftar lagunya belum terunduh." else "Tidak ada lagu yang cocok.")
    val at = key(now, kind, find) { rememberLazyListState() }
    if (shown.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().height(320.dp), at) {
        items(shown, key = { it.title }) { s ->
            val on = s.title in picked
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).toggleable(on, role = Role.Checkbox) { change(if (on) picked - s.title else picked + s.title) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null, Modifier.height(48.dp))
                    Column(Modifier.weight(1f)) { Text((if (s.title in fresh) "Baru: " else "") + s.title, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis); Note("${s.seconds / 60}:${"%02d".format(s.seconds % 60)}" + s.moods.take(3).joinToString("") { ", ${it.label.lowercase()}" }) }
                }
                TextButton({ hear(s) }) { Text(if (playing == s.title) "Berhenti" else "Putar") }
            }
        }
    }
}
