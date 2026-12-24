package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.live.LiveCursor
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renderer cadangan murni Kotlin (z-buffer) untuk perangkat/emulator tanpa OpenGL ES 2.0.
 * Memakai kamera, warna, dan rumus cahaya yang sama dengan [ViewerCore], dengan level detail
 * dibatasi agar tetap responsif.
 */
class SoftwareRenderer {
    private var raster: Raster? = null
    private val shade = FloatArray(3)
    private val clip = FloatArray(4)

    private val cursor = LiveCursor()
    private val identity3 = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    /** Hasil ARGB berukuran [width]×[height]. [lod] = sedang disentuh: detail dikurangi. */
    fun render(frame: ViewerFrame, width: Int, height: Int, lod: Boolean, nanos: Long = System.nanoTime()): IntArray {
        val r = raster?.takeIf { it.w == width && it.h == height } ?: Raster(width, height).also { raster = it }
        r.clear(argb(ViewerColors.background, 1f))
        val lv = frame.live
        if (lv != null) cursor.update(lv.geometry.timeline, lv.playhead, nanos)
        val cam = if (lv?.followLayer == true) frame.camera.copy(tz = cursor.head[2]) else frame.camera
        val vp = cam.viewProjection(width.toFloat() / height)
        val eye = cam.eye()
        val light = Lighting.light(cam)
        val pxPerMm = height / (2f * cam.distance * kotlin.math.tan(Math.toRadians(cam.fovY / 2.0)).toFloat())
        val lineW = (0.42f * pxPerMm).roundToInt().coerceIn(1, 3)
        frame.mesh?.let { mesh(r, frame, lodMesh(it, if (lod) 20_000 else 80_000), vp, eye, light) }
        frame.paths?.let { paths(r, frame, it, vp, light, if (lod) 60_000 else 400_000, lineW) }
        if (lv != null) live(r, lv, vp, eye, light, if (lod) 60_000 else 300_000, lineW)
        frame.build?.let { build(r, it, vp, eye, light, if (lod) 60_000 else 250_000, lineW) }
        bed(r, vp, eye[2] < 0f)
        return r.color.copyOf()
    }

    /** Cetak live: jalur sampai playhead (dijarangkan bila sangat banyak), layer aktif utuh, printhead, sisa samar. */
    private fun live(r: Raster, lv: LiveView, vp: FloatArray, eye: FloatArray, light: FloatArray, budget: Int, width: Int) {
        val tl = lv.geometry.timeline
        val i = cursor.move
        val head = cursor.head
        val l = tl.layerOf(i)
        val currentZ = if (l < 0) Float.MAX_VALUE else (tl.layerZ[l] + (if (l > 0) tl.layerZ[l - 1] else 0f)) / 2f
        val zTop = max(head[2], 0.2f)
        val step = max(1, ceil(i / budget.toDouble()).toInt())
        val tools = lv.toolColors
        var change = 0
        var tool = 0
        for (k in 0 until i) {
            if (tools != null) while (change < tl.toolStart.size && tl.toolStart[change] <= k) { tool = tl.toolIds[change].toInt(); change++ }
            val f = tl.feature(k) ?: continue
            val current = tl.z(k + 1) >= currentZ
            if (!current && k % step != 0) continue
            val c = tools?.getOrNull(tool) ?: ViewerColors.feature(f)
            liveSegment(r, vp, tl.x(k), tl.y(k), tl.z(k), tl.x(k + 1), tl.y(k + 1), tl.z(k + 1), c, light, zTop, current, width)
        }
        tl.feature(i)?.let { f ->
            val c = tools?.getOrNull(tl.toolOf(i)) ?: ViewerColors.feature(f)
            if (cursor.fraction > 0f) liveSegment(r, vp, tl.x(i), tl.y(i), tl.z(i), head[0], head[1], head[2], c, light, zTop, true, width + 1)
        }
        if (lv.showHead) {
            for (part in Geometry.printhead) {
                val model = Mat4.mul(Mat4.translation(head[0], head[1], head[2] + part.baseZ), part.geometry.dequant)
                meshWith(r, part.geometry, model, identity3, part.color, false, null, -1, vp, eye, light)
            }
        }
        if (lv.ghost) {
            val n = tl.moveCount
            val gStep = max(1, ceil((n - i) / (budget / 3.0)).toInt())
            val g = ViewerColors.ghost
            val color = rgb(g.r, g.g, g.b)
            var k = i + 1
            while (k < n) {
                if (tl.isExtrusion(k)) segment(r, vp, tl.x(k), tl.y(k), tl.z(k), tl.x(k + 1), tl.y(k + 1), tl.z(k + 1), color, 1, g.a, false)
                k += gStep
            }
        }
    }

    /** Build realtime: jalur jadi (dijarangkan bila banyak, layer teratas utuh), kontur samar, printhead. */
    private fun build(r: Raster, b: BuildView, vp: FloatArray, eye: FloatArray, light: FloatArray, budget: Int, width: Int) {
        val g = b.geometry
        val mvp = Mat4.mul(vp, g.dequant)
        val head = b.head
        val z0 = g.quantZ(0f)
        val z1 = g.quantZ(max(head?.z ?: g.bounds[5], 0.2f))
        val layerQ = if (head == null) Float.MAX_VALUE else g.quantZ(head.z - head.layerHeight / 2f)
        val step = max(1, ceil(b.paths.vertexCount / 2 / budget.toDouble()).toInt())
        val features = com.filatune.k2.backend.slicer.Feature.entries
        var s = 0
        for (k in b.paths.chunks.indices) {
            val buf = b.paths.chunks[k].duplicate().order(ByteOrder.nativeOrder())
            for (seg in 0 until b.paths.counts[k] / 2) {
                val o = seg * 2 * Geometry.PATH_STRIDE
                val qz = buf.getShort(o + 4).toFloat()
                val current = qz >= layerQ
                if (!current && s++ % step != 0) continue
                val meta = buf.getShort(o + 6).toInt() and 0xFFFF
                val f = features.getOrNull(Geometry.metaKind(meta)) ?: continue
                val ang = Geometry.metaAngle(meta)
                val c = ViewerColors.feature(f)
                val sh = Lighting.pathShade(ang, light, (qz - z0) / max(z1 - z0, 1f)) * (if (current) 1.12f else 0.92f)
                val add = if (current) 0.05f else 0f
                segment(r, mvp, buf.getShort(o).toFloat(), buf.getShort(o + 2).toFloat(), qz,
                    buf.getShort(o + 8).toFloat(), buf.getShort(o + 10).toFloat(), buf.getShort(o + 12).toFloat(),
                    rgb(c.r * sh + add, c.g * sh + add, c.b * sh + add), if (current) width + 1 else width, 1f, true)
            }
        }
        val gh = ViewerColors.ghost
        val ghostColor = rgb(gh.r, gh.g, gh.b)
        val ghostAlpha = if (head == null) 0.55f else gh.a
        for (k in b.outlines.chunks.indices) {
            val buf = b.outlines.chunks[k].duplicate().order(ByteOrder.nativeOrder())
            for (seg in 0 until b.outlines.counts[k] / 2) {
                val o = seg * 2 * Geometry.PATH_STRIDE
                segment(r, mvp, buf.getShort(o).toFloat(), buf.getShort(o + 2).toFloat(), buf.getShort(o + 4).toFloat(),
                    buf.getShort(o + 8).toFloat(), buf.getShort(o + 10).toFloat(), buf.getShort(o + 12).toFloat(),
                    ghostColor, 1, ghostAlpha, false)
            }
        }
        if (head != null) {
            for (part in Geometry.printhead) {
                val model = Mat4.mul(Mat4.translation(head.x, head.y, head.z + part.baseZ), part.geometry.dequant)
                meshWith(r, part.geometry, model, identity3, part.color, false, null, -1, vp, eye, light)
            }
        }
    }

    private fun liveSegment(
        r: Raster, vp: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        c: Rgba, light: FloatArray, zTop: Float, current: Boolean, width: Int,
    ) {
        val ang = atan2(y1 - y0, x1 - x0)
        val k = Lighting.pathShade(ang, light, z1 / zTop) * (if (current) 1.12f else 0.92f)
        val add = if (current) 0.05f else 0f
        segment(r, vp, x0, y0, z0, x1, y1, z1, rgb(c.r * k + add, c.g * k + add, c.b * k + add), if (current) width + 1 else width, 1f, true)
    }

    private var lodSrc: MeshGeometry? = null
    private val lodCache = HashMap<Int, MeshGeometry>()

    /** Versi mesh yang disederhanakan (vertex clustering, tanpa lubang) untuk raster CPU. */
    private fun lodMesh(g: MeshGeometry, maxTris: Int): MeshGeometry {
        if (g.shownTriangles <= maxTris) return g
        if (lodSrc !== g) { lodCache.clear(); lodSrc = g }
        return lodCache.getOrPut(maxTris) {
            val buf = g.data.duplicate().order(ByteOrder.nativeOrder())
            val out = FloatArray(g.vertexCount * 3)
            val p = FloatArray(4)
            for (v in 0 until g.vertexCount) {
                val o = v * Geometry.MESH_STRIDE
                Mat4.transform(g.dequant, buf.getShort(o).toFloat(), buf.getShort(o + 2).toFloat(), buf.getShort(o + 4).toFloat(), p)
                out[v * 3] = p[0]; out[v * 3 + 1] = p[1]; out[v * 3 + 2] = p[2]
            }
            // Warna per segitiga ikut disederhanakan agar sorotan warna tetap tampil di raster CPU.
            val colors = g.palette?.let { pal ->
                val ids = ByteArray(g.shownTriangles) { t -> buf.get(t * 3 * Geometry.MESH_STRIDE + 11) }
                val list = List(pal.size / 3) { k ->
                    val c = { i: Int -> (pal[3 * k + i] * 255f + 0.5f).toInt().coerceIn(0, 255) }
                    ModelColor((0xFF shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2), "")
                }
                MeshColors(ids, list)
            }
            Geometry.mesh(com.filatune.k2.backend.slicer.Mesh("lod", out, colors), maxTris)
        }
    }

    private fun mesh(r: Raster, frame: ViewerFrame, g: MeshGeometry, vp: FloatArray, eye: FloatArray, light: FloatArray) {
        for (k in -1 until frame.copies.size) {
            meshWith(
                r, g, Mat4.mul((if (k < 0) frame.placement else frame.copies[k]).transform, g.dequant), frame.placement.normal,
                if (frame.meshFits) frame.modelColor ?: ViewerColors.model else ViewerColors.modelTooBig, frame.showOverhang,
                g.palette?.takeIf { frame.meshColors && frame.meshFits }, frame.highlight, vp, eye, light,
            )
        }
    }

    /** Sama dengan MESH_VS/MESH_FS: [palette] ≠ null = warna model per segitiga, [highlight] = warna disorot. */
    private fun meshWith(
        r: Raster, g: MeshGeometry, model: FloatArray, nm: FloatArray, base: Rgba, showOverhang: Boolean,
        palette: FloatArray?, highlight: Int, vp: FloatArray, eye: FloatArray, light: FloatArray,
    ) {
        val mvp = Mat4.mul(vp, model)
        val buf = g.data.duplicate().order(ByteOrder.nativeOrder())
        val tris = g.shownTriangles
        val sx = FloatArray(3); val sy = FloatArray(3); val sz = FloatArray(3)
        val w = FloatArray(4)
        var t = 0
        while (t < tris) {
            var ok = true
            var cx = 0f; var cy = 0f; var cz = 0f
            for (j in 0..2) {
                val o = (t * 3 + j) * Geometry.MESH_STRIDE
                val qx = buf.getShort(o).toFloat(); val qy = buf.getShort(o + 2).toFloat(); val qz = buf.getShort(o + 4).toFloat()
                Mat4.transform(mvp, qx, qy, qz, clip)
                if (clip[3] < 1e-3f) { ok = false; break }
                sx[j] = (clip[0] / clip[3] * 0.5f + 0.5f) * r.w
                sy[j] = (0.5f - clip[1] / clip[3] * 0.5f) * r.h
                sz[j] = clip[2] / clip[3]
                Mat4.transform(model, qx, qy, qz, w)
                cx += w[0]; cy += w[1]; cz += w[2]
            }
            if (ok) {
                val o = t * 3 * Geometry.MESH_STRIDE + 8
                val nx0 = buf.get(o) / 127f; val ny0 = buf.get(o + 1) / 127f; val nz0 = buf.get(o + 2) / 127f
                // nm kolom-mayor: n = M · n0
                val nx = nm[0] * nx0 + nm[3] * ny0 + nm[6] * nz0
                val ny = nm[1] * nx0 + nm[4] * ny0 + nm[7] * nz0
                val nz = nm[2] * nx0 + nm[5] * ny0 + nm[8] * nz0
                val color = if (palette != null) {
                    Lighting.meshShade(nx, ny, nz, cx / 3, cy / 3, cz / 3, eye, light, false, shade)
                    val id = (buf.get(o + 3).toInt() and 0xFF).coerceAtMost(palette.size / 3 - 1)
                    var pr = palette[3 * id]; var pg = palette[3 * id + 1]; var pb = palette[3 * id + 2]
                    var spec = shade[1]
                    if (highlight >= 0 && id != highlight) {
                        pr = pr * 0.2f + 0.26f * 0.8f; pg = pg * 0.2f + 0.29f * 0.8f; pb = pb * 0.2f + 0.33f * 0.8f
                        spec *= 0.3f
                    }
                    val k = shade[0] + 0.08f
                    rgb(pr * k + spec, pg * k + spec, pb * k + spec)
                } else {
                    Lighting.meshShade(nx, ny, nz, cx / 3, cy / 3, cz / 3, eye, light, showOverhang, shade)
                    val c = if (shade[2] > 0f) ViewerColors.overhang else base
                    rgb(c.r * shade[0] + shade[1], c.g * shade[0] + shade[1], c.b * shade[0] + shade[1])
                }
                r.triangle(sx[0], sy[0], sz[0], sx[1], sy[1], sz[1], sx[2], sy[2], sz[2], color, 1f, true)
            }
            t++
        }
    }

    private fun paths(r: Raster, frame: ViewerFrame, g: ToolpathGeometry, vp: FloatArray, light: FloatArray, budget: Int, width: Int) {
        if (g.layerCount == 0) return
        val layer = frame.layer.coerceIn(0, g.layerCount - 1)
        val mvp = Mat4.mul(vp, g.dequant)
        val z0 = g.quantZ(g.layerZ[0]); val z1 = g.quantZ(g.layerZ[layer])
        val visible = g.features.filter { it.feature !in frame.hidden }
        val below = visible.sumOf { it.endOf(layer - 1) } / 2
        val step = max(1, ceil(below / budget.toDouble()).toInt())
        for (f in visible) {
            val buf = f.data.duplicate().order(ByteOrder.nativeOrder())
            val c = ViewerColors.path(frame, f)
            val end0 = f.endOf(layer - 1)
            val end1 = f.endOf(layer)
            var s = 0
            while (s < end1 / 2) {
                val current = s * 2 >= end0
                if (!current && s % step != 0) { s++; continue }
                val o = s * 2 * Geometry.PATH_STRIDE
                val qz = buf.getShort(o + 4).toFloat()
                val ang = buf.getShort(o + 6) * (PI.toFloat() / 32767f)
                val k = Lighting.pathShade(ang, light, (qz - z0) / max(z1 - z0, 1f)) * (if (current) 1.12f else 0.92f)
                val add = if (current) 0.05f else 0f
                val color = rgb(c.r * k + add, c.g * k + add, c.b * k + add)
                segment(r, mvp, buf.getShort(o).toFloat(), buf.getShort(o + 2).toFloat(), qz,
                    buf.getShort(o + 8).toFloat(), buf.getShort(o + 10).toFloat(), buf.getShort(o + 12).toFloat(),
                    color, if (current) width + 1 else width, 1f, true)
                s++
            }
        }
    }

    private fun bed(r: Raster, vp: FloatArray, fromBelow: Boolean) {
        val bed = Geometry.bed
        val p = ViewerColors.plate
        val plateColor = argb(p, 1f)
        val alpha = if (fromBelow) 0.30f else p.a
        // Plat dipecah 10 mm agar segitiga yang memotong bidang dekat kamera tidak hilang semua.
        val n = 30
        val cs = com.filatune.k2.backend.model.K2Pro.BUILD_X / n.toFloat()
        val sx = FloatArray(4); val sy = FloatArray(4); val sz = FloatArray(4); val ok = BooleanArray(4)
        for (i in 0 until n) for (j in 0 until n) {
            val xs = floatArrayOf(i * cs, (i + 1) * cs, (i + 1) * cs, i * cs)
            val ys = floatArrayOf(j * cs, j * cs, (j + 1) * cs, (j + 1) * cs)
            for (k in 0..3) {
                Mat4.transform(vp, xs[k], ys[k], -0.06f, clip)
                ok[k] = clip[3] > 1e-3f
                if (ok[k]) {
                    sx[k] = (clip[0] / clip[3] * 0.5f + 0.5f) * r.w
                    sy[k] = (0.5f - clip[1] / clip[3] * 0.5f) * r.h
                    sz[k] = clip[2] / clip[3]
                }
            }
            if (ok[0] && ok[1] && ok[2]) r.triangle(sx[0], sy[0], sz[0], sx[1], sy[1], sz[1], sx[2], sy[2], sz[2], plateColor, alpha, false)
            if (ok[0] && ok[2] && ok[3]) r.triangle(sx[0], sy[0], sz[0], sx[2], sy[2], sz[2], sx[3], sy[3], sz[3], plateColor, alpha, false)
        }
        fun lines(first: Int, count: Int, c: Rgba, width: Int) {
            val a = bed.lineFloats(first, count)
            val color = argb(c, 1f)
            var k = 0
            while (k + 5 < a.size) {
                segment(r, vp, a[k], a[k + 1], a[k + 2], a[k + 3], a[k + 4], a[k + 5], color, width, c.a, false)
                k += 6
            }
        }
        // Pegangan depan + watermark logo SHARX.
        fun tris(first: Int, count: Int, c: Rgba, a: Float) {
            if (count <= 0) return
            val v = bed.decalFloats(first, count)
            val color = argb(c, 1f)
            var k = 0
            while (k + 8 < v.size) {
                var visible = true
                for (q in 0..2) {
                    Mat4.transform(vp, v[k + 3 * q], v[k + 3 * q + 1], v[k + 3 * q + 2], clip)
                    if (clip[3] <= 1e-3f) { visible = false; break }
                    sx[q] = (clip[0] / clip[3] * 0.5f + 0.5f) * r.w
                    sy[q] = (0.5f - clip[1] / clip[3] * 0.5f) * r.h
                    sz[q] = clip[2] / clip[3]
                }
                if (visible) r.triangle(sx[0], sy[0], sz[0], sx[1], sy[1], sz[1], sx[2], sy[2], sz[2], color, a, false)
                k += 9
            }
        }
        val fade = if (fromBelow) 0.4f else 1f
        tris(0, bed.handleCount, p, alpha)
        tris(bed.handleCount, bed.greenCount, ViewerColors.logoGreen, ViewerColors.logoGreen.a * fade)
        tris(bed.handleCount + bed.greenCount, bed.whiteCount, ViewerColors.logoWhite, ViewerColors.logoWhite.a * fade)
        lines(bed.minorFirst, bed.minorCount, ViewerColors.gridMinor, 1)
        lines(bed.majorFirst, bed.majorCount, ViewerColors.gridMajor, 1)
        lines(bed.volumeFirst, bed.volumeCount, ViewerColors.volume, 1)
        lines(bed.rulerFirst, bed.rulerCount, ViewerColors.ruler, 1)
        lines(bed.frameFirst, bed.frameCount, ViewerColors.frame, 1)
        lines(bed.frontFirst, bed.frontCount, ViewerColors.front, 2)
    }

    private val c0 = FloatArray(4)
    private val c1 = FloatArray(4)

    /** Segmen 3D → klip di bidang dekat → raster. */
    private fun segment(
        r: Raster, m: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        color: Int, width: Int, alpha: Float, writeDepth: Boolean,
    ) {
        Mat4.transform(m, x0, y0, z0, c0)
        Mat4.transform(m, x1, y1, z1, c1)
        val eps = 1e-3f
        if (c0[3] < eps && c1[3] < eps) return
        if (c0[3] < eps || c1[3] < eps) {
            val t = (eps - c0[3]) / (c1[3] - c0[3])
            val dst = if (c0[3] < eps) c0 else c1
            for (k in 0..3) dst[k] = c0[k] + (c1[k] - c0[k]) * t
        }
        r.line(
            (c0[0] / c0[3] * 0.5f + 0.5f) * r.w, (0.5f - c0[1] / c0[3] * 0.5f) * r.h, c0[2] / c0[3],
            (c1[0] / c1[3] * 0.5f + 0.5f) * r.w, (0.5f - c1[1] / c1[3] * 0.5f) * r.h, c1[2] / c1[3],
            color, width, alpha, writeDepth,
        )
    }

    private fun argb(c: Rgba, a: Float) = rgb(c.r, c.g, c.b) and 0x00FFFFFF or ((a * 255).roundToInt().coerceIn(0, 255) shl 24)

    private fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r * 255).roundToInt().coerceIn(0, 255) shl 16) or ((g * 255).roundToInt().coerceIn(0, 255) shl 8) or (b * 255).roundToInt().coerceIn(0, 255)
}

/** Buffer warna + kedalaman sederhana. Kedalaman = z NDC (lebih kecil = lebih dekat). */
internal class Raster(val w: Int, val h: Int) {
    val color = IntArray(w * h)
    private val depth = FloatArray(w * h)

    fun clear(argb: Int) {
        color.fill(argb)
        depth.fill(Float.MAX_VALUE)
    }

    private fun put(i: Int, z: Float, c: Int, alpha: Float, writeDepth: Boolean) {
        if (z > depth[i] || z < -1f || z > 1f) return
        color[i] = if (alpha >= 0.999f) c else blend(c, color[i], alpha)
        if (writeDepth) depth[i] = z
    }

    fun triangle(
        ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float,
        c: Int, alpha: Float, writeDepth: Boolean,
    ) {
        val area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        if (abs(area) < 1e-6f) return
        val x0 = max(0, floor(min(ax, min(bx, cx))).toInt()); val x1 = min(w - 1, ceil(max(ax, max(bx, cx))).toInt())
        val y0 = max(0, floor(min(ay, min(by, cy))).toInt()); val y1 = min(h - 1, ceil(max(ay, max(by, cy))).toInt())
        if (x0 > x1 || y0 > y1) return
        val inv = 1f / area
        for (y in y0..y1) {
            val py = y + 0.5f
            for (x in x0..x1) {
                val px = x + 0.5f
                val w0 = ((bx - px) * (cy - py) - (by - py) * (cx - px)) * inv
                val w1 = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) * inv
                val w2 = 1f - w0 - w1
                if (w0 < 0f || w1 < 0f || w2 < 0f) continue
                put(y * w + x, w0 * az + w1 * bz + w2 * cz, c, alpha, writeDepth)
            }
        }
    }

    fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, c: Int, width: Int, alpha: Float, writeDepth: Boolean) {
        // Potong ke persegi layar (Liang–Barsky) agar garis sangat panjang tidak diiterasi.
        var t0 = 0f; var t1 = 1f
        val dx = x1 - x0; val dy = y1 - y0
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x0 + 1, w - x0, y0 + 1, h - y0)
        for (k in 0..3) {
            if (p[k] == 0f) { if (q[k] < 0f) return } else {
                val t = q[k] / p[k]
                if (p[k] < 0f) { if (t > t1) return; if (t > t0) t0 = t } else { if (t < t0) return; if (t < t1) t1 = t }
            }
        }
        val ax = x0 + dx * t0; val ay = y0 + dy * t0; val az = z0 + (z1 - z0) * t0
        val bx = x0 + dx * t1; val by = y0 + dy * t1; val bz = z0 + (z1 - z0) * t1
        val n = max(1, max(abs(bx - ax), abs(by - ay)).roundToInt())
        val half = width / 2
        for (i in 0..n) {
            val t = i.toFloat() / n
            val x = (ax + (bx - ax) * t).toInt(); val y = (ay + (by - ay) * t).toInt()
            val z = az + (bz - az) * t - 1e-5f
            for (oy in -half until width - half) for (ox in -half until width - half) {
                val xx = x + ox; val yy = y + oy
                if (xx in 0 until w && yy in 0 until h) put(yy * w + xx, z, c, alpha, writeDepth)
            }
        }
    }

    private fun blend(src: Int, dst: Int, a: Float): Int {
        val ia = 1f - a
        val r = ((src shr 16 and 0xFF) * a + (dst shr 16 and 0xFF) * ia).toInt()
        val g = ((src shr 8 and 0xFF) * a + (dst shr 8 and 0xFF) * ia).toInt()
        val b = ((src and 0xFF) * a + (dst and 0xFF) * ia).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
