package com.filatune.k2.ui.slicer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SupportMark
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.MeshGeometry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Kuas Edit support. */
enum class SupportBrush(val label: String, val note: String) {
    ENFORCE("Penguat", "Ketuk bagian yang WAJIB diberi support (hijau). Bekerja walau support otomatis mati."),
    BLOCK("Penghalang", "Ketuk bagian yang TIDAK boleh diberi support (merah), misalnya permukaan yang harus mulus."),
    ERASE("Hapus", "Ketuk tanda penguat/penghalang untuk menghapusnya."),
}

/**
 * Peta support langsung di model (mode Edit support): tiap segitiga diwarnai sesuai nasibnya —
 * support otomatis (oranye), dipaksa penguat (hijau), area penguat (hijau muda), dilarang penghalang (merah).
 * Perkiraan dari sudut permukaan; hasil pasti terlihat di pratinjau jalur setelah slice.
 */
class SupportMap(
    val geometry: MeshGeometry,
    val autoArea: Double,
    val enforcedArea: Double,
    val blockedArea: Double,
) {
    data class Key(
        val mesh: Mesh,
        val orientation: Orientation,
        val scalePercent: Double,
        val threshold: Int,
        val supportOn: Boolean,
        val marks: List<SupportMark>,
        val onPlateOnly: Boolean,
    )

    companion object {
        private const val BASE = 0
        private const val AUTO = 1
        private const val ENFORCED = 2
        private const val BLOCKED = 3
        private const val ENFORCE_ZONE = 4
        val COLORS = listOf(
            ModelColor(0xFF8D99AE.toInt(), "Model"),
            ModelColor(0xFFFF9F1C.toInt(), "Support otomatis"),
            ModelColor(0xFF2EE66B.toInt(), "Support penguat"),
            ModelColor(0xFFFF4D5E.toInt(), "Penghalang"),
            ModelColor(0xFFB7F5C9.toInt(), "Area penguat"),
        )
        /** Permukaan sedekat ini ke plat (mm) bertumpu di plat, tidak butuh support. */
        private const val ON_PLATE = 0.15

        /** Segitiga di dekat kuas dipecah sampai sisinya ≤ jari-jari/2 agar tanda tampil sebagai bulatan. */
        private const val MAX_SPLIT = 6

        fun build(k: Key, shown: MeshGeometry): SupportMap {
            val mesh = k.mesh
            val n = mesh.triangleCount
            val t = mesh.tris
            val r = k.orientation.matrix
            val s = k.scalePercent / 100.0
            val zMin = mesh.orientedBounds(k.orientation).minZ
            val cosT = cos(k.threshold * PI / 180)
            // Tanda di koordinat mesh: jari-jari kuas (mm tercetak) dibagi skala.
            val mk = k.marks
            val mr = DoubleArray(mk.size) { mk[it].radius / s }
            val minR = mr.minOrNull() ?: 0.0
            var out = FloatArray(if (mk.isEmpty()) t.size else t.size + 9 * 256)
            var ids = ByteArray(out.size / 9)
            var count = 0
            var autoA = 0.0; var enfA = 0.0; var blkA = 0.0

            fun emit(v: DoubleArray, id: Int) {
                if (count * 9 + 9 > out.size) {
                    out = out.copyOf(out.size * 2)
                    ids = ids.copyOf(out.size / 9)
                }
                for (q in 0 until 9) out[count * 9 + q] = v[q].toFloat()
                ids[count++] = id.toByte()
            }

            fun classify(v: DoubleArray): Int {
                val ux = v[3] - v[0]; val uy = v[4] - v[1]; val uz = v[5] - v[2]
                val wx = v[6] - v[0]; val wy = v[7] - v[1]; val wz = v[8] - v[2]
                val nx = uy * wz - uz * wy; val ny = uz * wx - ux * wz; val nz = ux * wy - uy * wx
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len < 1e-14) return BASE
                val down = -(r[6] * nx + r[7] * ny + r[8] * nz) / len
                val area = len / 2 * s * s
                val za = r[6] * v[0] + r[7] * v[1] + r[8] * v[2]
                val zb = r[6] * v[3] + r[7] * v[4] + r[8] * v[5]
                val zc = r[6] * v[6] + r[7] * v[7] + r[8] * v[8]
                val needs = (minOf(za, zb, zc) - zMin) * s > ON_PLATE
                var enf = false; var blk = false
                if (mk.isNotEmpty()) {
                    val gx = (v[0] + v[3] + v[6]) / 3; val gy = (v[1] + v[4] + v[7]) / 3; val gz = (v[2] + v[5] + v[8]) / 3
                    for (j in mk.indices) {
                        val dx = gx - mk[j].x; val dy = gy - mk[j].y; val dz = gz - mk[j].z
                        if (dx * dx + dy * dy + dz * dz <= mr[j] * mr[j]) if (mk[j].enforce) enf = true else blk = true
                    }
                }
                return when {
                    blk -> { if (needs && down > 0.05) blkA += area; BLOCKED }
                    enf && needs && down > 0.05 -> { enfA += area; ENFORCED }
                    enf -> ENFORCE_ZONE
                    k.supportOn && needs && down > cosT -> { autoA += area; AUTO }
                    else -> BASE
                }
            }

            /** Bola tanda memotong segitiga sebagian (bukan seluruhnya di dalam/luar)? */
            fun straddles(v: DoubleArray): Boolean {
                for (j in mk.indices) {
                    val m = mk[j]
                    val d = TriangleDistance.squared(v, m.x, m.y, m.z)
                    if (d > mr[j] * mr[j]) continue
                    var inside = true
                    for (q in 0..2) {
                        val dx = v[3 * q] - m.x; val dy = v[3 * q + 1] - m.y; val dz = v[3 * q + 2] - m.z
                        if (dx * dx + dy * dy + dz * dz > mr[j] * mr[j]) { inside = false; break }
                    }
                    if (!inside) return true
                }
                return false
            }

            fun split(v: DoubleArray, depth: Int) {
                val e = maxOf(dist(v, 0, 1), dist(v, 1, 2), dist(v, 2, 0))
                if (depth >= MAX_SPLIT || e <= minR / 2 || !straddles(v)) {
                    emit(v, classify(v))
                    return
                }
                val ab = mid(v, 0, 1); val bc = mid(v, 1, 2); val ca = mid(v, 2, 0)
                val a = doubleArrayOf(v[0], v[1], v[2]); val b = doubleArrayOf(v[3], v[4], v[5]); val c = doubleArrayOf(v[6], v[7], v[8])
                split(a + ab + ca, depth + 1)
                split(ab + b + bc, depth + 1)
                split(ca + bc + c, depth + 1)
                split(ab + bc + ca, depth + 1)
            }

            val v = DoubleArray(9)
            for (i in 0 until n) {
                for (q in 0 until 9) v[q] = t[i * 9 + q].toDouble()
                if (mk.isEmpty()) emit(v, classify(v)) else split(v.copyOf(), 0)
            }
            val tris = if (count * 9 == out.size) out else out.copyOf(count * 9)
            val colored = Mesh(mesh.name, tris, MeshColors(ids.copyOf(count), COLORS))
            val g = (if (count == n) Geometry.recolor(shown, colored) else null) ?: Geometry.mesh(colored)
            return SupportMap(g, autoA, enfA, blkA)
        }

        private fun dist(v: DoubleArray, a: Int, b: Int): Double {
            val dx = v[3 * a] - v[3 * b]; val dy = v[3 * a + 1] - v[3 * b + 1]; val dz = v[3 * a + 2] - v[3 * b + 2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        private fun mid(v: DoubleArray, a: Int, b: Int) =
            doubleArrayOf((v[3 * a] + v[3 * b]) / 2, (v[3 * a + 1] + v[3 * b + 1]) / 2, (v[3 * a + 2] + v[3 * b + 2]) / 2)
    }
}

/** Jarak titik ke segitiga (Ericson, Real-Time Collision Detection 5.1.5). */
internal object TriangleDistance {
    fun squared(v: DoubleArray, px: Double, py: Double, pz: Double): Double {
        val ax = v[0]; val ay = v[1]; val az = v[2]
        val abx = v[3] - ax; val aby = v[4] - ay; val abz = v[5] - az
        val acx = v[6] - ax; val acy = v[7] - ay; val acz = v[8] - az
        val apx = px - ax; val apy = py - ay; val apz = pz - az
        val d1 = abx * apx + aby * apy + abz * apz
        val d2 = acx * apx + acy * apy + acz * apz
        fun d2to(x: Double, y: Double, z: Double) = (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z)
        if (d1 <= 0 && d2 <= 0) return d2to(ax, ay, az)
        val bpx = px - v[3]; val bpy = py - v[4]; val bpz = pz - v[5]
        val d3 = abx * bpx + aby * bpy + abz * bpz
        val d4 = acx * bpx + acy * bpy + acz * bpz
        if (d3 >= 0 && d4 <= d3) return d2to(v[3], v[4], v[5])
        val vc = d1 * d4 - d3 * d2
        if (vc <= 0 && d1 >= 0 && d3 <= 0) {
            val w = d1 / (d1 - d3)
            return d2to(ax + w * abx, ay + w * aby, az + w * abz)
        }
        val cpx = px - v[6]; val cpy = py - v[7]; val cpz = pz - v[8]
        val d5 = abx * cpx + aby * cpy + abz * cpz
        val d6 = acx * cpx + acy * cpy + acz * cpz
        if (d6 >= 0 && d5 <= d6) return d2to(v[6], v[7], v[8])
        val vb = d5 * d2 - d1 * d6
        if (vb <= 0 && d2 >= 0 && d6 <= 0) {
            val w = d2 / (d2 - d6)
            return d2to(ax + w * acx, ay + w * acy, az + w * acz)
        }
        val va = d3 * d6 - d5 * d4
        if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            return d2to(v[3] + w * (v[6] - v[3]), v[4] + w * (v[7] - v[4]), v[5] + w * (v[8] - v[5]))
        }
        val denom = 1.0 / (va + vb + vc)
        val vv = vb * denom; val ww = vc * denom
        return d2to(ax + abx * vv + acx * ww, ay + aby * vv + acy * ww, az + abz * vv + acz * ww)
    }
}

/** Panel Edit support: pilih kuas, ukuran, lalu ketuk model; peta support tampil langsung di 3D. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportEditSection(vm: SlicerViewModel) {
    Spacer(Modifier.height(8.dp))
    Text("Edit support (lukis di model)", color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("support-brush")) {
        FilterChip(selected = vm.supportBrush == null, onClick = { vm.supportBrush = null }, label = { Text("Mati") }, colors = chipColors(SharxGreen))
        SupportBrush.entries.forEach { b ->
            FilterChip(
                selected = vm.supportBrush == b,
                onClick = {
                    vm.paintMode = null
                    vm.supportBrush = b
                },
                label = { Text(b.label) },
                colors = chipColors(
                    when (b) {
                        SupportBrush.ENFORCE -> SharxGreen
                        SupportBrush.BLOCK -> Coral
                        SupportBrush.ERASE -> TextMid
                    },
                ),
            )
        }
    }
    val marks = vm.supportMarks
    val enf = marks.count { it.enforce }
    val blk = marks.size - enf
    val brush = vm.supportBrush
    if (brush == null) {
        Text(
            if (marks.isEmpty()) "Nyalakan untuk menandai bagian model yang wajib/dilarang diberi support; peta support tampil langsung di 3D."
            else "$enf penguat, $blk penghalang tersimpan dan dipakai saat slice. Nyalakan untuk mengubah.",
            color = TextLow,
            fontSize = 11.sp,
        )
        return
    }
    Text(brush.note + " Ketuk model di tampilan 3D di atas.", color = if (brush == SupportBrush.BLOCK) Coral else SharxGreen, fontSize = 11.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Kuas", color = TextMid, fontSize = 12.sp, modifier = Modifier.width(44.dp))
        Slider(
            value = vm.supportRadius.toFloat(),
            onValueChange = { vm.supportRadius = (it * 2).roundToInt() / 2.0 },
            valueRange = SupportMark.RADIUS_RANGE.start.toFloat()..SupportMark.RADIUS_RANGE.endInclusive.toFloat(),
            colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
            modifier = Modifier.weight(1f),
        )
        Text("Ø ${f1(vm.supportRadius * 2)} mm", color = TextMid, fontSize = 12.sp, modifier = Modifier.width(76.dp))
    }
    // Legenda peta support.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SupportMap.COLORS.drop(1).forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(c.argb)))
                Spacer(Modifier.width(4.dp))
                Text(c.name, color = TextMid, fontSize = 11.sp)
            }
        }
    }
    val map = vm.supportMap
    Text(
        if (map == null) "Menghitung peta support…"
        else "Perkiraan permukaan bertumpu support: otomatis ${area(map.autoArea)}, penguat ${area(map.enforcedArea)}" +
            (if (map.blockedArea > 0) ", dicegah ${area(map.blockedArea)}" else "") + ". Hasil pasti terlihat di pratinjau jalur setelah slice.",
        color = TextLow,
        fontSize = 11.sp,
    )
    if (!vm.support.enabled) {
        Text("Support otomatis mati: hanya area penguat yang akan diberi support.", color = TextLow, fontSize = 11.sp)
    } else if (vm.support.enabled && vm.support.onPlateOnly && enf > 0) {
        Text("On build plate only aktif: penguat di atas permukaan model hanya diberi support bila bisa berdiri di plat.", color = TextLow, fontSize = 11.sp)
    }
    if (marks.isNotEmpty()) {
        Row {
            if (enf > 0) TextButton(onClick = { vm.clearSupportMarks(enforce = true) }) { Text("Hapus penguat ($enf)") }
            if (blk > 0) TextButton(onClick = { vm.clearSupportMarks(enforce = false) }) { Text("Hapus penghalang ($blk)") }
        }
    }
}

private fun f1(v: Double) = if (v == v.roundToInt().toDouble()) "${v.roundToInt()}" else "%.1f".format(v).replace('.', ',')

private fun area(mm2: Double) = if (mm2 >= 100) "${(mm2 / 100).roundToInt()} cm²" else "${mm2.roundToInt()} mm²"
