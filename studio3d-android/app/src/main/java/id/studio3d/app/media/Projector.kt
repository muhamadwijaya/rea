package id.studio3d.app.media

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Menempelkan gambar jadi beserta tulisannya ke permukaan encoder. Dipakai dan ditutup di satu thread. */
class Projector(surface: Surface, private val width: Int, private val height: Int) : AutoCloseable {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY).also { check(EGL14.eglInitialize(it, IntArray(2), 0, IntArray(2), 1)) { "EGL tidak siap" } }
    private val config: EGLConfig = arrayOfNulls<EGLConfig>(1).also { found ->
        val want = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE)
        check(EGL14.eglChooseConfig(display, want, 0, found, 0, 1, IntArray(1), 0) && found[0] != null) { "GPU tidak bisa merekam" }
    }[0]!!
    private val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
    private val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
    private val names = IntArray(2)
    private var written = false

    init {
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "Permukaan encoder tidak bisa dipakai" }
        val program = GLES20.glCreateProgram()
        for ((kind, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GLES20.glCreateShader(kind); GLES20.glShaderSource(s, code); GLES20.glCompileShader(s); GLES20.glAttachShader(program, s)
        }
        GLES20.glLinkProgram(program)
        check(IntArray(1).also { GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, it, 0) }[0] != 0) { "Shader ditolak GPU: ${GLES20.glGetProgramInfoLog(program)}" }
        GLES20.glUseProgram(program)
        val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); corners.position(0)
        val at = GLES20.glGetAttribLocation(program, "at"); GLES20.glEnableVertexAttribArray(at); GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glGenTextures(2, names, 0)
        for (n in names) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, n)
            for (k in listOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_LINEAR)
            for (k in listOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, names[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glViewport(0, 0, width, height)
        // Warna tulisannya sudah dikalikan dengan tembus pandangnya.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun caption(b: Bitmap) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, names[1]); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); written = true }

    fun show(page: ByteBuffer, ns: Long) {
        page.position(0)
        GLES20.glDisable(GLES20.GL_BLEND); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, names[0])
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, page)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (written) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, names[1]); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4) }
        EGLExt.eglPresentationTimeANDROID(display, window, ns)
        check(EGL14.eglSwapBuffers(display, window)) { "Encoder menolak gambar" }
    }

    override fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
    }

    private companion object {
        const val VERTEX = "attribute vec2 at; varying vec2 uv; void main() { uv = vec2(at.x * 0.5 + 0.5, 0.5 - at.y * 0.5); gl_Position = vec4(at, 0.0, 1.0); }"
        const val FRAGMENT = "precision mediump float; varying vec2 uv; uniform sampler2D page; void main() { gl_FragColor = texture2D(page, uv); }"
    }
}
