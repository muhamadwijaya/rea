package com.filatune.k2.ui.slicer

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.printer.FilamentColors
import com.filatune.k2.backend.slicer.ColorSplit
import com.filatune.k2.backend.slicer.FlexiExport
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.PlateLayout
import com.filatune.k2.backend.slicer.SplitJoint
import com.filatune.k2.backend.slicer.SplitOptions
import com.filatune.k2.backend.slicer.SplitResult
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.MeshGeometry
import com.filatune.k2.ui.viewer.ViewerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.sqrt

/** Masukan pisah per warna: model multi-warna asli (sebelum bagian dimuat) dan profil aktif. */
data class SplitInputs(
    val mesh: Mesh,
    val scale: Double,
    val orientation: Orientation,
    val plan: ToolPlan,
    val options: SplitOptions,
    val layerHeight: Double,
    val firstLayer: Double,
    val lineWidth: Double,
)

/** Pratinjau terurai satu hasil pisah: geometri GPU & batasnya. */
class SplitPreview(val result: SplitResult, val explode: Float, val geometry: MeshGeometry, val bounds: FloatArray)

/** Pisah per warna di latar: hasil bagian & sambungan, pratinjau 3D terurai, opsi tersimpan, ekspor ZIP STL. */
class SplitStudio(private val app: Application, private val scope: CoroutineScope) {
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var options by mutableStateOf(readOptions())
        private set
    var result by mutableStateOf<SplitResult?>(null)
        private set
    /** Warna tiap alat (ARGB) untuk hasil saat ini. */
    var colors by mutableStateOf<List<Int>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** 0 = terpasang, 1 = terurai penuh. */
    var explode by mutableFloatStateOf(0.6f)
    var preview by mutableStateOf<SplitPreview?>(null)
        private set
    /** Pratinjau: false = bagian terurai di posisi asli, true = tata letak cetak (tiap bagian rebah di plat). */
    var layoutView by mutableStateOf(false)
    var exporting by mutableStateOf(false)
        private set
    val view = ViewerController()

    fun update(o: SplitOptions) {
        options = o.normalized()
        prefs.edit()
            .putBoolean("on", options.enabled)
            .putString("joint", options.joint.name)
            .putFloat("d", options.pegDiameter.toFloat())
            .putFloat("depth", options.pegDepth.toFloat())
            .putFloat("gap", options.clearance.toFloat())
            .putFloat("shell", options.shell.toFloat())
            .putBoolean("smooth", options.smooth)
            .putBoolean("auto", options.autoLayout)
            .apply()
    }

    private fun readOptions() = runCatching {
        SplitOptions(
            enabled = prefs.getBoolean("on", false),
            joint = SplitJoint.valueOf(prefs.getString("joint", SplitJoint.PUZZLE.name)!!),
            pegDiameter = prefs.getFloat("d", 5f).toDouble(),
            pegDepth = prefs.getFloat("depth", 4f).toDouble(),
            clearance = prefs.getFloat("gap", 0.15f).toDouble(),
            shell = prefs.getFloat("shell", 2f).toDouble(),
            smooth = prefs.getBoolean("smooth", true),
            autoLayout = prefs.getBoolean("auto", true),
        ).normalized()
    }.getOrDefault(SplitOptions())

    /** Hitung ulang setiap kali model asli/opsi/profil berubah (ditunda sebentar agar slider tetap mulus). */
    fun watch(inputs: () -> SplitInputs?, onResult: (SplitResult) -> Unit, poseOf: (Int) -> Orientation) {
        scope.launch {
            snapshotFlow(inputs).distinctUntilChanged().collectLatest { k ->
                if (k == null) {
                    result = null
                    preview = null
                    busy = false
                    error = null
                    return@collectLatest
                }
                delay(DEBOUNCE_MS)
                busy = true
                error = null
                progress = 0f
                try {
                    val r = withContext(Dispatchers.Default) {
                        val ctx = currentCoroutineContext()
                        val placed = PlateLayout().build(k.mesh, k.scale, k.orientation)
                        ColorSplit.compute(placed, k.plan, k.options, k.layerHeight, k.firstLayer, k.lineWidth, { !ctx.isActive }) { progress = it }
                    }
                    if (r == null) {
                        if (currentCoroutineContext().isActive) error = "Model tidak bisa dipisah per warna (bagian warna kosong atau mesh rusak)."
                    } else {
                        colors = k.plan.tools.map { t -> (MeshColors.parseHex(t.color) ?: 0xD9DDE1) or (0xFF shl 24) }
                        result = r
                        onResult(r)
                    }
                } catch (e: OutOfMemoryError) {
                    error = "Memori ponsel tidak cukup untuk memisah model ini. Perkecil model atau tebal warna."
                } finally {
                    busy = false
                }
            }
        }
        // Pratinjau mengikuti hasil, slider urai, mode tata letak, dan posisi cetak tiap bagian.
        scope.launch {
            snapshotFlow {
                val r = result
                val poses = if (layoutView && r != null) r.parts.indices.map(poseOf) else null
                Triple(r, (explode * 20).toInt(), poses)
            }.distinctUntilChanged().collectLatest { (r, e, poses) ->
                if (r == null) {
                    preview = null
                    return@collectLatest
                }
                delay(if (preview?.result === r) 60L else 0L)
                val f = e / 20f
                val cols = colors
                preview = try {
                    withContext(Dispatchers.Default) { if (poses != null) buildLayout(r, cols, poses) else buildPreview(r, cols, f) }
                } catch (ex: OutOfMemoryError) {
                    null
                }
            }
        }
    }

    fun exportZip(uri: Uri, name: String, onDone: (String) -> Unit) {
        val r = result ?: return
        if (exporting) return
        exporting = true
        val names = colors.map { FilamentColors.name("#%06X".format(it and 0xFFFFFF)) }
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openOutputStream(uri)?.use { raw ->
                        ZipOutputStream(BufferedOutputStream(raw, 1 shl 16)).use { zip ->
                            r.parts.forEachIndexed { i, p ->
                                val label = names.getOrNull(p.tool)?.lowercase()?.replace(Regex("[^a-z0-9]+"), "-") ?: "warna"
                                zip.putNextEntry(ZipEntry("$name-${i + 1}-$label.stl"))
                                FlexiExport.writeStl(p.tris, "$name ${i + 1}", NoClose(zip))
                                zip.closeEntry()
                            }
                        }
                    } ?: error("tidak bisa menulis file")
                    "${r.parts.size} bagian tersimpan sebagai STL (ZIP), sudah termasuk pasak & lubang."
                }.getOrElse { if (it is OutOfMemoryError) "Memori tidak cukup untuk ekspor." else "Gagal ekspor: ${it.message}" }
            }
            exporting = false
            onDone(msg)
        }
    }

    private class NoClose(out: java.io.OutputStream) : java.io.FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    private companion object {
        const val PREFS = "color_split"
        const val DEBOUNCE_MS = 350L

        /** Tata letak cetak: tiap bagian diputar ke posisinya, diletakkan di plat, berjajar dengan jarak 8 mm. */
        fun buildLayout(r: SplitResult, colors: List<Int>, poses: List<Orientation>): SplitPreview {
            val placed = r.parts.mapIndexed { k, p -> Mesh("bagian", p.tris).placed(100.0, poses.getOrElse(k) { Orientation.NONE }, 0.0, 0.0) }
            val gap = 8.0
            val maxRow = K2Pro.BUILD_X - 20.0
            val offsets = ArrayList<DoubleArray>()
            var x = 0.0; var y = 0.0; var rowDepth = 0.0
            for (m in placed) {
                val b = m.bounds
                if (x > 0 && x + b.sizeX > maxRow) {
                    x = 0.0; y += rowDepth + gap; rowDepth = 0.0
                }
                offsets += doubleArrayOf(x + b.sizeX / 2, y + b.sizeY / 2)
                x += b.sizeX + gap
                rowDepth = max(rowDepth, b.sizeY)
            }
            val width = offsets.indices.maxOf { offsets[it][0] + placed[it].bounds.sizeX / 2 }
            val depth = y + rowDepth
            val ox = K2Pro.BUILD_X / 2.0 - width / 2
            val oy = K2Pro.BUILD_Y / 2.0 - depth / 2
            val total = placed.sumOf { it.tris.size }
            val tris = FloatArray(total)
            val ids = ByteArray(total / 9)
            var at = 0
            for ((k, m) in placed.withIndex()) {
                val dx = (ox + offsets[k][0]).toFloat(); val dy = (oy + offsets[k][1]).toFloat()
                var i = 0
                while (i < m.tris.size) {
                    tris[at + i] = m.tris[i] + dx
                    tris[at + i + 1] = m.tris[i + 1] + dy
                    tris[at + i + 2] = m.tris[i + 2]
                    i += 3
                }
                ids.fill(k.toByte(), at / 9, (at + m.tris.size) / 9)
                at += m.tris.size
            }
            val palette = r.parts.mapIndexed { k, p -> ModelColor(colors.getOrElse(p.tool) { 0xFFD9DDE1.toInt() }, "Bagian ${k + 1}") }
                .let { if (it.size < 2) it + ModelColor(0xFF808080.toInt(), "-") else it }
            val mesh = Mesh("tata-letak", tris, MeshColors(ids, palette))
            return SplitPreview(r, -1f, Geometry.mesh(mesh), ColorSplit.boundsOf(tris))
        }

        /** Gabungkan semua bagian jadi satu mesh berwarna; tiap bagian digeser menjauh dari pusat sebesar [explode]. */
        fun buildPreview(r: SplitResult, colors: List<Int>, explode: Float): SplitPreview {
            val all = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (p in r.parts) for (a in 0..2) {
                all[a] = minOf(all[a], p.bounds[a])
                all[a + 3] = maxOf(all[a + 3], p.bounds[a + 3])
            }
            val cx = (all[0] + all[3]) / 2; val cy = (all[1] + all[4]) / 2; val cz = (all[2] + all[5]) / 2
            val size = max(all[3] - all[0], max(all[4] - all[1], all[5] - all[2]))
            val total = r.parts.sumOf { it.tris.size }
            val tris = FloatArray(total)
            val ids = ByteArray(total / 9)
            var at = 0
            var stacked = 0
            val byEntry = r.parts.any { it.entry != null }
            val sameDir = HashMap<Any, Int>()
            for ((k, p) in r.parts.withIndex()) {
                var dx = (p.bounds[0] + p.bounds[3]) / 2 - cx
                var dy = (p.bounds[1] + p.bounds[4]) / 2 - cy
                var dz = (p.bounds[2] + p.bounds[5]) / 2 - cz
                val len = sqrt(dx * dx + dy * dy + dz * dz)
                var scale = 1f
                val e = p.entry
                if (byEntry) {
                    // Diurai searah jalan masuknya: terlihat dari mana tiap bagian dimasukkan saat dirakit.
                    if (e == null) { dx = 0f; dy = 0f; dz = 0f } else {
                        dx = e.dir.dx.toFloat(); dy = e.dir.dy.toFloat(); dz = e.dir.dz.toFloat()
                        val same = sameDir.merge(e.dir, 1, Int::plus)!!
                        scale = 1f + 0.6f * (same - 1)
                    }
                } else if (len < size * 0.05f) {
                    // Bagian sepusat (mis. kulit warna di sekeliling inti): naikkan bertingkat.
                    dx = 0f; dy = 0f; dz = if (k == 0) 0f else (++stacked).toFloat()
                } else {
                    dx /= len; dy /= len; dz /= len
                }
                val d = explode * size * 0.45f * scale
                val ox = dx * d; val oy = dy * d; val oz = dz * d
                var i = 0
                while (i < p.tris.size) {
                    tris[at + i] = p.tris[i] + ox
                    tris[at + i + 1] = p.tris[i + 1] + oy
                    tris[at + i + 2] = p.tris[i + 2] + oz
                    i += 3
                }
                ids.fill(k.toByte(), at / 9, (at + p.tris.size) / 9)
                at += p.tris.size
            }
            val palette = r.parts.mapIndexed { k, p -> ModelColor(colors.getOrElse(p.tool) { 0xFFD9DDE1.toInt() }, "Bagian ${k + 1}") }
                .let { if (it.size < 2) it + ModelColor(0xFF808080.toInt(), "-") else it }
            val b = ColorSplit.boundsOf(tris)
            // Plat ikut terlihat: bagian yang terurai di bawah plat tetap di atas z = 0. Diangkat sebelum Mesh dibuat,
            // karena batas mesh (dasar kuantisasi tampilan) dihitung dari segitiganya.
            if (b[2] < 0f) {
                val lift = -b[2]
                var i = 2
                while (i < tris.size) { tris[i] += lift; i += 3 }
                b[2] += lift; b[5] += lift
            }
            val mesh = Mesh("pisah-warna", tris, MeshColors(ids, palette))
            return SplitPreview(r, explode, Geometry.mesh(mesh), b)
        }
    }
}
