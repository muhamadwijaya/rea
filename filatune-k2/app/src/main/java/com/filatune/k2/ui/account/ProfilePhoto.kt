package com.filatune.k2.ui.account

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.filatune.k2.backend.media.PhotoImport
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Foto profil akun yang sedang masuk: foto pilihan pengguna (disimpan di HP ini) bila ada, selain itu foto akun
 * Google (diunduh sekali, disegarkan harian). Tanpa keduanya [photo] null dan UI memakai huruf awal nama.
 */
class ProfilePhoto internal constructor(context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    /** [stamp] berubah setiap isi file berganti, agar gambar dimuat ulang walau jalurnya sama. */
    data class Photo(val file: File, val custom: Boolean, val stamp: Long)

    private val dir = File(context.applicationContext.filesDir, "account")
    private val resolver = context.applicationContext.contentResolver
    private val _photo = MutableStateFlow<Photo?>(null)
    val photo: StateFlow<Photo?> = _photo.asStateFlow()
    @Volatile private var user: CloudUser? = null
    private var fetch: Job? = null

    private fun custom(uid: String) = File(dir, "custom-${safe(uid)}.jpg")
    private fun google(uid: String) = File(dir, "google-${safe(uid)}.jpg")

    fun onUser(u: CloudUser?) {
        user = u
        fetch?.cancel()
        publish()
        if (u?.photoUrl != null) fetch = scope.launch(Dispatchers.IO) { fetchGoogle(u) }
    }

    /** Memakai foto dari galeri/kamera sebagai foto profil. Mengembalikan pesan gagal, atau null bila berhasil. */
    suspend fun setCustom(uri: Uri): String? {
        val u = user ?: return "Masuk dulu untuk memasang foto profil."
        return try {
            withContext(Dispatchers.IO) { PhotoImport.saveScaled(resolver, uri, CUSTOM_PX, custom(u.uid)) }
            publish()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Foto tidak bisa dipakai"
        }
    }

    /** Kembali ke foto akun Google. */
    fun clearCustom() {
        val u = user ?: return
        scope.launch(Dispatchers.IO) {
            custom(u.uid).delete()
            publish()
        }
    }

    private fun publish() {
        val u = user
        val f = u?.let { listOf(custom(it.uid) to true, google(it.uid) to false).firstOrNull { (f, _) -> f.isFile } }
        _photo.value = f?.let { (file, isCustom) -> Photo(file, isCustom, file.lastModified()) }
    }

    private fun fetchGoogle(u: CloudUser) {
        val url = u.photoUrl ?: return
        val dest = google(u.uid)
        if (dest.isFile && System.currentTimeMillis() - dest.lastModified() < REFRESH_MS) return
        try {
            http.newCall(Request.Builder().url(sizedGooglePhoto(url, GOOGLE_PX)).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val source = r.body?.source() ?: throw IOException("Isi kosong")
                // Foto profil hanya puluhan KB; batas ini menjaga memori bila server mengirim hal lain.
                if (source.request(MAX_BYTES + 1L)) throw IOException("Foto terlalu besar")
                val bytes = source.buffer.readByteArray()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Bukan gambar")
                dir.mkdirs()
                val tmp = File(dir, ".${dest.name}.part")
                try {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(dest)) throw IOException("Foto tidak bisa disimpan")
                } finally {
                    tmp.delete()
                }
            }
            if (user?.uid == u.uid) publish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FilaTuneCloud", "Foto akun Google tidak bisa diunduh: ${e.message}")
        }
    }

    companion object {
        private const val CUSTOM_PX = 512
        private const val GOOGLE_PX = 256
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val REFRESH_MS = 24 * 60 * 60_000L
        private val GOOGLE_SIZE = Regex("=s\\d+(-c)?$")

        /** Foto Google (lh3.googleusercontent.com/…=s96-c) diminta dalam ukuran [px]; URL lain dipakai apa adanya. */
        internal fun sizedGooglePhoto(url: String, px: Int): String =
            if (GOOGLE_SIZE.containsMatchIn(url)) url.replace(GOOGLE_SIZE, "=s$px-c") else url

        private fun safe(uid: String) = uid.replace(Regex("[^A-Za-z0-9_-]"), "_")
    }
}
