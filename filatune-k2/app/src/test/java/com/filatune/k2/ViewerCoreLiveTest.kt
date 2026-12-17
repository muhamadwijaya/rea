package com.filatune.k2

import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.live.Playhead
import com.filatune.k2.ui.viewer.GL
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.Gl
import com.filatune.k2.ui.viewer.LiveView
import com.filatune.k2.ui.viewer.OrbitCamera
import com.filatune.k2.ui.viewer.ViewerCore
import com.filatune.k2.ui.viewer.ViewerFrame
import java.nio.Buffer
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jalur GPU tampilan live tanpa GPU: [ViewerCore] digambar ke GL tiruan yang memeriksa setiap
 * drawArrays tetap di dalam buffer yang diunggah (pointer atribut × stride), program ter-link,
 * dan atribut dimatikan lagi. Juga mengukur waktu CPU per frame di JVM (bukan ukuran GPU ponsel).
 */
class ViewerCoreLiveTest {

    private class CheckingGl : Gl {
        private var next = 1
        val bufferSize = HashMap<Int, Int>()
        private var bound = 0
        private val enabled = HashSet<Int>()
        private class Ptr(val buffer: Int, val size: Int, val type: Int, val stride: Int, val offset: Int)
        private val pointers = HashMap<Int, Ptr>()
        var program = 0
        var draws = 0
        var vertices = 0L
        val errors = ArrayList<String>()

        override fun createShader(type: Int) = next++
        override fun shaderSource(shader: Int, source: String) {}
        override fun compileShader(shader: Int) {}
        override fun shaderCompiled(shader: Int) = true
        override fun shaderInfoLog(shader: Int) = ""
        override fun deleteShader(shader: Int) {}
        override fun createProgram() = next++
        override fun attachShader(program: Int, shader: Int) {}
        override fun bindAttribLocation(program: Int, index: Int, name: String) {}
        override fun linkProgram(program: Int) {}
        override fun programLinked(program: Int) = true
        override fun programInfoLog(program: Int) = ""
        override fun deleteProgram(program: Int) {}
        override fun useProgram(program: Int) { this.program = program }
        override fun uniformLocation(program: Int, name: String) = 1
        override fun uniformMatrix4(location: Int, m: FloatArray) { if (m.size != 16 || m.any { !it.isFinite() }) errors += "mat4 tidak valid" }
        override fun uniformMatrix3(location: Int, m: FloatArray) { if (m.size != 9) errors += "mat3 tidak valid" }
        override fun uniform1f(location: Int, x: Float) {}
        override fun uniform2f(location: Int, x: Float, y: Float) {}
        override fun uniform3f(location: Int, x: Float, y: Float, z: Float) {}
        override fun uniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) {}
        override fun genBuffer() = next++
        override fun deleteBuffer(buffer: Int) { bufferSize.remove(buffer) }
        override fun bindBuffer(target: Int, buffer: Int) { bound = buffer }
        override fun bufferData(target: Int, sizeBytes: Int, data: Buffer, usage: Int) {
            if (bound == 0) errors += "bufferData tanpa buffer"
            if (data.remaining() < sizeBytes) errors += "bufferData $sizeBytes > sisa ${data.remaining()}"
            bufferSize[bound] = sizeBytes
        }
        override fun enableVertexAttribArray(index: Int) { enabled += index }
        override fun disableVertexAttribArray(index: Int) { enabled -= index }
        override fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) {
            pointers[index] = Ptr(bound, size, type, stride, offset)
        }
        override fun drawArrays(mode: Int, first: Int, count: Int) {
            if (count <= 0) { errors += "drawArrays count=$count"; return }
            if (first < 0) errors += "drawArrays first=$first"
            if (program == 0) errors += "drawArrays tanpa program"
            if (0 !in enabled) errors += "drawArrays tanpa atribut posisi"
            for (i in enabled) {
                val p = pointers[i] ?: run { errors += "atribut $i tanpa pointer"; continue }
                val bytes = when (p.type) { GL.FLOAT -> 4; GL.SHORT, GL.UNSIGNED_SHORT -> 2; else -> 1 }
                val need = (first + count - 1).toLong() * p.stride + p.offset + p.size * bytes
                val have = bufferSize[p.buffer] ?: -1
                if (need > have) errors += "drawArrays($first, $count) atribut $i butuh $need byte, buffer ${p.buffer} = $have"
            }
            draws++
            vertices += count
        }
        override fun viewport(x: Int, y: Int, width: Int, height: Int) {}
        override fun clearColor(r: Float, g: Float, b: Float, a: Float) {}
        override fun clear(mask: Int) {}
        override fun enable(cap: Int) {}
        override fun disable(cap: Int) {}
        override fun depthFunc(func: Int) {}
        override fun depthMask(write: Boolean) {}
        override fun blendFunc(src: Int, dst: Int) {}
        override fun lineWidth(width: Float) { if (!(width > 0f)) errors += "lineWidth $width" }
        override fun lineWidthRange() = floatArrayOf(1f, 10f)
        override fun error() = GL.NO_ERROR
    }

    /** [layers] layer × [rings] cincin 120 segmen + travel antar cincin. */
    private fun bigTimeline(layers: Int, rings: Int): GcodeTimeline {
        val sb = StringBuilder(32 * layers * rings * 121)
        sb.append("G90\nM83\nM204 S10000\n")
        for (l in 1..layers) {
            val z = String.format(Locale.US, "%.2f", 0.2 * l)
            sb.append(";LAYER_CHANGE\n;Z:").append(z).append("\nG1 Z").append(z).append(" F600\n")
            for (r in 0 until rings) {
                val rad = 10.0 + r * 0.45
                sb.append("G1 X").append(String.format(Locale.US, "%.3f", 150 + rad)).append(" Y150 F18000\n;TYPE:")
                    .append(if (r == 0) "Outer wall" else "Sparse infill").append('\n')
                for (k in 1..120) {
                    val a = 2 * Math.PI * k / 120
                    sb.append("G1 X").append(String.format(Locale.US, "%.3f", 150 + rad * Math.cos(a)))
                        .append(" Y").append(String.format(Locale.US, "%.3f", 150 + rad * Math.sin(a))).append(" E0.02 F12000\n")
                }
            }
        }
        val b = sb.toString().toByteArray()
        return GcodeTimeline.parse(b.inputStream(), b.size.toLong())
    }

    @Test
    fun liveFramesStayInsideBuffersAndCostLittleCpu() {
        val tl = bigTimeline(layers = 60, rings = 40) // ±300 ribu gerakan
        val geo = Geometry.live(tl)
        val gl = CheckingGl()
        val core = ViewerCore(gl, 2.75f)
        core.onSurfaceCreated()
        core.onSurfaceChanged(1080, 900)
        val playhead = Playhead(tl.duration)
        val cam = OrbitCamera.framing(tl.minX, tl.minY, 0f, tl.maxX, tl.maxY, tl.maxZ, aspect = 1.2f)
        val s = 1_000_000_000L
        // Awal, tengah (termasuk saat travel), akhir; dengan/tanpa sisa model, ikuti layer, tanpa printhead.
        val cases = listOf(
            Triple(0.0, true, false), Triple(tl.duration * 0.37, true, true), Triple(tl.duration * 0.5, false, false),
            Triple(tl.duration * 0.999, true, true), Triple(tl.duration, true, false),
        )
        for ((t, ghost, follow) in cases) {
            playhead.jump(0L, t, 0.0)
            for (head in listOf(true, false)) {
                core.draw(ViewerFrame(cam, live = LiveView(geo, playhead, ghost = ghost, followLayer = follow, animate = true, showHead = head)), s)
            }
        }
        assertTrue(gl.errors.joinToString("\n"), gl.errors.isEmpty())

        // Satu detik animasi 120 Hz di tengah cetak: ukur CPU per frame (tanpa GPU nyata).
        playhead.jump(0L, tl.duration * 0.6, 1.0)
        val frame = ViewerFrame(cam, live = LiveView(geo, playhead, animate = true))
        repeat(240) { core.draw(frame, s + it * s / 120) } // pemanasan JIT
        val draws0 = gl.draws
        val start = System.nanoTime()
        val n = 1200
        for (k in 0 until n) core.draw(frame, 3 * s + k * s / 120)
        val perFrameUs = (System.nanoTime() - start) / 1e3 / n
        val drawsPerFrame = (gl.draws - draws0) / n.toDouble()
        println(String.format(Locale.US, "live: %d gerakan, CPU %.1f µs/frame (JVM), %.1f drawArrays/frame", tl.moveCount, perFrameUs, drawsPerFrame))
        assertTrue(gl.errors.joinToString("\n"), gl.errors.isEmpty())
        // Biaya CPU tidak bergantung jumlah gerakan: jauh di bawah anggaran 8,3 ms (120 Hz).
        assertTrue("CPU per frame $perFrameUs µs", perFrameUs < 2_000)
        assertTrue("panggilan gambar per frame $drawsPerFrame", drawsPerFrame < 40)
        assertEquals(tl.moveCount * 2 * Geometry.PATH_STRIDE, gl.bufferSize.values.max())
    }

    @Test
    fun colouredModelDrawsInsideItsBufferAndLeavesNoAttributeEnabled() {
        val gl = CheckingGl()
        val core = ViewerCore(gl, 2f)
        core.onSurfaceCreated()
        core.onSurfaceChanged(800, 600)
        val g = Geometry.mesh(com.filatune.k2.backend.slicer.SampleModels.twoColorCube())
        val cam = OrbitCamera.framing(-10f, -10f, 0f, 10f, 10f, 20f, aspect = 1.3f)
        // Semua warna, sorot tiap warna, lalu tampilan biasa (atribut warna tidak boleh tertinggal aktif).
        for (hl in listOf(-1, 0, 1)) core.draw(ViewerFrame(cam, mesh = g, meshColors = true, highlight = hl), 0L)
        core.draw(ViewerFrame(cam, mesh = g, meshFits = false, meshColors = true), 0L)
        core.draw(ViewerFrame(cam, mesh = g), 0L)
        assertTrue(gl.errors.joinToString("\n"), gl.errors.isEmpty())
        assertTrue(gl.draws >= 5)
    }
}
