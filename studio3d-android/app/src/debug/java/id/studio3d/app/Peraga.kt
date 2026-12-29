package id.studio3d.app

import android.content.ContextWrapper
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.media.ImageReader
import id.studio3d.app.core.Action
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Drift
import id.studio3d.app.core.Effect
import id.studio3d.app.core.Extra
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.Native
import id.studio3d.app.core.Presenter
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import id.studio3d.app.core.Thing
import id.studio3d.app.media.Angle
import id.studio3d.app.media.FilmShot
import id.studio3d.app.media.Office3D
import id.studio3d.app.media.Overlay
import id.studio3d.app.media.Stage3D
import java.io.File
import java.util.zip.ZipFile

/**
 * Mesin gambar tanpa layanan Android lain, untuk emulator yang lambat. Dijalankan dengan app_process:
 * argumennya APK, folder hasil, lalu "kantor" atau nomor tempat yang digambar.
 */
object Peraga {
    private const val W = 360
    private const val H = 640
    private val reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3)

    @JvmStatic fun main(a: Array<String>) {
        try { val dir = File(a[1]); if (a[2] == "kantor") office(a[0], dir) else if (a[2] == "hidup") live(a[0], dir) else if (a[2] == "film") film(dir, a[3]) else if (a[2] == "ramai") crowds(a[0], dir, a.drop(3)) else if (a[2] == "gerak") moves(a[0], dir, a.drop(3)) else places(a[0], dir, a.drop(2).map(String::toInt)); println("SELESAI") } catch (e: Throwable) { e.printStackTrace(); println("GAGAL") }
        System.out.flush(); Runtime.getRuntime().halt(0)
    }

    /** Film 2D sungguhan sampai menjadi MP4, dari rencana yang sama dengan kiriman inti Rust. */
    private fun film(dir: File, plan: String) {
        val t0 = System.nanoTime(); val f = id.studio3d.app.core.AppJson.decodeFromString<id.studio3d.app.media.Film>(File(dir, plan).readText())
        id.studio3d.app.media.Filmer(ContextWrapper(null)).shoot(f, { false }) { p -> if (p % 20 == 0) println("$p%") }
        println("${f.out}: ${File(f.out).length() / 1024} KB, ${f.talk.size} gambar dalam ${(System.nanoTime() - t0) / 1_000_000_000} detik")
    }

    private fun strip(n: Int, file: File, draw: (Int) -> Unit) {
        val sheet = Bitmap.createBitmap(W * n, H, Bitmap.Config.ARGB_8888)
        for (k in 0 until n) {
            draw(k); Thread.sleep(80)
            reader.acquireLatestImage()?.use { img -> val p = img.planes[0]; Canvas(sheet).drawBitmap(Bitmap.createBitmap(p.rowStride / 4, H, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }, W * k * 1f, 0f, null) }
        }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }; println(file.name)
    }

    /** Kantor di thread-nya sendiri: dibuka, dilihat, permukaannya dilepas dan dipasang lagi, lalu ditutup. */
    private fun live(apk: String, dir: File) {
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance(); AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(assets, apk)
        val app = object : ContextWrapper(null) { override fun getAssets() = assets; override fun getApplicationContext() = this }
        val sim = Native.officeOpen(10, 7); val room = id.studio3d.app.media.LiveOffice(app, sim, 10, 0xEC4647, { f -> android.os.Handler(android.os.Looper.myLooper()!!).postDelayed({ f.doFrame(System.nanoTime()) }, 16) }) { 60f }
        fun wait(s: Int, ok: () -> Boolean): Boolean { repeat(s * 10) { if (ok()) return true; Thread.sleep(100) }; return false }
        val t0 = System.currentTimeMillis(); println("siap ${wait(400) { room.ready || room.failed }} gagal ${room.failed} dalam ${System.currentTimeMillis() - t0} ms")
        room.surface(reader.surface); room.resize(W, H); room.start(); val cpu = android.os.Process.getElapsedCpuTime()
        println("gambar ${wait(200) { room.look != null }}"); wait(120) { room.fps > 0 }; println("fps ${room.fps}, cpu ${android.os.Process.getElapsedCpuTime() - cpu} ms")
        room.surface(null); println("dilepas"); Thread.sleep(500); reader.acquireLatestImage()?.close(); room.surface(reader.surface)
        val before = room.frame; println("lanjut ${wait(200) { room.frame > before }}")
        strip(1, File(dir, "hidup.png")) { wait(20) { reader.acquireLatestImage()?.use { true } == true }; Thread.sleep(3_000) }
        // Simulasi ditutup lebih dulu, seperti saat jumlah meja berubah; thread-nya harus bertahan.
        Native.officeClose(sim); Thread.sleep(1_500); room.close(); Thread.sleep(1_500); println("ditutup rapi")
    }

    /** Urutan satu adegan dari datang sampai pergi, untuk melihat koreografinya. Isi tiap permintaan: GERAK,BENDA,neon|cerah. */
    private fun moves(apk: String, dir: File, which: List<String>) {
        val robot = ZipFile(apk).use { z -> z.getInputStream(z.getEntry("assets/robot.glb")).readBytes() }; var n = 0L
        val extra = listOf(Prop.APEL, Prop.BUKU).map { p -> File(dir, "$p.glb").apply { writeBytes(Native.mesh(p.name, 0, 0)) }.path }
        for (neon in listOf(true, false)) {
            val mine = which.withIndex().filter { it.value.endsWith("neon") == neon }; if (mine.isEmpty()) continue
            val stage = Stage3D(reader.surface, W, H, robot, 0xEC4647, neon = neon); val text = Overlay(W, H, 0xFFEC4647.toInt(), neon, "Studio 3D", which.size)
            for ((i, w) in mine) {
                val (act, prop) = w.split(','); val crowd = i % 2 == 0
                val shot = Shot("", "Cara roket terbang", if (neon) Setting3D.MENARA_NEON else Setting3D.entries[i], Move.DIAM, Mood.NETRAL, CameraMove.entries[i % 7], listOf(Prop.KOIN), subject = Prop.valueOf(prop), action = Action.valueOf(act), effect = Effect.KILAU,
                    robot = if (crowd) Presenter.TIDAK_ADA else Presenter.DI_SAMPING, extras = if (crowd) listOf(Extra("apple", "", "Apel"), Extra("book", "", "Buku catatan")) else emptyList())
                val words = "ini contoh kata yang diucapkan".split(' ').mapIndexed { k, x -> id.studio3d.app.core.WordTime(x, k * 0.8f, k * 0.8f + 0.8f) }
                stage.begin(shot, i, null, FilmShot(shot, 0f, 4f, words, null, if (crowd) extra else emptyList(), listOf(1.2f, 1.8f), emptyList()), i == which.lastIndex)
                strip(6, File(dir, "gerak-$i.png")) { k -> n++; val t = listOf(0.12f, 0.45f, 1.1f, 2.1f, 3.1f, 3.93f)[k]; text.draw(words, t, shot.headline, i); stage.setOverlay(text.bitmap); stage.frame(t, t / 4f, 0.3f, n * 40_000_000) }
            }
            stage.close()
        }
    }

    /** Adegan ramai. Isi tiap permintaan: PERMAINAN,jumlah,BENDA,neon|cerah|datar. */
    private fun crowds(apk: String, dir: File, which: List<String>) {
        val robot = ZipFile(apk).use { z -> z.getInputStream(z.getEntry("assets/robot.glb")).readBytes() }; var n = 0L
        val logo = File(dir, "logo.png").apply { val b = Bitmap.createBitmap(200, 140, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(0xFF1155CC.toInt()); outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }.path
        val colors = listOf(0xE94B4B, 0x3D7BF2, 0x35B96B, 0xF4B72E, 0x9A5CF0, 0xF47B2A, 0x1FB8B0, 0xF0689F, 0xE9EDF5, 0x9C6B45, 0x3A4256, 0x67C8F5)
        val own = File(dir, "peraga").listFiles().orEmpty().filter { it.name.startsWith("orang") }.map { id.studio3d.app.media.Player(it.path) }
        for (kind in listOf("neon", "cerah", "datar")) {
            val mine = which.withIndex().filter { it.value.endsWith(kind) }; if (mine.isEmpty()) continue; val neon = kind == "neon"
            val stage = Stage3D(reader.surface, W, H, robot, 0xEC4647, neon = neon, flat = kind == "datar").apply { players = (own + colors.map { id.studio3d.app.media.Player(color = it) }).take(12) }; val text = Overlay(W, H, 0xFFEC4647.toInt(), neon, "Studio 3D", which.size, logo)
            for ((i, w) in mine) {
                val (play, count, prop) = w.split(','); val guide = i % 2 == 0
                val shot = Shot("", "Ramai sekali", if (neon) Setting3D.MENARA_NEON else Setting3D.entries[(i * 5 + 1) % 17], Move.DIAM, Mood.NETRAL, CameraMove.entries[i % 7], listOf(Prop.KOIN), subject = Prop.valueOf(prop), action = Action.MUNCUL, effect = Effect.KILAU, robot = if (guide) Presenter.DI_SAMPING else Presenter.TIDAK_ADA, play = id.studio3d.app.core.Play.valueOf(play))
                val words = "ini contoh kata yang diucapkan".split(' ').mapIndexed { k, x -> id.studio3d.app.core.WordTime(x, k * 0.8f, k * 0.8f + 0.8f) }; val t0 = System.nanoTime()
                stage.begin(shot, i, null, FilmShot(shot, 0f, 4f, words, null, cast = (if (guide) listOf(-1) else emptyList()) + List(count.toInt()) { it }), i == which.lastIndex)
                strip(5, File(dir, "ramai-$i.png")) { k -> n++; val t = listOf(0.7f, 1.35f, 2.0f, 2.7f, 3.4f)[k]; text.draw(words, t, shot.headline, i); stage.setOverlay(text.bitmap); stage.frame(t, t / 4f, 0.3f, n * 40_000_000) }
                println("$w ${(System.nanoTime() - t0) / 1_000_000} ms")
            }
            stage.close()
        }
    }

    /** Tiap tempat dari tiga sudut kamera dengan partikel berbeda. Berkas di folder peraga menjadi benda utamanya. */
    private fun places(apk: String, dir: File, which: List<Int>) {
        val robot = ZipFile(apk).use { z -> z.getInputStream(z.getEntry("assets/robot.glb")).readBytes() }
        val stage = Stage3D(reader.surface, W, H, robot, 0xEC4647); stage.setOverlay(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)); var n = 0L
        val own = File(dir, "peraga").listFiles().orEmpty().sorted(); val props = Prop.entries.filter { it != Prop.KHUSUS }
        val extra = listOf(Prop.APEL, Prop.BUKU).map { p -> File(dir, "$p.glb").apply { writeBytes(Native.mesh(p.name, 0, 0)) }.path }
        for (i in which) {
            val angles = listOf(Angle(0f, CameraMove.entries[i % 7], -1), Angle(2f, CameraMove.CLOSE_UP, 0), Angle(4f, CameraMove.entries[(i + 3) % 7], 1), Angle(6f, CameraMove.entries[(i + 5) % 7], 2))
            val shot = Shot("", "", Setting3D.entries[i], Move.entries[i % Move.entries.size], Mood.entries[i % 4], CameraMove.entries[i % 7], List(3) { props[(i * 4 + 1 + it) % props.size] }, subject = props[(i * 7) % props.size],
                action = Action.MUNCUL, effect = Effect.entries[1 + i % (Effect.entries.size - 1)], robot = Presenter.entries[i % 3])
            stage.begin(shot, i, own.getOrNull(i % own.size.coerceAtLeast(1))?.readBytes(), FilmShot(shot, 0f, 8f, emptyList(), null, extra, listOf(0.5f, 1f), angles))
            strip(4, File(dir, "tempat-$i.png")) { k -> n++; val t = listOf(1.6f, 3f, 5f, 6.4f)[k]; stage.frame(t, t / 8f, 0.3f, n * 40_000_000) }
            println("tempat $i ${shot.setting} ${shot.effect}")
        }
    }

    /** Kantor dengan empat benda milik pemilik: hewan, yang melayang, yang berputar, dan yang diwarnai. */
    private fun office(apk: String, dir: File) {
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance(); AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(assets, apk)
        val sim = Native.officeOpen(10, 7); val room = Office3D(object : ContextWrapper(null) { override fun getAssets() = assets }, sim, 10, 0xEC4647); val idle = BooleanArray(10)
        fun thing(i: Int, prop: Prop, x: Float, z: Float, size: Float, how: Drift, color: String = "") = File(dir, "benda-$prop.glb").let { f ->
            f.writeBytes(Native.mesh(prop.name, 0, 0)); Thing("b$i", file = f.path, name = prop.name, motion = how, usable = i > 0, size = size, x = x, z = z, color = color, glow = color.isNotEmpty())
        }
        println("rusak: " + room.furnish(listOf(thing(0, Prop.KUCING, -1.3f, 0.9f, 0.45f, Drift.BERKELIARAN), thing(1, Prop.ROKET, 1.3f, 0.9f, 1.2f, Drift.MELAYANG), thing(2, Prop.MOBIL, 2.9f, 0.9f, 0.7f, Drift.BERPUTAR), thing(3, Prop.APEL, 0f, 1.5f, 0.5f, Drift.DIAM, "#3DFF8A"))))
        room.surface(reader.surface); room.resize(W, H); var n = 0L
        strip(4, File(dir, "kantor.png")) { k ->
            room.turn = if (k < 2) 20f else -25f; room.zoom = if (k % 2 == 0) Office3D.HOME else 0.55f
            repeat(24) { repeat(5) { room.step(0.1f, idle) }; n++; room.render(n * 40_000_000) }
        }
        room.close(); Native.officeClose(sim)
    }
}
