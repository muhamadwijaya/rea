package com.filatune.k2.ui.viewer

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

object GlSupport {
    /** OpenGL ES 2.0 tersedia (Robolectric/emulator tanpa GPU → renderer cadangan). */
    fun available(context: Context): Boolean {
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return false
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.deviceConfigurationInfo.reqGlEsVersion >= 0x20000
    }
}

/**
 * GLSurfaceView yang hanya menggambar saat ada perubahan (RENDERMODE_WHEN_DIRTY):
 * tidak membebani baterai saat diam, tetapi tiap gerakan jari langsung digambar ulang di GPU.
 */
class ViewerSurfaceView(context: Context, private val onFailure: (String) -> Unit) : GLSurfaceView(context) {
    @Volatile private var frame: ViewerFrame? = null
    @Volatile private var failed = false
    private val core = ViewerCore(AndroidGl, resources.displayMetrics.density)
    private val main = Handler(Looper.getMainLooper())

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(ConfigChooser())
        preserveEGLContextOnPause = true
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = guard { core.onSurfaceCreated() }
            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = guard { core.onSurfaceChanged(width, height) }
            override fun onDrawFrame(gl: GL10?) = guard { core.draw(frame) }
        })
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun submit(f: ViewerFrame) {
        frame = f
        if (!failed) requestRender()
    }

    private inline fun guard(block: () -> Unit) {
        if (failed) return
        try {
            block()
        } catch (e: Throwable) {
            failed = true
            Log.w("FilaTuneViewer", "Renderer GPU gagal, beralih ke cadangan", e)
            val msg = e.message ?: e.javaClass.simpleName
            main.post { onFailure(msg) }
        }
    }

    /** Coba MSAA 4× + depth 24, lalu turunkan sampai konfigurasi ES 2.0 apa pun. */
    private class ConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val es2 = 4 // EGL_OPENGL_ES2_BIT
            val renderable = 0x3040 // EGL_RENDERABLE_TYPE
            val attempts = listOf(
                intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24, renderable, es2, EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE),
                intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16, renderable, es2, EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE),
                intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24, renderable, es2, EGL10.EGL_NONE),
                intArrayOf(EGL10.EGL_DEPTH_SIZE, 16, renderable, es2, EGL10.EGL_NONE),
                intArrayOf(renderable, es2, EGL10.EGL_NONE),
            )
            val count = IntArray(1)
            for (a in attempts) {
                if (!egl.eglChooseConfig(display, a, null, 0, count) || count[0] <= 0) continue
                val configs = arrayOfNulls<EGLConfig>(count[0])
                if (egl.eglChooseConfig(display, a, configs, configs.size, count)) configs.firstOrNull()?.let { return it }
            }
            throw IllegalArgumentException("Tidak ada konfigurasi EGL untuk OpenGL ES 2.0")
        }
    }
}
