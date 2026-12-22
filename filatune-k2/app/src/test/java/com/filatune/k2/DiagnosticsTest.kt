package com.filatune.k2

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.backend.diag.Diagnostics
import com.filatune.k2.ui.web.WebHolder
import com.filatune.k2.ui.web.WebSite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

/** Laporan masalah (ANR/crash dari sistem, macet) dan pemulihan saat mesin web (renderer WebView) berhenti. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() {
        Diagnostics.install(app)
        Diagnostics.clear()
        app.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private val anrTrace = """
        Subject: Input dispatching timed out (com.filatune.k2/.MainActivity, Waited 5001ms for MotionEvent)
        
        ----- pid 4242 at 2026-12-16 10:00:00.000 -----
        Cmd line: com.filatune.k2
        
        "main" prio=5 tid=1 Blocked
          | group="main" sCount=1 ucsCount=0
          at com.filatune.k2.ui.Foo.draw(Foo.kt:10)
          - waiting to lock <0x0abc> (a java.lang.Object) held by thread 23
          at android.view.Choreographer.doFrame(Choreographer.java:1)
        
        "Signal Catcher" daemon prio=10 tid=7 Runnable
          at signal.Catcher(Native method)
        
        "slicer" prio=5 tid=23 Runnable
          at com.filatune.k2.backend.slicer.Busy.run(Busy.kt:5)
        
        "RenderThread" sysTid=4300
          native: #00 pc 0009a6dc  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28)
          native: #01 pc 00123456  /system/lib64/libhwui.so (android::uirenderer::WebViewFunctor::drawGl+40)
        
    """.trimIndent()

    @Test
    fun systemAnrIsSavedOnceWithMainThreadAndLockHolder() {
        val am = app.getSystemService(ActivityManager::class.java)
        val now = System.currentTimeMillis()
        shadowOf(am).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(app.packageName)
                .setReason(ApplicationExitInfo.REASON_ANR)
                .setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND)
                .setTimestamp(now - 60_000)
                .setDescription("user request after error: Input dispatching timed out")
                .setPss(400L * 1024).setRss(600L * 1024)
                .setTraceInputStream(anrTrace.byteInputStream())
                .build(),
        )
        // Ditutup sistem saat di latar adalah hal biasa: tidak dilaporkan.
        shadowOf(am).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(app.packageName)
                .setReason(ApplicationExitInfo.REASON_LOW_MEMORY)
                .setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)
                .setTimestamp(now - 30_000)
                .build(),
        )

        val found = Diagnostics.scanExits(app)
        assertEquals(1, found.size)
        val r = found.single()
        assertEquals(Diagnostics.Kind.ANR, r.kind)
        assertEquals(now - 60_000, r.time)
        val text = r.text()
        assertTrue(text, text.contains("Input dispatching timed out"))
        assertTrue(text, text.contains("Foo.draw"))
        assertTrue("thread pemegang kunci ikut dicatat: $text", text.contains("Busy.run"))
        assertFalse(text.contains("Signal Catcher"))
        assertTrue("thread render (GPU WebView) ikut dicatat: $text", text.contains("WebViewFunctor::drawGl"))
        assertTrue(text.contains("PSS 400 MB"))
        assertEquals(r.file, Diagnostics.unseen.value?.file)
        assertEquals(listOf(r.file), Diagnostics.reports().map { it.file })

        // Pemindaian berikutnya tidak mengulang kejadian yang sama.
        Diagnostics.markSeen()
        assertTrue(Diagnostics.scanExits(app).isEmpty())
        assertNull(Diagnostics.unseen.value)
        assertTrue(Diagnostics.shareText().contains("Tidak menanggapi (ANR)"))
    }

    @Test
    fun reportsAreBoundedAndClearable() {
        val base = System.currentTimeMillis()
        repeat(20) { Diagnostics.record(Diagnostics.Kind.STALL, "macet $it", base + it) }
        val list = Diagnostics.reports()
        assertEquals(12, list.size)
        assertEquals(base + 19, list.first().time)
        assertTrue(list.first().text().contains("macet 19"))
        assertTrue(list.first().text().contains("Aplikasi: FilaTune K2"))
        Diagnostics.clear()
        assertTrue(Diagnostics.reports().isEmpty())
    }

    @Test
    fun deadRendererDoesNotTakeTheAppDownAndCanReload() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val holder = WebHolder(WebSite.MODELS)
        val first = holder.obtain(activity)
        val client = shadowOf(first).webViewClient
        val gen = holder.generation

        val handled = client.onRenderProcessGone(first, gone(crashed = false))
        assertTrue("aplikasi menangani kematian renderer (tanpa ini aplikasi ikut ditutup)", handled)
        assertTrue(shadowOf(first).wasDestroyCalled())
        assertEquals(gen + 1, holder.generation)
        assertTrue(holder.stopped!!.contains("memori"))
        assertTrue(Diagnostics.reports().any { it.kind == Diagnostics.Kind.WEBVIEW && it.text().contains("Crash: false") })

        holder.restart()
        assertNull(holder.stopped)
        val second = holder.obtain(activity)
        assertNotSame(first, second)

        // WebView lama yang masih melapor setelah diganti hanya dibuang, halaman baru tetap jalan.
        assertTrue(client.onRenderProcessGone(first, gone(crashed = true)))
        assertNull(holder.stopped)
        assertTrue(shadowOf(second).webViewClient.onRenderProcessGone(second, gone(crashed = true)))
        assertTrue(holder.stopped!!.contains("crash"))
    }

    private fun gone(crashed: Boolean) = object : RenderProcessGoneDetail() {
        override fun didCrash() = crashed
        override fun rendererPriorityAtExit() = WebView.RENDERER_PRIORITY_BOUND
    }
}
