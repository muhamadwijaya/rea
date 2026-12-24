package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.live.LiveCursor
import com.filatune.k2.backend.live.Playhead
import com.filatune.k2.backend.slicer.Feature
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Satu keadaan gambar; dibuat di thread UI, dibaca di thread GL (tidak diubah setelah dibuat). */
class ViewerFrame(
    val camera: OrbitCamera,
    val mesh: MeshGeometry? = null,
    /** Putar, skala & letak mesh di plat (sama dengan yang dipotong slicer). */
    val placement: MeshPlacement = MeshPlacement.DEFAULT,
    /** Salinan tambahan model di plat (duplikat), digambar dengan mesh yang sama. */
    val copies: List<MeshPlacement> = emptyList(),
    val meshFits: Boolean = true,
    /** Warna model (warna filamen pilihan); null = warna bawaan. */
    val modelColor: Rgba? = null,
    val showOverhang: Boolean = true,
    /** Tampilkan warna asli model per bagian (bila mesh punya palet). */
    val meshColors: Boolean = false,
    /** Indeks warna model yang disorot; bagian lain diredupkan. -1 = tanpa sorotan. */
    val highlight: Int = -1,
    val paths: ToolpathGeometry? = null,
    val layer: Int = 0,
    val hidden: Set<Feature> = emptySet(),
    /** Warna jalur menurut filamen (indeks alat) menggantikan warna fitur; null = warna fitur. */
    val toolColors: List<Rgba>? = null,
    /** Saat disentuh/berputar: jalur besar digambar lebih ringan agar tetap mulus. */
    val interacting: Boolean = false,
    /** Cetak live / simulasi: jalur sampai posisi playhead + printhead (menggantikan [paths]). */
    val live: LiveView? = null,
    /** Slicing sedang berjalan: kontur & jalur yang sudah jadi, bertambah realtime. */
    val build: BuildView? = null,
)

/**
 * Tampilan cetak live. Posisi dihitung renderer tiap frame dari [playhead] (tanpa rekomposisi),
 * jadi printhead bergerak semulus refresh rate layar.
 */
class LiveView(
    val geometry: LiveGeometry,
    val playhead: Playhead,
    /** Bagian yang belum dicetak digambar samar. */
    val ghost: Boolean = true,
    /** Kamera mengikuti tinggi layer yang sedang dicetak. */
    val followLayer: Boolean = false,
    /** true = gambar terus-menerus (printer mencetak / simulasi berjalan). */
    val animate: Boolean = false,
    val showHead: Boolean = true,
    /** Warna jalur per filamen (indeks alat dari `T<n>`) menggantikan warna fitur; null = warna fitur. */
    val toolColors: List<Rgba>? = null,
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
    val ruler = Rgba(0.62f, 0.70f, 0.80f, 0.9f)
    /** Watermark SHARX di pegangan plat (transparan). */
    val logoGreen = Rgba(0.596f, 0.976f, 0.165f, 0.55f)
    val logoWhite = Rgba(1f, 1f, 1f, 0.42f)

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
            Feature.PRIME_TOWER -> 0xFF94A3B8
        },
    )

    /** Warna kelompok jalur: warna filamen bila [ViewerFrame.toolColors] diisi, selain itu warna fitur. */
    fun path(frame: ViewerFrame, f: FeatureLines): Rgba = frame.toolColors?.getOrNull(f.tool) ?: feature(f.feature)

    /** "#RRGGBB" → warna; abu-abu bila tidak terbaca. */
    fun hex(s: String): Rgba = com.filatune.k2.backend.slicer.MeshColors.parseHex(s)?.let { Rgba.of(it.toLong() and 0xFFFFFFFFL) } ?: Rgba(0.6f, 0.6f, 0.6f)

    /** Fitur yang tetap digambar saat interaksi pada jalur yang sangat besar. */
    val silhouette = setOf(Feature.OUTER_WALL, Feature.OVERHANG_WALL, Feature.SUPPORT, Feature.SKIRT, Feature.BRIM)

    val ghost = Rgba(0.62f, 0.70f, 0.80f, 0.16f)
    val gantry = Rgba(0.55f, 0.62f, 0.72f, 0.85f)
}

object Shaders {
    /** Jumlah warna model yang bisa digambar per mesh (= palet maksimum). */
    const val PALETTE_SIZE = com.filatune.k2.backend.slicer.MeshColors.MAX_COLORS

    const val MESH_VS = """
attribute vec3 a_pos;
attribute vec3 a_nrm;
attribute float a_mat;
uniform mat4 u_mvp;
uniform mat4 u_model;
uniform mat3 u_nrm;
uniform vec3 u_palette[$PALETTE_SIZE];
uniform float u_colored;
uniform float u_selected;
varying vec3 v_n;
varying vec3 v_w;
varying vec3 v_base;
varying float v_dim;
varying float v_col;
void main() {
    vec4 w = u_model * vec4(a_pos, 1.0);
    v_w = w.xyz;
    v_n = u_nrm * a_nrm;
    v_base = vec3(0.0);
    v_dim = 0.0;
    v_col = u_colored;
    if (u_colored > 0.5) {
        v_base = u_palette[int(min(a_mat, ${PALETTE_SIZE - 1}.0) + 0.5)];
        if (u_selected > -0.5 && abs(a_mat - u_selected) > 0.5) v_dim = 1.0;
    }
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
varying vec3 v_base;
varying float v_dim;
varying float v_col;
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
    if (v_col > 0.5) {
        base = v_base;
        amb = 0.30;
        if (v_dim > 0.5) {
            base = mix(v_base, vec3(0.26, 0.29, 0.33), 0.80);
            spec *= 0.3;
        }
    } else if (u_overhang > 0.5 && n0.z < -0.7071 && v_w.z > 0.25) {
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

    /**
     * Jalur live: meta = jenis × 4096 + filamen × 256 + arah ([Geometry.liveMeta]). Jenis 15 (travel) dibuang
     * dengan memindah vertex ke luar layar. [u_byTool] = warnai menurut filamen ([u_tools]) alih-alih jenis jalur.
     * Layer yang sedang dicetak (z ≥ u_layerZ) lebih terang; [u_ghost] = gambar sisa model samar.
     */
    const val LIVE_VS = """
attribute vec3 a_pos;
attribute float a_meta;
uniform mat4 u_mvp;
uniform vec3 u_light;
uniform vec2 u_zRange;
uniform float u_layerZ;
uniform float u_ghost;
uniform vec4 u_ghostColor;
uniform vec3 u_colors[14];
uniform vec3 u_tools[16];
uniform float u_byTool;
varying vec4 v_color;
void main() {
    float kind = floor(a_meta / 4096.0 + 0.0001);
    float rest = a_meta - kind * 4096.0;
    float tool = floor(rest / 256.0 + 0.0001);
    if (kind > 13.5) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        v_color = vec4(0.0);
        return;
    }
    gl_Position = u_mvp * vec4(a_pos, 1.0);
    float a = (rest - tool * 256.0 + 0.5) * (6.2831853 / 256.0) - 3.1415927;
    float dl = cos(a) * u_light.x + sin(a) * u_light.y;
    float lit = sqrt(max(1.0 - dl * dl, 0.0));
    if (u_ghost > 0.5) {
        v_color = vec4(u_ghostColor.rgb * (0.55 + 0.45 * lit), u_ghostColor.a);
    } else {
        float h = clamp((a_pos.z - u_zRange.x) / max(u_zRange.y - u_zRange.x, 1.0), 0.0, 1.0);
        float shade = (0.30 + 0.70 * lit) * (0.62 + 0.38 * h);
        vec3 c = u_byTool > 0.5 ? u_tools[int(tool)] : u_colors[int(kind)];
        if (a_pos.z >= u_layerZ) {
            v_color = vec4(min(c * shade * 1.12 + vec3(0.05), vec3(1.0)), 1.0);
        } else {
            v_color = vec4(c * shade * 0.92, 1.0);
        }
    }
}
"""

    const val LIVE_FS = """
precision mediump float;
varying vec4 v_color;
void main() {
    gl_FragColor = v_color;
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
    private var bedDecal = 0
    private var meshBuf = 0
    private var meshSrc: MeshGeometry? = null
    /** Buffer GPU per kelompok jalur, urutan sama dengan [ToolpathGeometry.features]. */
    private val pathBufs = ArrayList<Int>()
    private var pathSrc: ToolpathGeometry? = null

    private var live: Program? = null
    private var liveBuf = 0
    private var liveSrc: LiveGeometry? = null
    private var dynBuf = 0
    private var gantryBuf = 0
    /** Buffer GPU build realtime: satu per potongan, beserta jumlah vertex yang sudah diunggah. */
    private class Uploaded(val ids: ArrayList<Int> = ArrayList(), val counts: ArrayList<Int> = ArrayList())
    private var buildSrc: BuildGeometry? = null
    private val buildOutlines = Uploaded()
    private val buildPaths = Uploaded()
    private val headBufs = IntArray(Geometry.printhead.size)
    private val cursor = LiveCursor()
    private var followZ = Float.NaN
    private var lastNanos = 0L
    /** Buffer kecil yang ditulis ulang tiap frame (tanpa alokasi). */
    private val dyn = ByteBuffer.allocateDirect(2 * Geometry.PATH_STRIDE).order(ByteOrder.nativeOrder())
    private val gantry = ByteBuffer.allocateDirect(GANTRY_VERTICES * 12).order(ByteOrder.nativeOrder())
    private val identity3 = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    /** Konteks baru: semua handle lama tidak berlaku lagi (tanpa dihapus). */
    fun onSurfaceCreated() {
        meshSrc = null; meshBuf = 0
        pathSrc = null; pathBufs.clear()
        liveSrc = null; liveBuf = 0; dynBuf = 0; gantryBuf = 0
        buildSrc = null
        for (u in listOf(buildOutlines, buildPaths)) { u.ids.clear(); u.counts.clear() }
        headBufs.fill(0)
        bedLines = 0; bedPlate = 0; bedDecal = 0
        mesh = program(Shaders.MESH_VS, Shaders.MESH_FS, "a_pos", "a_nrm", "a_mat")
        path = program(Shaders.PATH_VS, Shaders.PATH_FS, "a_pos")
        flat = program(Shaders.FLAT_VS, Shaders.FLAT_FS, "a_pos")
        live = program(Shaders.LIVE_VS, Shaders.LIVE_FS, "a_pos", "a_meta").also { p ->
            // Warna fitur cukup diatur sekali per program.
            gl.useProgram(p.id)
            for (f in Feature.entries) {
                val c = ViewerColors.feature(f)
                gl.uniform3f(p.u("u_colors[${f.ordinal}]"), c.r, c.g, c.b)
            }
        }
        lineMax = gl.lineWidthRange().getOrElse(1) { 1f }.coerceAtLeast(1f)
    }

    fun onSurfaceChanged(w: Int, h: Int) {
        width = max(w, 1); height = max(h, 1)
        gl.viewport(0, 0, width, height)
    }

    /** Gambar [frame] untuk waktu [nanos] (System.nanoTime): posisi live dihitung di sini, per frame. */
    fun draw(frame: ViewerFrame?, nanos: Long = System.nanoTime()) {
        val bg = ViewerColors.background
        gl.clearColor(bg.r, bg.g, bg.b, 1f)
        gl.depthMask(true)
        gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)
        if (frame == null) return
        val aspect = width.toFloat() / height
        val lv = frame.live
        val cam = if (lv != null) liveCamera(frame.camera, lv, nanos) else frame.camera
        val vp = cam.viewProjection(aspect)
        val eye = cam.eye()
        val light = Lighting.light(cam)
        gl.enable(GL.DEPTH_TEST)
        gl.depthFunc(GL.LEQUAL)
        gl.disable(GL.BLEND)

        frame.mesh?.let { drawMesh(frame, it, vp, eye, light) }
        frame.paths?.let { drawPaths(frame, it, vp, light) }
        if (lv != null) drawLive(lv, cam, vp, eye, light)
        frame.build?.let { drawBuild(it, cam, vp, eye, light) } ?: releaseBuild()
        drawBed(vp, fromBelow = eye[2] < 0f)
        gl.disable(GL.BLEND)
        gl.depthMask(true)
    }

    /** Hitung posisi playhead untuk frame ini; kamera ikut tinggi layer bila diminta (dihaluskan). */
    private fun liveCamera(cam: OrbitCamera, lv: LiveView, nanos: Long): OrbitCamera {
        cursor.update(lv.geometry.timeline, lv.playhead, nanos)
        val dt = ((nanos - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = nanos
        if (!lv.followLayer) { followZ = Float.NaN; return cam }
        val target = cursor.head[2]
        followZ = if (followZ.isNaN()) target else followZ + (target - followZ) * (1f - exp(-dt / 0.5f))
        return cam.copy(tz = followZ)
    }

    private fun drawLive(lv: LiveView, cam: OrbitCamera, vp: FloatArray, eye: FloatArray, light: FloatArray) {
        val p = live ?: return
        val g = lv.geometry
        val tl = g.timeline
        if (liveSrc !== g) {
            if (liveBuf != 0) gl.deleteBuffer(liveBuf)
            liveBuf = gl.genBuffer()
            gl.bindBuffer(GL.ARRAY_BUFFER, liveBuf)
            gl.bufferData(GL.ARRAY_BUFFER, g.vertexCount * Geometry.PATH_STRIDE, g.data.duplicate(), GL.STATIC_DRAW)
            checkUpload()
            liveSrc = g
        }
        if (dynBuf == 0) dynBuf = gl.genBuffer()
        val i = cursor.move
        val head = cursor.head
        val mvp = Mat4.mul(vp, g.dequant)
        val pxPerMm = height / (2f * cam.distance * tan(Math.toRadians(cam.fovY / 2.0)).toFloat())
        val hi = min(lineMax, 18f * density)
        val base = (0.42f * pxPerMm).coerceIn(min(max(1f, 0.75f * density), hi), hi)
        val current = min(lineMax, base * 1.25f + density)
        // Layer aktif: semua jalur di atas titik tengah antara layer ini dan layer sebelumnya.
        val l = tl.layerOf(i)
        val layerQ = if (l < 0) Float.MAX_VALUE else {
            val prev = if (l > 0) tl.layerZ[l - 1] else 0f
            g.quantZ((tl.layerZ[l] + prev) / 2f)
        }
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), mvp)
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        gl.uniform2f(p.u("u_zRange"), g.quantZ(0f), g.quantZ(max(head[2], 0.2f)))
        gl.uniform1f(p.u("u_layerZ"), layerQ)
        gl.uniform1f(p.u("u_ghost"), 0f)
        val gc = ViewerColors.ghost
        gl.uniform4f(p.u("u_ghostColor"), gc.r, gc.g, gc.b, gc.a)
        toolUniforms(p, lv.toolColors)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        // 1) Semua gerakan sebelum gerakan aktif: satu panggilan gambar.
        if (i > 0) {
            bindLive(liveBuf)
            gl.lineWidth(base)
            gl.drawArrays(GL.LINES, 0, 2 * i)
        }
        // 2) Gerakan aktif sampai ujung nozzle (garis baru keluar dari nozzle).
        if (tl.isExtrusion(i) && cursor.fraction > 0f) {
            val meta = g.meta(i)
            (dyn as java.nio.Buffer).clear()
            dyn.putShort(q(g.quantX(tl.x(i)))).putShort(q(g.quantY(tl.y(i)))).putShort(q(g.quantZ(tl.z(i)))).putShort(meta)
            dyn.putShort(q(g.quantX(head[0]))).putShort(q(g.quantY(head[1]))).putShort(q(g.quantZ(head[2]))).putShort(meta)
            (dyn as java.nio.Buffer).flip()
            gl.bindBuffer(GL.ARRAY_BUFFER, dynBuf)
            gl.bufferData(GL.ARRAY_BUFFER, 2 * Geometry.PATH_STRIDE, dyn, GL.DYNAMIC_DRAW)
            gl.vertexAttribPointer(0, 3, GL.SHORT, false, Geometry.PATH_STRIDE, 0)
            gl.vertexAttribPointer(1, 1, GL.UNSIGNED_SHORT, false, Geometry.PATH_STRIDE, 6)
            gl.lineWidth(current)
            gl.drawArrays(GL.LINES, 0, 2)
        }
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(0)
        // 3) Printhead di ujung nozzle.
        if (lv.showHead) drawHead(head, vp, eye, light)
        // 4) Sisa model (belum dicetak) samar di belakang.
        val rest = 2 * (i + 1)
        if (lv.ghost && rest < g.vertexCount) {
            gl.useProgram(p.id)
            gl.uniform1f(p.u("u_ghost"), 1f)
            gl.enableVertexAttribArray(0)
            gl.enableVertexAttribArray(1)
            bindLive(liveBuf)
            gl.enable(GL.BLEND)
            gl.blendFunc(GL.SRC_ALPHA, GL.ONE_MINUS_SRC_ALPHA)
            gl.depthMask(false)
            gl.lineWidth(max(1f, base * 0.8f))
            gl.drawArrays(GL.LINES, rest, g.vertexCount - rest)
            gl.depthMask(true)
            gl.disable(GL.BLEND)
            gl.disableVertexAttribArray(1)
            gl.disableVertexAttribArray(0)
        }
        if (lv.showHead) drawGantry(head, vp)
    }

    /** Warna filamen untuk shader live; null = warna jenis jalur. */
    private fun toolUniforms(p: Program, colors: List<Rgba>?) {
        gl.uniform1f(p.u("u_byTool"), if (colors.isNullOrEmpty()) 0f else 1f)
        if (colors.isNullOrEmpty()) return
        for (t in 0 until 16) {
            val c = colors.getOrNull(t) ?: colors[0]
            gl.uniform3f(p.u("u_tools[$t]"), c.r, c.g, c.b)
        }
    }

    /** Build realtime: jalur yang sudah jadi (warna fitur, layer teratas terang), kontur samar, nozzle. */
    private fun drawBuild(b: BuildView, cam: OrbitCamera, vp: FloatArray, eye: FloatArray, light: FloatArray) {
        val p = live ?: return
        val g = b.geometry
        if (buildSrc !== g) {
            releaseBuild()
            buildSrc = g
        }
        sync(buildOutlines, b.outlines)
        sync(buildPaths, b.paths)
        val head = b.head
        val mvp = Mat4.mul(vp, g.dequant)
        val pxPerMm = height / (2f * cam.distance * tan(Math.toRadians(cam.fovY / 2.0)).toFloat())
        val hi = min(lineMax, 18f * density)
        val base = (0.42f * pxPerMm).coerceIn(min(max(1f, 0.75f * density), hi), hi)
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), mvp)
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        val topZ = head?.z ?: g.bounds[5]
        gl.uniform2f(p.u("u_zRange"), g.quantZ(0f), g.quantZ(max(topZ, 0.2f)))
        gl.uniform1f(p.u("u_layerZ"), if (head == null) Float.MAX_VALUE else g.quantZ(head.z - head.layerHeight / 2f))
        val gc = ViewerColors.ghost
        gl.uniform4f(p.u("u_ghostColor"), gc.r, gc.g, gc.b, if (head == null) 0.55f else gc.a)
        toolUniforms(p, null)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        gl.uniform1f(p.u("u_ghost"), 0f)
        gl.lineWidth(base)
        for (k in buildPaths.ids.indices) {
            bindLive(buildPaths.ids[k])
            gl.drawArrays(GL.LINES, 0, buildPaths.counts[k])
        }
        // Kontur model: tampil jelas saat pemotongan, lalu samar di belakang jalur yang sedang dibangun.
        if (buildOutlines.ids.isNotEmpty()) {
            gl.uniform1f(p.u("u_ghost"), 1f)
            gl.enable(GL.BLEND)
            gl.blendFunc(GL.SRC_ALPHA, GL.ONE_MINUS_SRC_ALPHA)
            gl.depthMask(false)
            gl.lineWidth(max(1f, base * 0.8f))
            for (k in buildOutlines.ids.indices) {
                bindLive(buildOutlines.ids[k])
                gl.drawArrays(GL.LINES, 0, buildOutlines.counts[k])
            }
            gl.depthMask(true)
            gl.disable(GL.BLEND)
        }
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(0)
        if (head != null) {
            val h = floatArrayOf(head.x, head.y, head.z)
            drawHead(h, vp, eye, light)
            drawGantry(h, vp)
        }
    }

    /** Unggah bagian potongan yang baru diumumkan (potongan penuh hanya sekali). */
    private fun sync(u: Uploaded, src: GrowingLines.Published) {
        for (k in src.chunks.indices) {
            val count = src.counts[k]
            if (k >= u.ids.size) { u.ids += gl.genBuffer(); u.counts += 0 }
            if (u.counts[k] == count) continue
            val data = src.chunks[k].duplicate()
            (data as java.nio.Buffer).position(0)
            (data as java.nio.Buffer).limit(count * Geometry.PATH_STRIDE)
            gl.bindBuffer(GL.ARRAY_BUFFER, u.ids[k])
            gl.bufferData(GL.ARRAY_BUFFER, count * Geometry.PATH_STRIDE, data, GL.DYNAMIC_DRAW)
            checkUpload()
            u.counts[k] = count
        }
    }

    private fun releaseBuild() {
        if (buildSrc == null) return
        for (u in listOf(buildOutlines, buildPaths)) {
            u.ids.forEach { gl.deleteBuffer(it) }
            u.ids.clear(); u.counts.clear()
        }
        buildSrc = null
    }

    private fun bindLive(buf: Int) {
        gl.bindBuffer(GL.ARRAY_BUFFER, buf)
        gl.vertexAttribPointer(0, 3, GL.SHORT, false, Geometry.PATH_STRIDE, 0)
        gl.vertexAttribPointer(1, 1, GL.UNSIGNED_SHORT, false, Geometry.PATH_STRIDE, 6)
    }

    private fun q(v: Float): Short = v.coerceIn(-32767f, 32767f).toInt().toShort()

    private fun drawHead(head: FloatArray, vp: FloatArray, eye: FloatArray, light: FloatArray) {
        val p = mesh ?: return
        gl.useProgram(p.id)
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        gl.uniform3f(p.u("u_eye"), eye[0], eye[1], eye[2])
        gl.uniform1f(p.u("u_overhang"), 0f)
        gl.uniform1f(p.u("u_colored"), 0f)
        gl.uniformMatrix3(p.u("u_nrm"), identity3)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        Geometry.printhead.forEachIndexed { k, part ->
            val pg = part.geometry
            if (headBufs[k] == 0) {
                headBufs[k] = gl.genBuffer()
                gl.bindBuffer(GL.ARRAY_BUFFER, headBufs[k])
                gl.bufferData(GL.ARRAY_BUFFER, pg.vertexCount * Geometry.MESH_STRIDE, pg.data.duplicate(), GL.STATIC_DRAW)
            }
            val model = Mat4.mul(Mat4.translation(head[0], head[1], head[2] + part.baseZ), pg.dequant)
            gl.uniformMatrix4(p.u("u_mvp"), Mat4.mul(vp, model))
            gl.uniformMatrix4(p.u("u_model"), model)
            gl.uniform3f(p.u("u_color"), part.color.r, part.color.g, part.color.b)
            gl.bindBuffer(GL.ARRAY_BUFFER, headBufs[k])
            gl.vertexAttribPointer(0, 3, GL.SHORT, false, Geometry.MESH_STRIDE, 0)
            gl.vertexAttribPointer(1, 3, GL.BYTE, true, Geometry.MESH_STRIDE, 8)
            gl.drawArrays(GL.TRIANGLES, 0, pg.vertexCount)
        }
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(0)
    }

    /** Rel gantry CoreXY: balok X di posisi Y nozzle dan dua rel Y di tepi, ikut naik bersama layer. */
    private fun drawGantry(head: FloatArray, vp: FloatArray) {
        val p = flat ?: return
        val gz = head[2] + GANTRY_HEIGHT
        val bx = com.filatune.k2.backend.model.K2Pro.BUILD_X.toFloat()
        val by = com.filatune.k2.backend.model.K2Pro.BUILD_Y.toFloat()
        (gantry as java.nio.Buffer).clear()
        fun v(x: Float, y: Float, z: Float) { gantry.putFloat(x).putFloat(y).putFloat(z) }
        v(-6f, head[1] - 5f, gz); v(bx + 6f, head[1] - 5f, gz)
        v(-6f, head[1] + 5f, gz); v(bx + 6f, head[1] + 5f, gz)
        v(-6f, 0f, gz); v(-6f, by, gz)
        v(bx + 6f, 0f, gz); v(bx + 6f, by, gz)
        v(head[0], head[1], head[2] + 38f); v(head[0], head[1], gz)
        (gantry as java.nio.Buffer).flip()
        if (gantryBuf == 0) gantryBuf = gl.genBuffer()
        gl.useProgram(p.id)
        gl.uniformMatrix4(p.u("u_mvp"), vp)
        gl.bindBuffer(GL.ARRAY_BUFFER, gantryBuf)
        gl.bufferData(GL.ARRAY_BUFFER, GANTRY_VERTICES * 12, gantry, GL.DYNAMIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(0, 3, GL.FLOAT, false, 12, 0)
        gl.enable(GL.BLEND)
        gl.blendFunc(GL.SRC_ALPHA, GL.ONE_MINUS_SRC_ALPHA)
        gl.lineWidth(min(lineMax, max(1.5f, 1.6f * density)))
        color(p, ViewerColors.gantry)
        gl.drawArrays(GL.LINES, 0, GANTRY_VERTICES)
        gl.disable(GL.BLEND)
        gl.disableVertexAttribArray(0)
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
        gl.useProgram(p.id)
        gl.uniformMatrix3(p.u("u_nrm"), frame.placement.normal)
        val c = if (frame.meshFits) frame.modelColor ?: ViewerColors.model else ViewerColors.modelTooBig
        gl.uniform3f(p.u("u_color"), c.r, c.g, c.b)
        val oh = ViewerColors.overhang
        gl.uniform3f(p.u("u_ohColor"), oh.r, oh.g, oh.b)
        gl.uniform3f(p.u("u_light"), light[0], light[1], light[2])
        gl.uniform3f(p.u("u_eye"), eye[0], eye[1], eye[2])
        gl.uniform1f(p.u("u_overhang"), if (frame.showOverhang) 1f else 0f)
        val palette = g.palette?.takeIf { frame.meshColors && frame.meshFits }
        gl.uniform1f(p.u("u_colored"), if (palette != null) 1f else 0f)
        if (palette != null) {
            for (k in 0 until min(palette.size / 3, Shaders.PALETTE_SIZE)) {
                gl.uniform3f(p.u("u_palette[$k]"), palette[3 * k], palette[3 * k + 1], palette[3 * k + 2])
            }
            gl.uniform1f(p.u("u_selected"), frame.highlight.toFloat())
        }
        gl.bindBuffer(GL.ARRAY_BUFFER, meshBuf)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(0, 3, GL.SHORT, false, Geometry.MESH_STRIDE, 0)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(1, 3, GL.BYTE, true, Geometry.MESH_STRIDE, 8)
        if (palette != null) {
            gl.enableVertexAttribArray(2)
            gl.vertexAttribPointer(2, 1, GL.UNSIGNED_BYTE, false, Geometry.MESH_STRIDE, 11)
        }
        for (k in -1 until frame.copies.size) {
            val model = Mat4.mul((if (k < 0) frame.placement else frame.copies[k]).transform, g.dequant)
            gl.uniformMatrix4(p.u("u_mvp"), Mat4.mul(vp, model))
            gl.uniformMatrix4(p.u("u_model"), model)
            gl.drawArrays(GL.TRIANGLES, 0, g.vertexCount)
        }
        if (palette != null) gl.disableVertexAttribArray(2)
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(0)
    }

    private fun drawPaths(frame: ViewerFrame, g: ToolpathGeometry, vp: FloatArray, light: FloatArray) {
        val p = path ?: return
        if (pathSrc !== g) {
            pathBufs.forEach { gl.deleteBuffer(it) }
            pathBufs.clear()
            for (f in g.features) {
                val id = gl.genBuffer()
                gl.bindBuffer(GL.ARRAY_BUFFER, id)
                gl.bufferData(GL.ARRAY_BUFFER, f.vertexCount * Geometry.PATH_STRIDE, f.data.duplicate(), GL.STATIC_DRAW)
                pathBufs += id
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
        g.features.forEachIndexed { k, f ->
            if (f.feature in frame.hidden) return@forEachIndexed
            val id = pathBufs.getOrNull(k) ?: return@forEachIndexed
            gl.bindBuffer(GL.ARRAY_BUFFER, id)
            gl.vertexAttribPointer(0, 4, GL.SHORT, false, Geometry.PATH_STRIDE, 0)
            val c = ViewerColors.path(frame, f)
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
            bed.decal?.let { d ->
                bedDecal = gl.genBuffer()
                gl.bindBuffer(GL.ARRAY_BUFFER, bedDecal)
                gl.bufferData(GL.ARRAY_BUFFER, d.limit(), d.duplicate(), GL.STATIC_DRAW)
            }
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
        if (bedDecal != 0) {
            // Pegangan depan (warna plat) + watermark logo SHARX.
            gl.bindBuffer(GL.ARRAY_BUFFER, bedDecal)
            gl.vertexAttribPointer(0, 3, GL.FLOAT, false, 12, 0)
            gl.drawArrays(GL.TRIANGLES, 0, bed.handleCount)
            val fade = if (fromBelow) 0.4f else 1f
            val lg = ViewerColors.logoGreen; val lw = ViewerColors.logoWhite
            gl.uniform4f(p.u("u_color"), lg.r, lg.g, lg.b, lg.a * fade)
            gl.drawArrays(GL.TRIANGLES, bed.handleCount, bed.greenCount)
            gl.uniform4f(p.u("u_color"), lw.r, lw.g, lw.b, lw.a * fade)
            gl.drawArrays(GL.TRIANGLES, bed.handleCount + bed.greenCount, bed.whiteCount)
        }
        gl.bindBuffer(GL.ARRAY_BUFFER, bedLines)
        gl.vertexAttribPointer(0, 3, GL.FLOAT, false, 12, 0)
        val w = max(1f, density * 0.75f).coerceAtMost(lineMax)
        gl.lineWidth(w)
        color(p, ViewerColors.gridMinor); gl.drawArrays(GL.LINES, bed.minorFirst, bed.minorCount)
        color(p, ViewerColors.gridMajor); gl.drawArrays(GL.LINES, bed.majorFirst, bed.majorCount)
        color(p, ViewerColors.volume); gl.drawArrays(GL.LINES, bed.volumeFirst, bed.volumeCount)
        color(p, ViewerColors.ruler); gl.drawArrays(GL.LINES, bed.rulerFirst, bed.rulerCount)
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
        private const val GANTRY_VERTICES = 10
        /** Tinggi balok gantry di atas ujung nozzle (mm). */
        const val GANTRY_HEIGHT = 46f

        /** Matriks model mesh: dequant → penempatan (putar, skala, letak di plat). */
        fun modelMatrix(frame: ViewerFrame, g: MeshGeometry): FloatArray = Mat4.mul(frame.placement.transform, g.dequant)
    }
}
