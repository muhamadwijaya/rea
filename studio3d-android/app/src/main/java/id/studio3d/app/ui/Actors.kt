package id.studio3d.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Platform
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val MOST = 12

/** Karakter unggahan yang ikut bermain di video selain pemandunya; [p] null berlaku untuk semua channel. */
@Composable
fun Actors(app: StudioApp, state: AppState, p: Platform?) {
    val key = p?.name.orEmpty(); val mine = state.casts[key].orEmpty()
    Body("Mereka memegang benda, mengoper, memanggul, berkejaran, berkelahi, dan menari sesuai naskah. Sutradara yang mengatur siapa tampil di adegan mana.")
    for (f in mine) Row(verticalAlignment = Alignment.CenterVertically) {
        val fig = state.figures[f]
        Column(Modifier.weight(1f)) { Text(fig?.persona?.name?.ifEmpty { null } ?: fig?.title?.substringBeforeLast('.')?.ifEmpty { null } ?: "Karakter", style = MaterialTheme.typography.titleMedium); Note(if (fig?.limbs.isNullOrEmpty()) "Bergerak sebagai satu badan" else "Sendinya bekerja") }
        TextButton({ app.core.send("uncast", args("platform" to p, "file" to f)) }) { Text("Hapus") }
    }
    if (mine.size < MOST) ModelPicker(app, "pemandu", "pemain-$key", "", null, "cast", args("platform" to p), false, p?.accent ?: 0x5B6CFF) { s -> guides(s, p) }
    else Note("Sudah $MOST karakter. Hapus salah satu untuk menambah yang lain.")
}

@Composable
fun Crowd(now: Int, change: (Int) -> Unit) {
    Text(if (now == 0) "Tanpa robot bawaan" else "$now robot bawaan ikut meramaikan", style = MaterialTheme.typography.titleMedium)
    Slider(now.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..MOST.toFloat(), steps = MOST - 1)
    Note("Paling banyak $MOST karakter di satu adegan, ditambah pemandunya. Makin ramai makin lama rendernya; paling banyak 6 karakter unggahan dimuat di satu video, sisanya diwakili robot.")
}

/** Ikon channel di pojok kanan atas video. */
@Composable
fun Badge(app: StudioApp, ch: Channel, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val scope = rememberCoroutineScope(); var message by remember(ch.platform) { mutableStateOf<String?>(null) }
    val file = ch.logo.ifEmpty { ch.avatar }
    val picture by produceState<ImageBitmap?>(null, file) { value = if (file.isEmpty()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file)?.asImageBitmap() }.getOrNull() } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            message = try {
                val to = withContext(Dispatchers.IO) {
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, size) }
                    check(size.outWidth > 0) { "Berkas ini bukan gambar" }
                    val small = BitmapFactory.Options().apply { inSampleSize = (minOf(size.outWidth, size.outHeight) / 512).coerceAtLeast(1) }
                    val b = checkNotNull(app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, small) }) { "Gambar tidak bisa dibuka" }
                    File(app.filesDir, "logo").apply { mkdirs() }.resolve("${ch.platform.name}-${System.currentTimeMillis()}.png").apply { outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
                }
                app.core.call("logo", args("platform" to ch.platform, "file" to to.path)); null
            } catch (x: CancellationException) { throw x } catch (x: Exception) { x.message }
        }
    }
    Toggle("Tampilkan logo", "Ikon kecil dari awal sampai akhir video", ch.settings.logo) { v -> edit { it.copy(logo = v) } }
    if (ch.settings.logo) Toggle("Logo berpindah tempat", "Di video pendek logonya pindah tiap beberapa detik, supaya sulit dipotong atau ditutup pembajak", ch.settings.logoRoams) { v -> edit { it.copy(logoRoams = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        picture?.let { Image(it, "Logo channel", Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop) }
        OutlinedButton({ pick.launch(arrayOf("image/*")) }) { Text(if (ch.logo.isEmpty()) "Pilih gambar sendiri" else "Ganti gambar") }
        if (ch.logo.isNotEmpty()) TextButton({ app.core.send("logo", args("platform" to ch.platform, "file" to "")) }) { Text("Pakai foto akun") }
    }
    Note(message ?: if (ch.logo.isNotEmpty()) "Memakai gambar pilihanmu." else if (ch.avatar.isNotEmpty()) "Memakai foto profil akun ini." else "Foto profil akun diambil otomatis setelah akunnya terhubung.")
}
