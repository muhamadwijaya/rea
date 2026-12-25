package id.studio3d.app.workshop

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import id.studio3d.app.social.Http
import id.studio3d.app.social.SocialException
import id.studio3d.app.social.get
import id.studio3d.app.social.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

class Ran(val code: Int, val out: String, val err: String)

/** Linux mini di folder privat aplikasi, dijalankan lewat PRoot tanpa root. Tempat Claude Code dan SolidCraft bekerja. */
class Sandbox(private val context: Context, private val http: Http) {
    private class Package(val file: String, val url: String, val algorithm: String, val sum: ByteArray, val unpack: (File) -> Unit)

    private val arm = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
    private val natives get() = File(context.applicationInfo.nativeLibraryDir.orEmpty())
    private val home = File(context.filesDir, "bengkel")
    private val linux = File(home, "linux")
    val work = File(home, "kerja")
    val web = File(home, "web")

    /** Ponsel 32-bit tidak punya Claude Code maupun SolidCraft. */
    val supported get() = File(natives, "libproot.so").exists()
    val installed get() = marks.all { File(home, it).exists() }
    val webInstalled get() = File(home, WEB_MARK).exists()
    val claudeVersion get() = File(home, CLAUDE_MARK).takeIf { it.exists() }?.readText().orEmpty()

    suspend fun install(progress: (String, Int) -> Unit) = withContext(Dispatchers.IO) {
        check(supported) { "Ponsel ini 32-bit. Bengkel 3D butuh ponsel 64-bit." }
        val free = context.filesDir.usableSpace
        if (!installed && free < NEEDED) throw IOException("Ruang kosong kurang: butuh sekitar 2,5 GB, tersedia ${free / 1_000_000} MB")
        if (!File(home, LINUX_MARK).exists()) {
            val base = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-"
            fetch(
                Package("ubuntu.tgz", base + if (arm) "arm64.tar.gz" else "amd64.tar.gz", "SHA-256",
                    hex(if (arm) "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2" else "e77b6f10c2590cef872b33ee9f635a0e3fd1f57fb074c0e52b5c7f56147a0c86"),
                ) { f -> linux.deleteRecursively(); Archives.untar(f.inputStream(), linux); prepareLinux() },
                "Linux mini", progress,
            )
            File(home, LINUX_MARK).writeText("24.04.5")
        }
        if (!File(home, CAD_MARK).exists()) {
            val name = "solidcraft-cli-$CAD-linux-" + if (arm) "aarch64" else "x86_64"
            fetch(
                Package("solidcraft.tgz", "$RELEASE/$name.tar.gz", "SHA-256",
                    hex(if (arm) "b15b84c53e5542c79968c2b956a1619ee75012014be09e11b98ae105227d30f4" else "aa2f790bba631ac9d3760b31ae58901d9f8fe043df7d9323fe83077f76f3ec47"),
                ) { f -> Archives.untar(f.inputStream(), File(linux, "opt/solidcraft")) { it.removePrefix(name).trimStart('/') } },
                "SolidCraft", progress,
            )
            File(home, CAD_MARK).writeText(CAD)
        }
        updateClaude(progress)
    }

    /** Memasang rilis Claude Code terbaru dari npm, apa adanya; keasliannya dicek dengan sidik dari registri. */
    suspend fun updateClaude(progress: (String, Int) -> Unit) = withContext(Dispatchers.IO) {
        val name = "claude-code-linux-" + if (arm) "arm64" else "x64"
        val latest = http.send(Request.Builder().url("https://registry.npmjs.org/@anthropic-ai/$name/latest").build()).json
        val version = latest["version"].text ?: throw SocialException("Versi Claude Code tidak ditemukan")
        if (version == claudeVersion) return@withContext
        val sum = latest["dist"]["integrity"].text?.takeIf { it.startsWith("sha512-") } ?: throw SocialException("Sidik Claude Code tidak ditemukan")
        fetch(
            Package("claude-$version.tgz", latest["dist"]["tarball"].text!!, "SHA-512", Base64.getDecoder().decode(sum.removePrefix("sha512-"))) { f ->
                val fresh = File(linux, "opt/claude-baru").apply { deleteRecursively() }
                Archives.untar(f.inputStream(), fresh) { it.removePrefix("package/") }
                val place = File(linux, "opt/claude").apply { deleteRecursively() }
                check(fresh.renameTo(place)) { "Claude Code tidak bisa dipasang" }
            },
            "Claude Code", progress,
        )
        File(home, CLAUDE_MARK).writeText(version)
    }

    suspend fun installWeb(progress: (String, Int) -> Unit) = withContext(Dispatchers.IO) {
        val name = "solidcraft-web-$CAD"
        fetch(
            Package("web.zip", "$RELEASE/$name.zip", "SHA-256", hex("ad481a30378412947082469cfeeccb486871528dc42a4a4ce4700d747c572409")) { f ->
                web.deleteRecursively(); Archives.unzip(f.inputStream(), web) { it.removePrefix("$name/") }
            },
            "SolidCraft Web", progress,
        )
        File(home, WEB_MARK).writeText(CAD)
    }

    fun remove() {
        // Tanda dihapus lebih dulu supaya pemasangan yang terpotong tidak dianggap utuh.
        (marks + WEB_MARK).forEach { File(home, it).delete() }
        home.deleteRecursively()
    }

    private fun prepareLinux() {
        File(linux, HOME).mkdirs(); File(linux, "opt/bin").mkdirs(); File(linux, "kerja").mkdirs()
        val uid = android.os.Process.myUid()
        File(linux, "etc/passwd").appendText("studio:x:$uid:$uid:Studio:/$HOME:/bin/sh\n")
        File(linux, "etc/group").appendText("studio:x:$uid:\n")
        File(linux, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
        // Claude Code memanggil "peramban"; alamatnya ditaruh di berkas lalu dibuka aplikasi di peramban ponsel.
        File(linux, "opt/bin/buka-browser").apply { writeText("#!/bin/sh\nprintf '%s' \"\$1\" > /tmp/buka.baru && mv /tmp/buka.baru /tmp/buka\n"); setExecutable(true) }
        // Sebagian /proc tertutup untuk aplikasi Android, padahal Claude Code membacanya untuk info CPU.
        File(linux, "opt/proc").mkdirs()
        File(linux, "opt/proc/stat").writeText(buildString {
            appendLine("cpu  1000 0 1000 100000 0 0 0 0 0 0")
            repeat(Runtime.getRuntime().availableProcessors()) { appendLine("cpu$it 100 0 100 10000 0 0 0 0 0 0") }
            appendLine("ctxt 100000\nbtime 1700000000\nprocesses 1000\nprocs_running 1\nprocs_blocked 0")
        })
        File(linux, "opt/proc/loadavg").writeText("0.10 0.10 0.10 1/100 1000\n")
        File(linux, "opt/proc/uptime").writeText("100000.00 100000.00\n")
        File(linux, "opt/proc/version").writeText("Linux version 6.1.0 (studio@studio) #1 SMP PREEMPT\n")
    }

    val requestedPage get() = File(linux, "tmp/buka")

    /** Menyiapkan proses di dalam Linux mini. Folder [work] terlihat sebagai /kerja. */
    fun process(args: List<String>, extra: Map<String, String> = emptyMap(), cwd: String = "/kerja"): Process {
        val libs = File(home, "lib").apply { mkdirs() }
        // Folder pustaka berpindah tiap aplikasi diperbarui, jadi tautannya dibuat ulang.
        File(libs, "libtalloc.so.2").toPath().let { Files.deleteIfExists(it); Files.createSymbolicLink(it, File(natives, "libtalloc.so").toPath()) }
        val tmp = File(home, "tmp").apply { mkdirs() }
        work.mkdirs()
        File(linux, "etc/resolv.conf").apply { Files.deleteIfExists(toPath()); writeText(dns().joinToString("") { "nameserver $it\n" }) }
        val fakes = listOf("stat", "loadavg", "uptime", "version").filterNot { runCatching { File("/proc/$it").inputStream().use { s -> s.read() } }.isSuccess }
        val command = buildList {
            add(File(natives, "libproot.so").path)
            addAll(listOf("--kill-on-exit", "--link2symlink", "-r", linux.path, "-w", cwd))
            for (b in listOf("/dev", "/proc", "/sys", "${work.path}:/kerja", "${tmp.path}:/dev/shm")) { add("-b"); add(b) }
            for (f in fakes) { add("-b"); add("${linux.path}/opt/proc/$f:/proc/$f") }
            addAll(listOf("/usr/bin/env", "-i"))
            val env = mapOf(
                "HOME" to "/$HOME", "USER" to "studio", "PATH" to "/opt/bin:/opt/claude:/opt/solidcraft:/usr/bin:/bin", "LANG" to "C.UTF-8", "TERM" to "dumb",
                "TMPDIR" to "/tmp", "BROWSER" to "/opt/bin/buka-browser", "DISABLE_AUTOUPDATER" to "1",
            ) + extra
            env.forEach { (k, v) -> add("$k=$v") }
            addAll(args)
        }
        return ProcessBuilder(command).directory(home).apply {
            environment().apply {
                put("PROOT_LOADER", File(natives, "libproot-loader.so").path)
                put("PROOT_TMP_DIR", tmp.path)
                put("LD_LIBRARY_PATH", "${libs.path}:${natives.path}")
            }
        }.start()
    }

    /** Menjalankan sampai selesai; prosesnya dihentikan bila dibatalkan atau lewat [minutes] menit. */
    suspend fun run(args: List<String>, minutes: Long, extra: Map<String, String> = emptyMap()): Ran = withContext(Dispatchers.IO) {
        val p = process(args, extra)
        try {
            p.outputStream.close()
            coroutineScope {
                val out = async { runCatching { p.inputStream.bufferedReader().readText() }.getOrDefault("") }
                val err = async { runCatching { p.errorStream.bufferedReader().readText() }.getOrDefault("") }
                val done = try { runInterruptible { p.waitFor(minutes, TimeUnit.MINUTES) } } finally { stop(p) }
                if (!done) throw IOException("${args.first().substringAfterLast('/')} tidak selesai dalam $minutes menit")
                Ran(p.exitValue(), out.await(), err.await())
            }
        } finally {
            stop(p)
        }
    }

    /** PRoot dengan --kill-on-exit ikut mematikan anak-anaknya bila diberi SIGTERM, bukan SIGKILL. */
    suspend fun stop(p: Process) = withContext(NonCancellable + Dispatchers.IO) {
        if (p.isAlive) { p.destroy(); if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly() }
    }

    private fun dns(): List<String> {
        val net = context.getSystemService(ConnectivityManager::class.java)
        val phone = runCatching { net.getLinkProperties(net.activeNetwork)?.dnsServers?.mapNotNull { it.hostAddress?.takeIf { a -> '%' !in a } } }.getOrNull().orEmpty()
        return (phone + listOf("8.8.8.8", "1.1.1.1")).distinct().take(3)
    }

    private val downloads = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** Unduhan yang terputus dilanjutkan dari posisi terakhir. */
    private suspend fun fetch(p: Package, label: String, progress: (String, Int) -> Unit) {
        val file = File(File(home, "unduhan").apply { mkdirs() }, p.file)
        var failures = 0
        while (true) {
            try {
                val have = file.length()
                downloads.newCall(Request.Builder().url(p.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()).execute().use { r ->
                    if (r.code == 416) return@use
                    if (!r.isSuccessful) throw IOException("$label tidak bisa diunduh: HTTP ${r.code}")
                    val append = r.code == 206
                    val body = r.body!!
                    val total = body.contentLength() + if (append) have else 0
                    var got = if (append) have else 0
                    java.io.FileOutputStream(file, append).use { out ->
                        val buf = ByteArray(1 shl 16); val input = body.byteStream(); var shown = -1
                        while (true) {
                            currentCoroutineContextActive()
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); got += n; failures = 0
                            val pct = if (total > 0) (got * 100 / total).toInt() else 0
                            if (pct != shown) { shown = pct; progress("Mengunduh $label", pct) }
                        }
                    }
                }
                break
            } catch (e: IOException) {
                if (++failures >= 5) throw e
                kotlinx.coroutines.delay(2_000L * failures)
            }
        }
        progress("Memeriksa dan memasang $label", 100)
        val digest = MessageDigest.getInstance(p.algorithm)
        file.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        if (!digest.digest().contentEquals(p.sum)) { file.delete(); throw IOException("Unduhan $label rusak, coba lagi") }
        p.unpack(file)
        file.delete()
    }

    private suspend fun currentCoroutineContextActive() = kotlinx.coroutines.currentCoroutineContext().ensureActive()
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private companion object {
        const val CAD = "0.72.0"
        const val RELEASE = "https://github.com/tangency-labs/solidcraft/releases/download/v$CAD"
        const val HOME = "home/studio"
        const val NEEDED = 2_500_000_000L
        const val LINUX_MARK = "terpasang-linux"
        const val CAD_MARK = "terpasang-solidcraft"
        const val CLAUDE_MARK = "terpasang-claude"
        const val WEB_MARK = "terpasang-web"
        val marks = listOf(LINUX_MARK, CAD_MARK, CLAUDE_MARK)
    }
}
