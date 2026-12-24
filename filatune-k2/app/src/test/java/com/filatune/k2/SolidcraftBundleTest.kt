package com.filatune.k2

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.ui.web.SolidcraftBundle
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Penyaji aset SolidCraft offline: hanya path di dalam bundel yang bisa dibaca, jenis isi benar, index diberi skrip awal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SolidcraftBundleTest {
    private fun url(path: String) = Uri.parse("https://${SolidcraftBundle.HOST}$path")

    @Test
    fun onlyBundlePathsMapToAssets() {
        assertEquals("solidcraft/index.html", SolidcraftBundle.assetPath(url("/solidcraft/")))
        assertEquals("solidcraft/index.html", SolidcraftBundle.assetPath(Uri.parse(SolidcraftBundle.HOME)))
        assertEquals(
            "solidcraft/icons/32x32/io.tangencylabs.solidcraft.png",
            SolidcraftBundle.assetPath(url("/solidcraft/icons/32x32/io.tangencylabs.solidcraft.png?v=1")),
        )
        // Keluar dari folder bundel (juga lewat percent-encoding), segmen kosong, host/skema lain: ditolak.
        listOf(
            url("/solidcraft/../index.html"),
            url("/solidcraft/%2e%2e/build.json"),
            url("/solidcraft/icons//x.png"),
            url("/solidcraft/a\\b.js"),
            url("/other/index.html"),
            Uri.parse("http://${SolidcraftBundle.HOST}/solidcraft/index.html"),
            Uri.parse("https://app.solidcraft.io/solidcraft/index.html"),
        ).forEach { assertNull(it.toString(), SolidcraftBundle.assetPath(it)) }
    }

    @Test
    fun responsesFollowAssetsAndMethods() {
        val files = mapOf("solidcraft/index.html" to "<html>", "solidcraft/app_bg.wasm" to "\u0000asm")
        val open: (String) -> java.io.InputStream = { p ->
            files[p]?.let { ByteArrayInputStream(it.encodeToByteArray()) } ?: throw FileNotFoundException(p)
        }
        val wasm = SolidcraftBundle.respond(url("/solidcraft/app_bg.wasm"), "GET", open)!!
        assertEquals(200, wasm.status)
        assertEquals("application/wasm", wasm.mime)
        assertEquals("\u0000asm", wasm.body!!.readBytes().decodeToString())

        assertEquals(404, SolidcraftBundle.respond(url("/solidcraft/missing.js"), "GET", open)!!.status)
        assertEquals(404, SolidcraftBundle.respond(url("/solidcraft/../secret"), "GET", open)!!.status)
        assertEquals(405, SolidcraftBundle.respond(url("/solidcraft/index.html"), "POST", open)!!.status)
        // Bukan milik bundel: WebView memuatnya seperti biasa.
        assertNull(SolidcraftBundle.respond(Uri.parse("https://example.com/solidcraft/index.html"), "GET", open))
    }

    @Test
    fun mimeTypes() {
        assertEquals("text/javascript", SolidcraftBundle.mimeOf("solidcraft/solidcraft-web.js"))
        assertEquals("application/wasm", SolidcraftBundle.mimeOf("x_bg.WASM"))
        assertEquals("application/manifest+json", SolidcraftBundle.mimeOf("manifest.webmanifest"))
        assertEquals("image/svg+xml", SolidcraftBundle.mimeOf("solidcraft-mark.svg"))
        assertEquals("application/octet-stream", SolidcraftBundle.mimeOf("LICENSES/LICENSE-MIT"))
    }

    @Test
    fun indexGetsHeadScriptBeforePageScripts() {
        val html = "<!doctype html><html><head lang=\"en\"><script src=\"app.js\"></script></head><body></body></html>"
        val patched = SolidcraftBundle.patchIndex(html, "window.shim=1;")
        val head = patched.indexOf("<head lang=\"en\">") + "<head lang=\"en\">".length
        assertTrue(patched.startsWith("<script>try{delete Navigator.prototype.serviceWorker}", head))
        assertTrue(patched.indexOf("window.shim=1;") < patched.indexOf("app.js"))
        // Kanvas egui/wgpu dibatasi 2× sebelum skrip halaman membaca devicePixelRatio.
        val cap = patched.indexOf("Math.min(d.get.call(window),${SolidcraftBundle.MAX_PIXEL_RATIO})")
        assertTrue(cap in head until patched.indexOf("app.js"))
        // Ukuran kanvas memakai devicePixelRatio yang sama dengan egui, agar sentuhan jatuh di tempat yang terlihat.
        val size = patched.indexOf(SolidcraftBundle.CANVAS_SIZE_FROM_CAP)
        assertTrue(size in cap until patched.indexOf("app.js"))
        assertTrue(SolidcraftBundle.patchIndex("<p>x</p>", "s").startsWith("<script>"))
        assertTrue(!patched.contains(SolidcraftBundle.NO_MSAA))
        // Mode ringan: kanvas 1,5×, WebGL2 tanpa MSAA, semuanya sebelum skrip halaman.
        val light = SolidcraftBundle.patchIndex(html, "window.shim=1;", light = true)
        val app = light.indexOf("app.js")
        assertTrue(light.indexOf("Math.min(d.get.call(window),${SolidcraftBundle.LIGHT_PIXEL_RATIO})") in 0 until app)
        assertTrue(light.indexOf(SolidcraftBundle.WEBGL_ONLY) in 0 until app)
        assertTrue(light.indexOf(SolidcraftBundle.NO_MSAA) in 0 until app)
        // Tablet: mode ringan tetap 2× (teks egui tidak buram), WebGPU & MSAA tetap mati.
        val tablet = SolidcraftBundle.patchIndex(html, "window.shim=1;", light = true, largeScreen = true)
        assertTrue(tablet.contains("Math.min(d.get.call(window),${SolidcraftBundle.MAX_PIXEL_RATIO})"))
        assertFalse(tablet.contains("Math.min(d.get.call(window),${SolidcraftBundle.LIGHT_PIXEL_RATIO})"))
        assertTrue(tablet.contains(SolidcraftBundle.NO_MSAA))
    }

    @Test
    fun debugBuildHasNoBundle() {
        // Build debug/uji tidak membawa aset SolidCraft, jadi tab Desain 3D memakai situs online.
        assertNull(SolidcraftBundle.version(ApplicationProvider.getApplicationContext<android.app.Application>().assets))
    }
}
