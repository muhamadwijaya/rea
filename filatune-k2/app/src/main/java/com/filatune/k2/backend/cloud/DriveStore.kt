package com.filatune.k2.backend.cloud

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject

/** File di folder data aplikasi Google Drive akun (tersembunyi dari pengguna, memakai kuota akunnya). */
data class DriveFile(val id: String, val name: String, val size: Long?)

class DriveException(message: String, val code: Int = 0, cause: Throwable? = null) : IOException(message, cause)

/** Penyimpanan file akun. Satu-satunya implementasi produksi: [DriveRest]; uji memakai versi di memori. */
interface DriveStore {
    /** Semua file di folder data aplikasi. */
    suspend fun list(): List<DriveFile>

    /** Unggah [file] sebagai [name]; mengembalikan id file. */
    suspend fun upload(name: String, file: File, progress: (Float) -> Unit = {}): String

    suspend fun download(id: String, out: File, progress: (Float) -> Unit = {})

    /** Hapus file; file yang sudah tidak ada dianggap berhasil. */
    suspend fun delete(id: String)
}

/**
 * Google Drive REST v3 di `appDataFolder` (scope `drive.appdata`): aplikasi hanya melihat file buatannya sendiri.
 * [token] memberi access token OAuth; `true` = token sebelumnya ditolak (401), minta yang baru.
 */
class DriveRest(
    private val client: OkHttpClient,
    private val token: suspend (refresh: Boolean) -> String,
    private val api: HttpUrl = "https://www.googleapis.com/drive/v3/".toHttpUrl(),
    private val upload: HttpUrl = "https://www.googleapis.com/upload/drive/v3/".toHttpUrl(),
) : DriveStore {

    override suspend fun list(): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        var page: String? = null
        do {
            val url = api.newBuilder().addPathSegment("files")
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("q", "trashed = false")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("fields", "nextPageToken,files(id,name,size)")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val j = JSONObject(call { Request.Builder().url(url).get() }.use { body(it) })
            val files = j.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                out += DriveFile(f.getString("id"), f.optString("name"), f.optString("size").toLongOrNull())
            }
            page = j.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        return out
    }

    override suspend fun upload(name: String, file: File, progress: (Float) -> Unit): String {
        val length = file.length()
        // Unggahan resumable: satu sesi, lalu isi file dikirim sekaligus (multipart dibatasi 5 MB).
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder"))
        val start = upload.newBuilder().addPathSegment("files")
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("fields", "id")
            .build()
        val session = call {
            Request.Builder().url(start)
                .header("X-Upload-Content-Type", ZIP.toString())
                .header("X-Upload-Content-Length", length.toString())
                .post(meta.toString().toRequestBody(JSON))
        }.use { r ->
            if (!r.isSuccessful) throw failure(r)
            r.header("Location") ?: throw DriveException("Google Drive tidak memberi alamat unggah")
        }
        val body = FileBody(file, ZIP, progress)
        val j = call { Request.Builder().url(session).put(body) }.use { JSONObject(body(it)) }
        return j.optString("id").ifBlank { throw DriveException("Google Drive tidak mengembalikan id file") }
    }

    override suspend fun download(id: String, out: File, progress: (Float) -> Unit) {
        val url = api.newBuilder().addPathSegment("files").addPathSegment(id).addQueryParameter("alt", "media").build()
        call { Request.Builder().url(url).get() }.use { r ->
            if (!r.isSuccessful) throw failure(r)
            val b = r.body ?: throw DriveException("Unduhan kosong")
            val total = b.contentLength()
            withContext(Dispatchers.IO) {
                val ctx = currentCoroutineContext()
                val tmp = File(out.path + ".part")
                try {
                    b.byteStream().use { input ->
                        tmp.outputStream().buffered(1 shl 16).use { o ->
                            val buf = ByteArray(1 shl 16)
                            var done = 0L
                            while (true) {
                                ctx.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                done += n
                                if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                            }
                        }
                    }
                    if (out.exists()) out.delete()
                    if (!tmp.renameTo(out)) throw DriveException("Unduhan tidak bisa disimpan")
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
        }
    }

    override suspend fun delete(id: String) {
        val url = api.newBuilder().addPathSegment("files").addPathSegment(id).build()
        call { Request.Builder().url(url).delete() }.use { r ->
            if (!r.isSuccessful && r.code != 404) throw failure(r)
        }
    }

    /** Kirim permintaan dengan token; sekali coba ulang dengan token baru bila ditolak (401). */
    private suspend fun call(build: () -> Request.Builder): Response = withContext(Dispatchers.IO) {
        val first = execute(build, refresh = false)
        if (first.code != 401) first else {
            first.close()
            execute(build, refresh = true)
        }
    }

    private suspend fun execute(build: () -> Request.Builder, refresh: Boolean): Response {
        val req = build().header("Authorization", "Bearer ${token(refresh)}").build()
        return try {
            client.newCall(req).execute()
        } catch (e: IOException) {
            throw DriveException("Google Drive tidak bisa dihubungi: ${e.message}", cause = e)
        }
    }

    private fun body(r: Response): String {
        if (!r.isSuccessful) throw failure(r)
        return r.body?.string().orEmpty()
    }

    private fun failure(r: Response): DriveException {
        val text = runCatching { r.body?.string() }.getOrNull().orEmpty()
        val reason = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrNull()
        val msg = when (r.code) {
            401, 403 -> "Akses Google Drive ditolak (${r.code}). Masuk ulang lalu izinkan akses Drive.${reason?.let { " $it" } ?: ""}"
            404 -> "File tidak ditemukan di Google Drive."
            507 -> "Penyimpanan Google Drive akun penuh."
            else -> "Google Drive menolak permintaan (${r.code})${reason?.let { ": $it" } ?: ""}"
        }
        return DriveException(msg, r.code)
    }

    private class FileBody(val file: File, val type: MediaType, val progress: (Float) -> Unit) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            val total = file.length().coerceAtLeast(1)
            var done = 0L
            file.source().use { src ->
                while (true) {
                    val n = src.read(sink.buffer, 1L shl 16)
                    if (n < 0) break
                    sink.emitCompleteSegments()
                    done += n
                    progress((done.toFloat() / total).coerceAtMost(1f))
                }
            }
        }
    }

    private companion object {
        val JSON = "application/json; charset=UTF-8".toMediaType()
        val ZIP = "application/zip".toMediaType()
    }
}
