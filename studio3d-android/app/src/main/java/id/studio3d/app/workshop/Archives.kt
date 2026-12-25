package id.studio3d.app.workshop

import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/** Pembuka arsip secukupnya untuk rootfs Ubuntu, paket npm, dan rilis SolidCraft. */
object Archives {
    /** [place] menentukan jalur tujuan relatif untuk tiap entri, atau null untuk melewatinya. */
    fun untar(gz: InputStream, into: File, place: (String) -> String? = { it }) = GZIPInputStream(gz, 1 shl 16).use { src ->
        val header = ByteArray(512)
        var longName: String? = null
        var longLink: String? = null
        while (true) {
            src.fully(header)
            if (header.all { it == 0.toByte() }) break
            val size = header.number(124, 12)
            val type = header[156].toInt().toChar()
            when (type) {
                'L' -> { longName = src.block(size).decodeToString().trimEnd('\u0000'); continue }
                'K' -> { longLink = src.block(size).decodeToString().trimEnd('\u0000'); continue }
                'x' -> {
                    val pax = pax(src.block(size))
                    pax["path"]?.let { longName = it }; pax["linkpath"]?.let { longLink = it }
                    continue
                }
                'g' -> { src.block(size); continue }
            }
            val prefix = if (header.text(257, 5) == "ustar" && header[263] != ' '.code.toByte()) header.text(345, 155) else ""
            val name = longName ?: listOf(prefix, header.text(0, 100)).filter { it.isNotEmpty() }.joinToString("/")
            val link = longLink ?: header.text(157, 100)
            longName = null; longLink = null
            val target = place(name.removePrefix("./").trimEnd('/'))?.takeIf { it.isNotEmpty() }?.let { inside(into, it) }
            val mode = header.number(100, 8).toInt()
            when {
                target == null -> src.skipEntry(size)
                type == '5' -> { target.mkdirs(); target.mode(mode or 0b111_000_000) }
                type == '2' -> { target.parentFile!!.mkdirs(); Files.deleteIfExists(target.toPath()); Files.createSymbolicLink(target.toPath(), File(link).toPath()) }
                type == '1' -> {
                    // Android melarang hard link di data aplikasi, jadi isinya disalin.
                    val from = inside(into, checkNotNull(place(link.removePrefix("./"))))
                    Files.copy(from.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
                }
                type == '0' || type == '\u0000' -> {
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { src.copyExactly(size, it) }
                    src.skipFully((512 - size % 512) % 512)
                    target.mode(mode or 0b110_000_000)
                }
                else -> src.skipEntry(size)
            }
        }
    }

    fun unzip(zip: InputStream, into: File, place: (String) -> String? = { it }) = ZipInputStream(zip.buffered()).use { z ->
        while (true) {
            val e = z.nextEntry ?: break
            if (e.isDirectory) continue
            val target = place(e.name)?.let { inside(into, it) } ?: continue
            target.parentFile!!.mkdirs()
            target.outputStream().use(z::copyTo)
        }
    }

    private fun inside(root: File, path: String): File {
        val f = File(root, path)
        require(f.toPath().normalize().startsWith(root.toPath().normalize())) { "Arsip menunjuk ke luar folder: $path" }
        return f
    }

    private fun File.mode(bits: Int) {
        val all = PosixFilePermission.entries
        // Urutan enum POSIX sama dengan urutan bit, dari baca pemilik sampai jalankan lainnya.
        Files.setPosixFilePermissions(toPath(), all.filterIndexed { i, _ -> bits and (1 shl (8 - i)) != 0 }.toSet())
    }

    private fun ByteArray.text(at: Int, max: Int): String {
        var end = at
        while (end < at + max && this[end] != 0.toByte()) end++
        return decodeToString(at, end)
    }
    private fun ByteArray.number(at: Int, max: Int): Long = text(at, max).trim().ifEmpty { "0" }.toLong(8)

    private fun pax(data: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var at = 0
        while (at < data.size) {
            var space = at
            while (data[space] != ' '.code.toByte()) space++
            val length = data.decodeToString(at, space).toInt()
            val (k, v) = data.decodeToString(space + 1, at + length - 1).split("=", limit = 2)
            out[k] = v
            at += length
        }
        return out
    }

    private fun InputStream.fully(b: ByteArray) {
        var n = 0
        while (n < b.size) { val r = read(b, n, b.size - n); if (r < 0) throw EOFException("Arsip terpotong"); n += r }
    }
    private fun InputStream.block(size: Long): ByteArray = ByteArray(size.toInt()).also { fully(it); skipFully((512 - size % 512) % 512) }
    private fun InputStream.skipEntry(size: Long) = skipFully((size + 511) / 512 * 512)
    private fun InputStream.skipFully(count: Long) = copyExactly(count, null)
    private fun InputStream.copyExactly(count: Long, to: java.io.OutputStream?) {
        val buf = ByteArray(1 shl 16)
        var left = count
        while (left > 0) {
            val r = read(buf, 0, minOf(left, buf.size.toLong()).toInt())
            if (r < 0) throw EOFException("Arsip terpotong")
            to?.write(buf, 0, r)
            left -= r
        }
    }
}
