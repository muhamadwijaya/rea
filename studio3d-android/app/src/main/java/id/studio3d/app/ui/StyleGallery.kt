package id.studio3d.app.ui

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Frame
import id.studio3d.app.core.Look
import id.studio3d.app.core.Looks
import id.studio3d.app.core.Media
import id.studio3d.app.core.Style
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

private const val FORTNIGHT = 14 * DateUtils.DAY_IN_MILLIS

/** Galeri gaya gambar film Claude. Daftarnya dibaca ulang dari GitHub sekali sehari, jadi gaya baru muncul sendiri. */
@Composable
fun StyleGallery(app: StudioApp, ch: Channel, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val scope = rememberCoroutineScope(); var list by remember { mutableStateOf(Looks()) }; var busy by remember { mutableStateOf(false) }; var trouble by remember { mutableStateOf<String?>(null) }
    suspend fun load(fresh: Boolean) {
        busy = true
        try { val before = list.at; list = AppJson.decodeFromJsonElement(app.core.call("styles", args("fresh" to fresh))); trouble = if (fresh && list.at == before) "GitHub belum terjangkau. Daftar yang tersimpan tetap bisa dipakai." else null }
        catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.message } finally { busy = false }
    }
    LaunchedEffect(Unit) { load(false) }
    val picked = ch.settings.looks; val drawn = ch.settings.style == Style.OTOMATIS || ch.settings.style == Style.CLAUDE
    Section("Gaya gambar video", action = { TextButton({ scope.launch { load(true) } }, enabled = !busy) { Text(if (busy) "Memeriksa..." else "Cek gaya baru") } }) {
        Panel {
            if (!drawn) { Note("Channel ini memakai gaya video lain. Memilih salah satu gaya di sini memindahkannya ke Digambar AI.") }
            val names = list.all.filter { it.slug in picked }.joinToString { it.name }
            if (picked.isNotEmpty() && drawn) Note("Gaya ini tidak pernah diganti gaya lain. Bila Claude dan ChatGPT belum masuk atau jatahnya habis, videonya menunggu.")
            Body(when { names.isEmpty() -> "Otomatis: tim memilih gaya yang cocok dengan isi tiap video, bergantian."; picked.size == 1 -> "Semua video memakai $names."; else -> "Dipakai bergantian: $names." })
            Depth(ch.settings.solid) { v -> edit { it.copy(solid = v) } }
            StylePicker(list, picked, { slug -> app.core.call("stylePicture", args("slug" to slug)).let { (it as JsonPrimitive).content } }) { next ->
                edit { it.copy(looks = next, style = if (next.isNotEmpty() && it.style != Style.OTOMATIS) Style.CLAUDE else it.style) }
            }
            trouble?.let { Note(it) }
            val age = if (list.at == 0L) "Daftar bawaan aplikasi" else "Diperbarui ${DateUtils.getRelativeTimeSpanString(list.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}"
            Note("${list.all.size} gaya. $age. Ketuk beberapa gaya supaya bergantian. Memakai jatah langganan Claude atau ChatGPT di Bengkel, paling banyak sekitar 60 ribu token per video. Lebih hemat bila kunci Google AI Studio terisi, karena gambarnya diperiksa Gemini gratis lebih dulu. Contoh gambar dan panduan gaya: Lemo-Opuscar oleh Lemomo (CC BY 4.0 dan CC BY-NC 4.0).")
        }
    }
}

/** Pilihan 2D atau 3D untuk film gambar AI. */
@Composable
internal fun Depth(solid: Boolean, change: (Boolean) -> Unit) {
    Body("Animasi"); Choices(listOf(false, true), solid, { if (it) "3D" else "2D" }, change)
    Note(if (solid) "Dibuat dengan Three.js dan dirender WebGL di ponsel. Tokoh, tempat, cahaya, dan puluhan efek seperti hujan, api, asap, dan ledakan sudah tersedia. Gaya yang aslinya gambar diterjemahkan ke bahan dan warna 3D." else "Gambar bergerak seperti biasa. Gaya yang aslinya 3D digambar versi 2D-nya.")
}

/** [picture] mengunduh gambar contohnya dan mengembalikan berkasnya. [change] menerima daftar pilihan yang baru; kosong berarti otomatis. */
@Composable
fun StylePicker(list: Looks, picked: List<String>, picture: suspend (String) -> String, change: (List<String>) -> Unit) {
    var group by remember { mutableStateOf("") }; val now = System.currentTimeMillis(); val fresh = list.all.filter { it.seen > now - FORTNIGHT }
    val groups = remember(list) { listOf("") + (if (fresh.isEmpty()) emptyList() else listOf("Baru")) + list.all.map { it.group }.distinct() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (g in groups) FilterChip(g == group, { group = g }, { Text(g.ifEmpty { "Semua" }) }) }
    val shown = when (group) { "" -> list.all; "Baru" -> fresh; else -> list.all.filter { it.group == group } }
    // Kelompok baru dibaca dari awal, tidak dari tempat gulir kelompok sebelumnya.
    val at = key(group) { rememberLazyGridState() }
    LazyHorizontalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().height(292.dp), at, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (group.isEmpty()) item(key = "") { StyleCard("Otomatis", "Dipilih tim", picked.isEmpty(), false, null) { change(emptyList()) } }
        items(shown, key = { it.slug }) { x -> StyleCard(x.name, x.group, x.slug in picked, x in fresh, { picture(x.slug) }) { change(if (x.slug in picked) picked - x.slug else picked + x.slug) } }
    }
}

@Composable
private fun StyleCard(name: String, about: String, on: Boolean, fresh: Boolean, picture: (suspend () -> String)?, tap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp); val accent = MaterialTheme.colorScheme.primary
    val image by produceState<ImageBitmap?>(null, name) { value = if (picture == null) null else try { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(picture())?.asImageBitmap() } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
    Column(Modifier.width(156.dp).clip(shape).border(if (on) 2.dp else 1.dp, if (on) accent else MaterialTheme.colorScheme.outlineVariant, shape).clickable(role = Role.Checkbox, onClick = tap).semantics { selected = on }) {
        Box(Modifier.fillMaxWidth().height(88.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (picture == null) Text("Berganti tiap video", Modifier.align(Alignment.Center), color = Muted, style = MaterialTheme.typography.labelMedium)
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (on) Tag("Dipakai", accent, Modifier.align(Alignment.TopEnd)) else if (fresh) Tag("Baru", Color(0xFFD6336C), Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge); Text(about, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Tag(text: String, color: Color, modifier: Modifier) = Text(text, modifier.padding(6.dp).background(color, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp), color = if (color == Color(0xFFD6336C)) Color.White else MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)

/** Bentuk dan ketajaman video channel ini. */
@Composable
fun VideoSize(ch: Channel, fullHd: Boolean, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val s = ch.settings; val tallOnly = ch.platform.media == Media.FACEBOOK; val frame = if (tallOnly) Frame.TEGAK else s.frame
    val side = if (s.pixels == 0) { if (fullHd) 1080 else 720 } else s.pixels
    val (w, h) = when (frame) { Frame.TEGAK -> side to side * 16 / 9; Frame.POTRET -> side to side * 5 / 4; Frame.KOTAK -> side to side; Frame.LEBAR -> side * 16 / 9 to side }
    Section("Ukuran video") {
        Panel {
            Body("Bentuk"); Choices(if (tallOnly) listOf(Frame.TEGAK) else Frame.entries, frame, { it.label }) { v -> edit { it.copy(frame = v) } }
            Body("Ketajaman"); Choices(listOf(0, 540, 720, 1080), s.pixels, { when (it) { 0 -> "Ikut Pengaturan"; 540 -> "540p, paling cepat"; 1080 -> "1080p, paling tajam"; else -> "${it}p" } }) { v -> edit { it.copy(pixels = v) } }
            Body("Video berikutnya ${w and 1.inv()} x ${h and 1.inv()} piksel.")
            Note(when {
                tallOnly -> "Facebook Reels memakai bentuk 9:16."
                frame == Frame.LEBAR && ch.platform.media == Media.YOUTUBE -> "Video lebar tampil sebagai video biasa di YouTube, bukan Shorts."
                frame != Frame.TEGAK -> "Shorts, TikTok, dan Reels dibuat untuk 9:16. Bentuk lain tampil dengan ruang kosong di layar penonton."
                else -> "Bentuk ini memenuhi layar di Shorts, TikTok, dan Reels."
            } + " Film AI yang belum dirender digambar ulang ke bentuk yang baru.")
        }
    }
}
