package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.slicer.Feature
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Satu keadaan gambar; dibuat di thread UI, dibaca di thread GL (tidak diubah setelah dibuat). */
class ViewerFrame(
    val camera: OrbitCamera,
    val mesh: MeshGeometry? = null,
    /** Skala pengguna (1 = 100 %). */
    val meshScale: Float = 1f,
    val meshRotationDeg: Float = 0f,
    val meshFits: Boolean = true,
    val showOverhang: Boolean = true,
    val paths: ToolpathGeometry? = null,
    val layer: Int = 0,
    val hidden: Set<Feature> = emptySet(),
    /** Saat disentuh/berputar: jalur besar digambar lebih ringan agar tetap mulus. */
    val interacting: Boolean = false,
)

/** Warna RGBA 0..1. */
class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f) {
    companion object {
        fun of(argb: Long) = Rgba(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
            ((argb shr 24) and 0xFF) / 255f,
        )
    }
}

object ViewerColors {
    val background = Rgba.of(0xFF0B0F14)
    val plate = Rgba(0.105f, 0.135f, 0.175f, 0.88f)
    val gridMinor = Rgba(0.20f, 0.25f, 0.31f, 1f)
    val gridMajor = Rgba(0.30f, 0.37f, 0.45f, 1f)
    val frame = Rgba(0.42f, 0.50f, 0.60f, 1f)
    val front = Rgba.of(0xFFFBBF24)
    val volume = Rgba(0.30f, 0.37f, 0.45f, 0.35f)
    val model = Rgba.of(0xFF22D3EE)
    val modelTooBig = Rgba.of(0xFFF87171)
    val overhang = Rgba.of(0xFFFB923C)

    /** Warna fitur, sama dengan legenda di layar. */
    fun feature(f: Feature): Rgba = Rgba.of(
        when (f) {
            Feature.SKIRT, Feature.BRIM -> 0xFF2DD4BF
            Feature.OUTER_WALL -> 0xFFFF9F1C
            Feature.INNER_WALL -> 0xFFFDE68A
            Feature.OVERHANG_WALL -> 0xFF60A5FA
            Feature.SPARSE -> 0xFFE11D48
            Feature.SOLID -> 0xFFA855F7
            Feature.TOP -> 0xFFF87171
            Feature.BOTTOM -> 0xFF4ADE80
            Feature.BRIDGE -> 0xFF38BDF8
            Feature.SUPPORT -> 0xFF34D399
            Feature.SUPPORT_INTERFACE -> 0xFF059669
            Feature.IRONING -> 0xFFF9A8D4
        },
    )

    /** Fitur yang tetap digambar saat interaksi pada jalur yang sangat besar. */
    val silhouette = setOf(Feature.OUTER_WALL, Feature.OVERHANG_WALL, Feature.SUPPORT, Feature.SKIRT, Feature.BRIM)
}

object Shaders {
    const val MESH_VS = """
attribute vec3 a_pos;
attribute vec3 a_nrm;
uniform mat4 u_mvp;
uniform mat4 u_model;
uniform vec2 u_rot;
varying vec3 v_n;
varying vec3 v_w;
void main() {
    vec4 w = u_model * vec4(a_pos, 1.0);
    v_w = w.xyz;
    v_n = vec3(u_rot.x * a_nrm.x - u_rot.y * a_nrm.y, u_rot.y * a_nrm.x + u_rot.x * a_nrm.y, a_nrm.z);
    gl_Position = u_mvp * vec4(a_pos, 1.0);
}
"""

    const val MESH_FS = """
precision mediump float;
uniform vec3 u_color;
uniform vec3 u_ohColor;
uniform vec3 u_light;
uniform vec3 u_eye;
uniform float u_overhang;
varying vec3 v_n;
varying vec3 v_w;
void main() {
    vec3 n0 = normalize(v_n);
    vec3 v = normalize(u_eye - v_w);
    vec3 n = dot(n0, v) < 0.0 ? -n0 : n0;
    float diff = max(dot(n, u_light), 0.0);
    float fill = max(dot(n, normalize(vec3(-u_light.x, -u_light.y, 0.35))), 0.0) * 0.25;
    vec3 h = normalize(u_light + v);
    float spec = pow(max(dot(n, h), 0.0), 40.0) * 0.30;
    vec3 base = u_color;
    float amb = 0.22;
    if (u_overhang > 0.5 && n0.z < -0.7071 && v_w.z > 0.25) {
        base = u_ohColor;
        amb = 0.55;
    }
    gl_FragColor = vec4(base * (amb + 0.70 * diff + fill) + vec3(spec), 1.0);
}
"""

    const val PATH_VS = """
attribute vec4 a_pos;
uniform mat4 u_mvp;
uniform vec2 u_zRange;
uniform vec3 u_light;
varying float v_shade;
void main() {
    gl_Position = u_mvp * vec4(a_pos.xyz, 1.0);
    float a = a_pos.w * 9.58766e-5;
    float dl = cos(a) * u_light.x + sin(a) * u_light.y;
    float lit = sqrt(max(1.0 - dl * dl, 0.0));
    float h = clamp((a_pos.z - u_zRange.x) / max(u_zRange.y - u_zRange.x, 1.0), 0.0, 1.0);
    v_shade = (0.30 + 0.70 * lit) * (0.62 + 0.38 * h);
}
"""

    const val PATH_FS = """
precision mediump float;
uniform vec4 u_color;
varying float v_shade;
void main() {
    gl_FragColor = vec4(u_color.rgb * v_shade, u_color.a);
}
"""

    const val FLAT_VS = """
attribute vec3 a_pos;
uniform mat4 u_mvp;
void main() {
    gl_Position = u_mvp * vec4(a_pos, 1.0);
}
"""

    const val FLAT_FS = """
precision mediump float;
uniform vec4 u_color;
void main() {
    gl_FragColor = u_color;
}
"""
}

class GlException(message: String) : RuntimeException(message)

/** Pencahayaan bersama renderer GPU & perangkat lunak. */
object Lighting {
    /** Lampu utama mengikuti kamera (dari kiri-atas pengamat) agar sisi yang dilihat selalu terang. */
    fun light(cam: OrbitCamera): FloatArray {
        val e = cam.eye()
        var x = e[0] - cam.tx; var y = e[1] - cam.ty; var z = e[2] - cam.tz
        val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
        x /= l; y /= l; z /= l
        val a = Math.toRadians(cam.azimuth.toDouble())
        val rx = -kotlin.math.sin(a).toFloat(); val ry = kotlin.math.cos(a).toFloat()
        x -= rx * 0.45f; y -= ry * 0.45f; z += 0.55f
        val m = sqrt(x * x + y * y + z * z)
        return floatArrayOf(x / m, y / m, z / m)
    }

    /**
     * Sama dengan MESH_FS untuk normal [nx],[ny],[nz] di titik dunia [px],[py],[pz].
     * Hasil di [out]: (pengali warna dasar, kilap putih, 1 bila overhang).
     */
    fun meshShade(nx: Float, ny: Float, nz: Float, px: Float, py: Float, pz: Float, eye: FloatArray, light: FloatArray, overhang: Boolean, out: FloatArray) {
        var vx = eye[0] - px; var vy = eye[1] - py; var vz = eye[2] - pz
        val vl = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-6f); vx /= vl; vy /= vl; vz /= vl
        val flip = nx * vx + ny * vy + nz * vz < 0f
        val mx = if (flip) -nx else nx; val my = if (flip) -ny else ny; val mz = if (flip) -nz else nz
        val diff = max(mx * light[0] + my * light[1] + mz * light[2], 0f)
        var fx = -light[0]; var fy = -light[1]; var fz = 0.35f
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        val fill = max(mx * fx + my * fy + mz * fz, 0f) * 0.25f
        var hx = light[0] + vx; var hy = light[1] + vy; var hz = light[2] + vz
        val hl = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-6f); hx /= hl; hy /= hl; hz /= hl
        val spec = Math.pow(max(mx * hx + my * hy + mz * hz, 0f).toDouble(), 40.0).toFloat() * 0.30f
        val oh = overhang && nz < -0.7071f && pz > 0.25f
        out[0] = (if (oh) 0.55f else 0.22f) + 0.70f * diff + fill
        out[1] = spec
        out[2] = if (oh) 1f else 0f
    }

    /** Sama dengan PATH_VS: bayangan garis dari sudut segmen & posisi tinggi (0..1). */
    fun pathShade(angle: Float, light: FloatArray, heightT: Float): Float {
        val dl = kotlin.math.cos(angle) * light[0] + kotlin.math.sin(angle) * light[1]
        val lit = sqrt(max(1f - dl * dl, 0f))
        return (0.30f + 0.70f * lit) * (0.62f + 0.38f * heightT.coerceIn(0f, 1f))
    }
}

/**
 * Inti renderer: kompilasi shader, unggah buffer, dan gambar [ViewerFrame].
 * Semua metode dipanggil dari satu thread GL. Data CPU disimpan di geometri sehingga
 * konteks yang hilang (aplikasi ke latar) cukup diunggah ulang.
 */
class ViewerCore(private val gl: Gl, private val density: Float = 1f) {
    private class Program(val id: Int, private val gl: Gl) {
        private val cache = HashMap<String, Int>()
        fun u(name: String) = cache.getOrPut(name) { gl.uniformLocation(id, name) }
    }

    private var mesh: Program? = null
    private var path: Program? = null
    private var flat: Program? = null
    private var width = 1
    private var height = 1
    private var lineMax = 1f

    private var bedLines = 0
    private var bedPlate = 0
    private var meshBuf = 0
    private var meshSrc: MeshGeometry? = null
    private val pathBufs = HashMap<Feature, Int>()
    private var pathSrc: ToolpathGeometry? = null

    /** Konteks baru: semua handle lama tidak berlaku lagi (tanpa dihapus). */
    fun onSurfaceCreated() {
        meshSrc = null; meshBuf = 0
        pathSrc = null; pathBufs.clear()
        bedLines = 0; bedPlate = 0
        mesh = program(Shaders.MESH_VS, Shaders.MESH_FS, "a_pos", "a_nrm")
        path = program(Shaders.PATH_VS, Shaders.PATH_FS, "a_pos")
        flat = program(Shaders.FLAT_VS, Shaders.FLAT_FS, "a_pos")
        lineMax = gl.lineWidthRange().getOrElse(1) { 1f }.coerceAtLeast(1f)
    }

    fun onSurfaceChanged(w: Int, h: Int) {
        width = max(w, 1); height = max(h, 1)
        gl.viewport(0, 0, width, height)
    }

    fun draw(frame: ViewerFrame?) {
        val bg = ViewerColors.background
        gl.clearColor(bg.r, bg.g, bg.b, 1f)
        gl.depthMask(true)
        gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)
        if (frame == null) return
        val aspect = width.toFloat() / height
        val cam = frame.camera
        val vp = cam.viewProjection(aspect)
        val eye = cam.eye()
        val light = Lighting.light(cam)
        gl.enable(GL.DEPTH_TEST)
        gl.depthFunc(GL.LEQUAL)
        gl.disable(GL.BLEND)

        frame.mesh?.let { drawMesh(frame, it, vp, eye, light) }
        frame.paths?.let { drawPaths(frame, it, vp, light) }
        drawBed(vp, fromBelow = eye[2] < 0f)
        gl.disable(GL.BLEND)
        gl.depthMask(true)
    }

    private fun drawMesh(frame: ViewerFrame, g: MeshGeometry, vp: FloatArray, eye: FloatArray, light: FloatArray) {
        val p = mesh ?: return
        if (meshSrc !== g) {
            if (meshBuf != 0) gl.deleteBuffer(meshBuf)
            meshBuf = gl.genBuffer()
            gl.bindBuffer(GL.ARRAY_BUFFER, meshBuf)
            gl.bufferData(GL.ARRAY_BUFFER, g.vertexCount * Geometry.MESH_STRIDE, g.data.duplicate(), GL.STATIC_DRAW)
            checkUpload()
            meshSrc = g
        }
        val model = modelMatrix(frame, g)
        val mvp = Mat4.mul(vp, model)
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), mvp)
        gl.uniformMatrix4(p.u("u_model"), model)
        val a = Math.toRadians(frame.meshRotationDeg.toDouble())
        gl.uniform2f(p.u("u_rot"), kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
        val c = if (frame.meshFits) ViewerColors.model else ViewerColors.modelTooBig
        gl.uniform3f(p.u("u_color"), c.r, c.g, c.b)
        val oh = ViewerColors.overhang
        gl.uniform3f(p.u("u_ohColor"), oh.r, oh.g, oh.b)
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        gl.uniform3f(p.u("u_eye"), eye[0], eye[1], eye[2])
        gl.uniform1f(p.u("u_overhang"), if (frame.showOverhang) 1f else 0f)
        gl.bindBuffer(GL.ARRAY_BUFFER, meshBuf)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(0, 3, GL.SHORT, false, Geometry.MESH_STRIDE, 0)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(1, 3, GL.BYTE, true, Geometry.MESH_STRIDE, 8)
        gl.drawArrays(GL.TRIANGLES, 0, g.vertexCount)
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(0)
    }

    private fun drawPaths(frame: ViewerFrame, g: ToolpathGeometry, vp: FloatArray, light: FloatArray) {
        val p = path ?: return
        if (pathSrc !== g) {
            pathBufs.values.forEach { gl.deleteBuffer(it) }
            pathBufs.clear()
            for (f in g.features) {
                val id = gl.genBuffer()
                gl.bindBuffer(GL.ARRAY_BUFFER, id)
                gl.bufferData(GL.ARRAY_BUFFER, f.vertexCount * Geometry.PATH_STRIDE, f.data.duplicate(), GL.STATIC_DRAW)
                pathBufs[f.feature] = id
            }
            checkUpload()
            pathSrc = g
        }
        if (g.layerCount == 0) return
        val layer = frame.layer.coerceIn(0, g.layerCount - 1)
        val mvp = Mat4.mul(vp, g.dequant)
        val pxPerMm = height / (2f * frame.camera.distance * tan(Math.toRadians(frame.camera.fovY / 2.0)).toFloat())
        val hi = min(lineMax, 18f * density)
        val base = (0.42f * pxPerMm).coerceIn(min(max(1f, 0.75f * density), hi), hi)
        val current = min(lineMax, base * 1.25f + density)
        val lite = frame.interacting && g.totalVertices > LOD_VERTICES
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), mvp)
        gl.uniform2f(p.u("u_zRange"), g.quantZ(g.layerZ[0]), g.quantZ(g.layerZ[layer]))
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        gl.enableVertexAttribArray(0)
        for (f in g.features) {
            if (f.feature in frame.hidden) continue
            val id = pathBufs[f.feature] ?: continue
            gl.bindBuffer(GL.ARRAY_BUFFER, id)
            gl.vertexAttribPointer(0, 4, GL.SHORT, false, Geometry.PATH_STRIDE, 0)
            val c = ViewerColors.feature(f.feature)
            val below = f.endOf(layer - 1)
            if (below > 0 && (!lite || f.feature in ViewerColors.silhouette)) {
                gl.uniform4f(p.u("u_color"), c.r * 0.92f, c.g * 0.92f, c.b * 0.92f, 1f)
                gl.lineWidth(base)
                gl.drawArrays(GL.LINES, 0, below)
            }
            val end = f.endOf(layer)
            if (end > below) {
                gl.uniform4f(p.u("u_color"), min(1f, c.r * 1.12f + 0.05f), min(1f, c.g * 1.12f + 0.05f), min(1f, c.b * 1.12f + 0.05f), 1f)
                gl.lineWidth(current)
                gl.drawArrays(GL.LINES, below, end - below)
            }
        }
        gl.disableVertexAttribArray(0)
    }

    private fun drawBed(vp: FloatArray, fromBelow: Boolean) {
        val p = flat ?: return
        val bed = Geometry.bed
        if (bedLines == 0) {
            bedLines = gl.genBuffer()
            gl.bindBuffer(GL.ARRAY_BUFFER, bedLines)
            gl.bufferData(GL.ARRAY_BUFFER, bed.lines.limit(), bed.lines.duplicate(), GL.STATIC_DRAW)
            bedPlate = gl.genBuffer()
            gl.bindBuffer(GL.ARRAY_BUFFER, bedPlate)
            gl.bufferData(GL.ARRAY_BUFFER, bed.plate.limit(), bed.plate.duplicate(), GL.STATIC_DRAW)
        }
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), vp)
        gl.enableVertexAttribArray(0)
        gl.depthMask(false)
        gl.enable(GL.BLEND)
        gl.blendFunc(GL.SRC_ALPHA, GL.ONE_MINUS_SRC_ALPHA)
        // Plat transparan: model tetap terlihat dari bawah.
        gl.bindBuffer(GL.ARRAY_BUFFER, bedPlate)
        gl.vertexAttribPointer(0, 3, GL.FLOAT, false, 12, 0)
        val plate = ViewerColors.plate
        gl.uniform4f(p.u("u_color"), plate.r, plate.g, plate.b, if (fromBelow) 0.30f else plate.a)
        gl.drawArrays(GL.TRIANGLES, 0, bed.plateCount)
        gl.bindBuffer(GL.ARRAY_BUFFER, bedLines)
        gl.vertexAttribPointer(0, 3, GL.FLOAT, false, 12, 0)
        val w = max(1f, density * 0.75f).coerceAtMost(lineMax)
        gl.lineWidth(w)
        color(p, ViewerColors.gridMinor); gl.drawArrays(GL.LINES, bed.minorFirst, bed.minorCount)
        color(p, ViewerColors.gridMajor); gl.drawArrays(GL.LINES, bed.majorFirst, bed.majorCount)
        color(p, ViewerColors.volume); gl.drawArrays(GL.LINES, bed.volumeFirst, bed.volumeCount)
        gl.lineWidth(min(lineMax, w * 1.6f))
        color(p, ViewerColors.frame); gl.drawArrays(GL.LINES, bed.frameFirst, bed.frameCount)
        color(p, ViewerColors.front); gl.drawArrays(GL.LINES, bed.frontFirst, bed.frontCount)
        gl.disableVertexAttribArray(0)
    }

    /** GL_OUT_OF_MEMORY saat unggah → biarkan UI beralih ke renderer cadangan. */
    private fun checkUpload() {
        var e = gl.error()
        var guard = 0
        while (e != GL.NO_ERROR && guard++ < 8) {
            if (e == GL.OUT_OF_MEMORY) throw GlException("Memori GPU tidak cukup untuk model ini")
            e = gl.error()
        }
    }

    private fun color(p: Program, c: Rgba) = gl.uniform4f(p.u("u_color"), c.r, c.g, c.b, c.a)

    private fun program(vs: String, fs: String, vararg attribs: String): Program {
        val v = shader(GL.VERTEX_SHADER, vs)
        val f = shader(GL.FRAGMENT_SHADER, fs)
        val id = gl.createProgram()
        gl.attachShader(id, v)
        gl.attachShader(id, f)
        attribs.forEachIndexed { i, a -> gl.bindAttribLocation(id, i, a) }
        gl.linkProgram(id)
        gl.deleteShader(v)
        gl.deleteShader(f)
        if (!gl.programLinked(id)) {
            val log = gl.programInfoLog(id)
            gl.deleteProgram(id)
            throw GlException("Link shader gagal: $log")
        }
        return Program(id, gl)
    }

    private fun shader(type: Int, src: String): Int {
        val s = gl.createShader(type)
        gl.shaderSource(s, src)
        gl.compileShader(s)
        if (!gl.shaderCompiled(s)) {
            val log = gl.shaderInfoLog(s)
            gl.deleteShader(s)
            throw GlException("Kompilasi shader gagal: $log")
        }
        return s
    }

    companion object {
        /** Di atas jumlah vertex ini, saat interaksi hanya siluet + layer aktif yang digambar. */
        const val LOD_VERTICES = 2_500_000

        /** Matriks model mesh: dequant → skala → putar Z → tengah plat. */
        fun modelMatrix(frame: ViewerFrame, g: MeshGeometry): FloatArray {
            val place = Mat4.translation(com.filatune.k2.backend.model.K2Pro.BUILD_X / 2f, com.filatune.k2.backend.model.K2Pro.BUILD_Y / 2f, 0f)
            return Mat4.mul(Mat4.mul(Mat4.mul(place, Mat4.rotationZ(frame.meshRotationDeg)), Mat4.scaling(frame.meshScale)), g.dequant)
        }
    }
}
