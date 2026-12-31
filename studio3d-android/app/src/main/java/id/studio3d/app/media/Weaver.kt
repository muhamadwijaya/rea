package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.FaceDetector
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

@Serializable class Shots(val uri: String, val at: List<Double>, val width: Int, val faces: Boolean, val dir: String)
/** [files] dan [face] seurut detik yang diminta; kosong bila gambarnya tidak terbaca. [face]: titik tengah wajah terbesar, 0..1. */
@Serializable class Shown(val seconds: Double, val files: List<String>, val face: List<List<Float>>)
/** Satu potongan: adegan film mulai [from], atau halaman komik [image]; keduanya selama [ms] milidetik. */
@Serializable class Piece(val from: Long = 0, val ms: Long, val grey: Boolean = false, val image: String? = null)
@Serializable class Note(val text: String, val start: Float, val end: Float)
@Serializable class Weave(val uri: String, val items: List<Piece>, val texts: List<Note>, val sound: String, val width: Int, val height: Int, val bitrate: Int, val logo: String? = null, val out: String,
    /** Warna gaya pilihan pemilik untuk kotak teksnya. */ val paper: Int = 0xFFFFFF, val ink: Int = 0x111114, val accent: Int = 0x111114)
@Serializable class Join(val parts: List<String>, val out: String, val width: Int, val height: Int, val bitrate: Int)

/** Merangkai adegan asli sebuah film mengikuti narasi, dan menyatukan bab-bab video panjang. */
@OptIn(UnstableApi::class)
class Weaver(private val context: Context) {
    fun frames(s: Shots, stopped: () -> Boolean): Shown {
        val film = MediaMetadataRetriever()
        try {
            film.setDataSource(context, Uri.parse(s.uri))
            val long = film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            if (s.at.isNotEmpty()) File(s.dir).mkdirs()
            val all = s.at.mapIndexed { i, t ->
                if (stopped()) throw IOException("Pembacaan film dihentikan")
                // Untuk dilihat AI cukup gambar kunci terdekat, yang jauh lebih cepat; untuk panel komik gambarnya harus tepat.
                val shot = runCatching { still(film, (t * 1e6).toLong(), if (s.faces) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC, s.width) }.getOrNull() ?: return@mapIndexed "" to emptyList<Float>()
                val file = File(s.dir, "bingkai-$i.jpg"); file.outputStream().use { shot.compress(Bitmap.CompressFormat.JPEG, if (s.faces) 92 else 70, it) }
                (file.path to if (s.faces) face(shot) else emptyList()).also { shot.recycle() }
            }
            return Shown(long / 1000.0, all.map { it.first }, all.map { it.second })
        } catch (e: IllegalArgumentException) { throw IOException("Berkas filmnya tidak bisa dibuka. Pilih lagi dari ponsel", e) }
        catch (e: SecurityException) { throw IOException("Izin membaca filmnya sudah hilang. Pilih lagi dari ponsel", e) }
        finally { runCatching { film.release() } }
    }

    private fun still(film: MediaMetadataRetriever, us: Long, how: Int, width: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 27) return film.getScaledFrameAtTime(us, how, width, width)
        val whole = film.getFrameAtTime(us, how) ?: return null
        return Bitmap.createScaledBitmap(whole, width, (width.toLong() * whole.height / whole.width).toInt().coerceAtLeast(1), true)
    }

    private fun face(b: Bitmap): List<Float> {
        // Pendeteksi bawaan Android hanya menerima lebar genap dan warna 565.
        val plain = Bitmap.createBitmap(b.width and 1.inv(), b.height, Bitmap.Config.RGB_565); Canvas(plain).drawBitmap(b, 0f, 0f, null)
        val found = arrayOfNulls<FaceDetector.Face>(4); val n = runCatching { FaceDetector(plain.width, plain.height, 4).findFaces(plain, found) }.getOrDefault(0)
        val best = found.take(n).filterNotNull().maxByOrNull { it.eyesDistance() } ?: return emptyList<Float>().also { plain.recycle() }
        val at = android.graphics.PointF(); best.getMidPoint(at)
        return listOf(at.x / plain.width, at.y / plain.height).also { plain.recycle() }
    }

    fun weave(w: Weave, stopped: () -> Boolean) {
        val fit = Presentation.createForWidthAndHeight(w.width, w.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        val items = w.items.filter { it.ms > 0 }.map { p ->
            if (p.image != null) EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(File(p.image))).setImageDurationMs(p.ms).build()).setFrameRate(30).setEffects(Effects(emptyList(), listOf(fit))).build()
            else EditedMediaItem.Builder(MediaItem.Builder().setUri(w.uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(p.from).setEndPositionMs(p.from + p.ms).build()).build())
                .setRemoveAudio(true).setEffects(Effects(emptyList(), if (p.grey) listOf(RgbFilter.createGrayscaleFilter(), fit) else listOf(fit))).build()
        }
        val sound = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(w.sound)))).build()
        val all = Composition.Builder(EditedMediaItemSequence.Builder(items).build(), EditedMediaItemSequence.Builder(sound).build())
            .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(MangaNotes(w))))))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
        export(context, all, File(w.out), w.bitrate, stopped)
    }

    /** Teks kecil bergaya manga di kiri tengah: huruf tebal di kotak bergaris tinta. */
    private class MangaNotes(private val w: Weave) : BitmapOverlay() {
        private val base = Overlay(w.width, w.height, Color.WHITE, logo = w.logo).apply { draw(emptyList(), 0f, "") }.bitmap
        private var at = -2
        private var shown: Bitmap = base.copy(Bitmap.Config.ARGB_8888, false)
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = presentationTimeUs / 1e6f; val now = w.texts.indexOfLast { it.start <= t }.takeIf { it >= 0 && t < w.texts[it].end + 0.25f } ?: -1
            if (now != at) { at = now; shown = base.copy(Bitmap.Config.ARGB_8888, true).also { if (now >= 0) mangaNote(Canvas(it), w.width, w.height, w.texts[now].text, w.paper, w.ink, w.accent) } }
            return shown
        }
    }

    /** Bab dari mesin yang sama disambung tanpa dirender ulang. Bila ukurannya atau encodernya ternyata berbeda, barulah dirender lagi. */
    fun join(j: Join, stopped: () -> Boolean) {
        val out = File(j.out); val part = File(out.path + ".part"); part.delete()
        try {
            if (!splice(j.parts, part, stopped)) {
                part.delete()
                export(context, Composition.Builder(EditedMediaItemSequence.Builder(j.parts.map { EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(it)))).setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(j.width, j.height, Presentation.LAYOUT_SCALE_TO_FIT)))).build() }).build()).build(), out, j.bitrate, stopped)
                return
            }
            out.delete(); if (!part.renameTo(out)) throw IOException("Video panjang tidak bisa disimpan")
        } finally { part.delete() }
    }

    private fun splice(parts: List<String>, out: File, stopped: () -> Boolean): Boolean {
        fun open(f: String) = MediaExtractor().apply { setDataSource(f) }
        fun tracks(x: MediaExtractor) = (0 until x.trackCount).associate { i -> val f = x.getTrackFormat(i); f.getString(MediaFormat.KEY_MIME).orEmpty().substringBefore('/') to (i to f) }.filterKeys { it == "video" || it == "audio" }
        fun ByteBuffer?.bytes() = this?.duplicate()?.let { b -> b.rewind(); ByteArray(b.remaining()).also(b::get) } ?: ByteArray(0)
        fun same(a: MediaFormat, b: MediaFormat) = a.getString(MediaFormat.KEY_MIME) == b.getString(MediaFormat.KEY_MIME) && listOf("csd-0", "csd-1").all { a.getByteBuffer(it).bytes().contentEquals(b.getByteBuffer(it).bytes()) }
        val heads = parts.map { f -> open(f).let { x -> tracks(x).mapValues { it.value.second }.also { _ -> x.release() } } }
        if (heads.any { it.keys != setOf("video", "audio") } || heads.any { h -> h.any { (k, f) -> !same(f, heads[0].getValue(k)) } }) return false
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val to = heads[0].mapValues { muxer.addTrack(it.value) }; muxer.start()
            val buffer = ByteBuffer.allocateDirect(4 shl 20); val info = MediaCodec.BufferInfo(); var base = 0L; val last = HashMap<String, Long>()
            for (f in parts) {
                val x = open(f)
                try {
                    val names = tracks(x).map { (k, v) -> x.selectTrack(v.first); v.first to k }.toMap(); var end = 0L; var before = 0L
                    while (true) {
                        val n = x.readSampleData(buffer, 0); if (n < 0) break
                        if (stopped()) throw IOException("Penyatuan bab dihentikan")
                        val k = names.getValue(x.sampleTrackIndex); val at = maxOf(base + x.sampleTime.coerceAtLeast(0), if (k == "audio") (last[k] ?: -1) + 1 else 0)
                        info.set(0, n, at, if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(to.getValue(k), buffer, info); last[k] = at
                        if (x.sampleTime > before) before = x.sampleTime
                        end = maxOf(end, before + 33_334); x.advance()
                    }
                    base += end
                } finally { x.release() }
            }
            muxer.stop()
        } finally { runCatching { muxer.release() } }
        return true
    }
}

/** Kotak teks manga; lebarnya paling banyak seperempat layar, tingginya mengikuti isinya. */
internal fun mangaNote(c: Canvas, width: Int, height: Int, text: String, paper: Int = 0xFFFFFF, ink: Int = 0x111114, accent: Int = ink) {
    val black = ink or 0xFF000000.toInt()
    val size = minOf(width * 0.75f, height.toFloat()) * 0.036f; val pen = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC); textSize = size; color = black }
    val said = text.uppercase(); val most = width * 0.23f; val wide = said.split(' ').maxOf { pen.measureText(it) }.coerceAtLeast(minOf(most, pen.measureText(said))).coerceAtMost(width * 0.4f)
    val rows = StaticLayout.Builder.obtain(said, 0, said.length, pen, kotlin.math.ceil(wide).toInt() + 1).setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.05f).setIncludePad(false).build()
    val pad = size * 0.6f; val left = width * 0.035f; val top = (height - rows.height) / 2f - pad; val right = left + rows.width + pad * 2; val bottom = top + rows.height + pad * 2
    val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = accent or 0xFF000000.toInt(); val line = size * 0.14f
    c.drawRect(left + line * 2, top + line * 2, right + line * 2, bottom + line * 2, p)
    p.color = paper or 0xFF000000.toInt(); c.drawRect(left, top, right, bottom, p); p.style = Paint.Style.STROKE; p.strokeWidth = line; p.color = black; c.drawRect(left, top, right, bottom, p)
    c.save(); c.translate(left + pad, top + pad); rows.draw(c); c.restore()
}
