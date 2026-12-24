package com.filatune.k2.backend.printer.camera

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * Pembaca stream `multipart/x-mixed-replace` (mjpg-streamer, ustreamer, crowsnest).
 * Tiap bagian memakai Content-Length bila ada; tanpa itu, data dibaca sampai penanda JPEG akhir (FFD9)
 * yang diikuti batas bagian berikutnya. Ukuran satu frame dibatasi [maxFrame] agar stream rusak tidak memakan memori.
 */
class MjpegReader(input: InputStream, contentType: String?, private val maxFrame: Int = 8 shl 20) {
    private val inp = if (input is BufferedInputStream) input else BufferedInputStream(input, 64 * 1024)
    private val boundary: ByteArray? = boundaryOf(contentType)?.let { ("--$it").toByteArray(Charsets.ISO_8859_1) }

    /** Frame JPEG berikutnya, atau null bila stream berakhir dengan rapi. */
    fun next(): ByteArray? {
        // Cari awal bagian: baris header (Content-Type/Length) atau langsung SOI JPEG.
        var length = -1
        while (true) {
            val line = readLine() ?: return null
            if (line.isEmpty()) {
                if (length >= 0 || sawHeader) break
                continue
            }
            if (line.startsWith("--")) { sawHeader = true; length = -1; continue }
            val colon = line.indexOf(':')
            if (colon > 0) {
                sawHeader = true
                if (line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                    length = line.substring(colon + 1).trim().toIntOrNull() ?: -1
                    if (length > maxFrame) throw IOException("Frame MJPEG terlalu besar ($length byte).")
                }
                continue
            }
            // Baris yang bukan header: bisa jadi data JPEG tanpa header bagian. Dibuang sampai SOI.
        }
        sawHeader = false
        return if (length >= 0) readExactly(length) else readUntilEoi()
    }

    private var sawHeader = false

    private fun readExactly(n: Int): ByteArray {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = inp.read(out, off, n - off)
            if (r < 0) throw EOFException("Stream MJPEG terputus di tengah frame.")
            off += r
        }
        return out
    }

    /** Tanpa Content-Length: mulai dari SOI (FFD8) sampai FFD9 yang langsung disusul CRLF/batas atau akhir stream. */
    private fun readUntilEoi(): ByteArray {
        // Lewati sampai SOI.
        var prev = -1
        while (true) {
            val b = inp.read()
            if (b < 0) throw EOFException("Stream MJPEG berakhir sebelum frame.")
            if (prev == 0xFF && b == 0xD8) break
            prev = b
        }
        val out = ByteArrayOutputStream(256 * 1024)
        out.write(0xFF); out.write(0xD8)
        prev = 0xD8
        while (true) {
            val b = inp.read()
            if (b < 0) {
                if (prev == 0xD9) return out.toByteArray()
                throw EOFException("Stream MJPEG terputus di tengah frame.")
            }
            out.write(b)
            if (out.size() > maxFrame) throw IOException("Frame MJPEG melebihi ${maxFrame shr 20} MB.")
            if (prev == 0xFF && b == 0xD9 && endsHere()) return out.toByteArray()
            prev = b
        }
    }

    /** FFD9 juga bisa muncul di thumbnail EXIF: pastikan sesudahnya batas bagian, baris kosong, atau akhir stream. */
    private fun endsHere(): Boolean {
        val peek = (boundary?.size ?: 2) + 4
        inp.mark(peek)
        val buf = ByteArray(peek)
        var n = 0
        while (n < peek) {
            val r = inp.read(buf, n, peek - n)
            if (r < 0) break
            n += r
        }
        inp.reset()
        if (n == 0) return true
        var i = 0
        while (i < n && (buf[i] == '\r'.code.toByte() || buf[i] == '\n'.code.toByte())) i++
        if (i == n) return true
        val b = boundary ?: return buf[i] == '-'.code.toByte() && i + 1 < n && buf[i + 1] == '-'.code.toByte()
        if (n - i < b.size) return false
        for (k in b.indices) if (buf[i + k] != b[k]) return false
        return true
    }

    /** Baris ASCII sampai LF (CR dibuang); null di akhir stream. Panjang baris dibatasi. */
    private fun readLine(): String? {
        val sb = StringBuilder()
        while (true) {
            inp.mark(2)
            val b = inp.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (b == 0xFF && sb.isEmpty()) {
                // Data JPEG tanpa header bagian: kembalikan untuk readUntilEoi.
                inp.reset()
                sawHeader = true
                return ""
            }
            sb.append(b.toChar())
            if (sb.length > 1024) sb.setLength(0) // sampah biner: abaikan sampai baris berikutnya
        }
    }

    companion object {
        fun boundaryOf(contentType: String?): String? {
            if (contentType == null) return null
            val m = Regex("boundary=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(contentType) ?: return null
            return m.groupValues[1].trim().removePrefix("--").ifEmpty { null }
        }
    }
}
