package com.filatune.k2.backend.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.IOException

/** Foto pilihan pengguna (galeri/kamera) disimpan kecil: foto printer dan foto profil akun. */
object PhotoImport {
    /**
     * Membaca gambar [uri], memutarnya sesuai EXIF, memperkecil sisi terpanjangnya ke [maxPx], lalu menyimpan JPEG
     * ke [dest]. File ditulis lewat salinan sementara: [dest] lama tetap utuh bila gagal. Memblokir (panggil di IO).
     */
    fun saveScaled(resolver: ContentResolver, uri: Uri, maxPx: Int, dest: File) {
        // Mode inJustDecodeBounds selalu mengembalikan null (hanya ukuran yang diisi), jadi yang diperiksa adalah stream-nya.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (resolver.openInputStream(uri) ?: throw IOException("Foto tidak bisa dibuka")).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Bukan file gambar")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IOException("Foto tidak bisa dibaca")
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val scale = minOf(1f, maxPx.toFloat() / maxOf(decoded.width, decoded.height))
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        val bmp = if (scale < 1f || rotation != 0f) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true) else decoded
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, ".${dest.name}.part")
        try {
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!tmp.renameTo(dest)) throw IOException("Foto tidak bisa disimpan")
        } finally {
            tmp.delete()
            if (bmp !== decoded) bmp.recycle()
            decoded.recycle()
        }
    }
}
