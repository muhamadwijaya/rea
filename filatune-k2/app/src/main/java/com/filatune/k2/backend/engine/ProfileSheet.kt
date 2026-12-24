package com.filatune.k2.backend.engine

import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.FanKind
import com.filatune.k2.backend.model.SpeedLine
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.HeatTarget
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.Origin
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.SeamMode
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.backend.model.WallGenerator
import com.filatune.k2.backend.model.nozzleLabel
import java.util.Locale

/**
 * Satu pengaturan di slicer.
 * [name] dan [value] memakai bahasa Inggris persis seperti di Creality Print; [desc] dan [note] berbahasa Indonesia.
 * [active] = false berarti nilai tidak berpengaruh selama fitur induknya mati.
 */
data class SheetRow(
    val name: String,
    val value: String,
    val desc: String,
    val visual: Visual,
    val origin: Origin,
    val note: String = "",
    val active: Boolean = true,
)

data class SheetGroup(val title: String, val rows: List<SheetRow>, val note: String = "")

data class SheetTab(val title: String, val groups: List<SheetGroup>, val note: String = "") {
    val rowCount get() = groups.sumOf { it.rows.size }
}

/**
 * Menyusun pohon pengaturan lengkap Creality Print (Process: Quality / Strength / Speed / Support /
 * Multifilament / Others, lalu profil Filament) dari [ProfileValues]. Mesin profil menentukan nilai yang bergantung
 * pada filamen × nozzle × opsi; nilai tetap di sini adalah bawaan profil K2 Pro atau rekomendasi yang tidak bergantung material.
 */
object ProfileSheet {

    fun build(v: ProfileValues): List<SheetTab> = Builder(v).tabs()

    fun chamberMode(temp: Int) = when {
        temp <= 0 -> "off"
        temp <= K2Pro.CHAMBER_FAN_ONLY_MAX -> "fan mode"
        else -> "heater on"
    }

    /** Teks siap salin/bagikan untuk satu profil. */
    fun shareText(result: ProfileResult): String = when (result) {
        is ProfileResult.Blocked -> buildString {
            appendLine("${result.filament.name} — ${result.option.label} — nozzle ${nozzleLabel(result.nozzle)} mm")
            appendLine("TIDAK DISARANKAN: ${result.reason}")
            appendLine("Alternatif: ${result.alternative}")
        }
        is ProfileResult.Ready -> buildString {
            val v = result.values
            appendLine("FilaTune K2 — setting untuk ${K2Pro.NAME}")
            appendLine("${v.filament.name} (${v.filament.brand}) · ${v.option.label} · nozzle ${nozzleLabel(v.nozzle)} mm")
            appendLine("Sumber dasar: ${v.filament.source.label}")
            for (tab in build(v)) {
                appendLine()
                appendLine("== ${tab.title} ==")
                for (group in tab.groups) {
                    appendLine("[${group.title}]")
                    for (row in group.rows) {
                        append("• ${row.name}: ${row.value}")
                        if (!row.active) append(" (tidak aktif)")
                        if (row.note.isNotEmpty()) append(" — ${row.note}")
                        appendLine()
                    }
                }
            }
            if (result.advice.isNotEmpty()) {
                appendLine()
                appendLine("[Catatan]")
                result.advice.forEach { appendLine("• ${it.text}") }
            }
            appendLine()
            append("Tidak berafiliasi dengan Creality. Selalu verifikasi dengan kalibrasi.")
        }
    }

    private class GroupBuilder {
        val rows = mutableListOf<SheetRow>()

        /** Nilai yang dipilih aplikasi untuk kombinasi ini. */
        fun set(name: String, value: String, visual: Visual, desc: String, note: String = "", origin: Origin = Origin.DERIVED, active: Boolean = true) {
            rows += SheetRow(name, value, desc, visual, origin, note, active)
        }

        /** Biarkan bawaan profil K2 Pro. */
        fun keep(name: String, value: String, visual: Visual, desc: String, note: String = "", active: Boolean = true) =
            set(name, value, visual, desc, note, Origin.DEFAULT, active)

        /** Nilai tidak berpengaruh selama fitur induknya mati. */
        fun idle(name: String, value: String, visual: Visual, desc: String, note: String = "") =
            set(name, value, visual, desc, note, Origin.DEFAULT, active = false)
    }

    private class TabBuilder {
        val groups = mutableListOf<SheetGroup>()
        fun group(title: String, note: String = "", block: GroupBuilder.() -> Unit) {
            groups += SheetGroup(title, GroupBuilder().apply(block).rows, note)
        }
    }

    private fun tab(title: String, note: String = "", block: TabBuilder.() -> Unit) =
        SheetTab(title, TabBuilder().apply(block).groups, note)

    private fun mm(x: Double) = String.format(Locale.US, "%.2f mm", x)
    private fun onOff(b: Boolean) = if (b) "On" else "Off"

    private class Builder(val v: ProfileValues) {
        val f = v.filament
        val t = f.traits
        val base = requireNotNull(f.base) { "Profil hanya dibangun untuk filamen yang bisa dicetak" }
        val src = if (f.source == DataSource.OFFICIAL) Origin.OFFICIAL else Origin.GENERIC
        val at04 = v.nozzle == 0.4
        val vase = v.spiralVase
        val petg = t.category == FilamentCategory.PETG
        val w = v.widths
        val s = v.speeds
        val a = v.accels
        val j = v.jerks
        val arachne = v.wallGenerator == WallGenerator.ARACHNE
        val pattern = v.infillPattern ?: InfillPattern.GYROID
        val layers = Visual.Layers(v.layerHeight, v.firstLayerHeight)
        val walls = Visual.Walls(v.walls, v.wallOrder)
        val infill = Visual.Infill(pattern, v.infillPercent.coerceAtLeast(5))
        val solid = Visual.Infill(InfillPattern.MONOTONIC, 100)
        val supportVisual = Visual.Support(tree = true, gapMm = v.support.topZ)
        fun from(same: Boolean) = if (same) src else Origin.DERIVED
        fun limitedNote(feature: String) = if (feature in v.limitedFeatures) "Diturunkan oleh MVS ${fmt(v.maxVolumetricSpeed)} mm³/s" else ""

        fun tabs() = listOf(quality(), strength(), speed(), support(), multifilament(), others(), filament())

        fun quality() = tab("Quality") {
            group("Layer height") {
                set("Layer height", mm(v.layerHeight), layers,
                    "Tebal setiap lapisan plastik. Makin kecil makin halus garis layernya dan makin detail, tetapi jumlah layer bertambah " +
                        "sehingga waktu cetak makin lama. Batas praktis sekitar 25–75% diameter nozzle.",
                    note = "Opsi ${v.option.label}")
                set("Initial layer height", mm(v.firstLayerHeight), layers.copy(focusFirst = true),
                    "Tebal layer pertama yang menempel ke plat. Dibuat lebih tebal agar lebih toleran terhadap plat yang tidak rata " +
                        "dan menempel lebih kuat.")
            }
            group("Line width", note = "Persentase dihitung dari diameter nozzle ${nozzleLabel(v.nozzle)} mm.") {
                fun lw(name: String, x: Double, desc: String) = set(name, mm(x), Visual.LineWidth(x, v.nozzle), desc,
                    note = "${(x / v.nozzle * 100).toInt()}% nozzle")
                lw("Default", w.default, "Lebar garis bawaan untuk fitur yang tidak diatur khusus. Umumnya 100–125% diameter nozzle.")
                lw("Initial layer", w.firstLayer, "Garis layer pertama dibuat lebih lebar agar lebih banyak plastik tertekan ke plat sehingga daya rekatnya naik.")
                lw("Outer wall", w.outerWall, "Lebar garis dinding terluar yang terlihat. Lebar mendekati diameter nozzle memberi permukaan dan detail paling rapi.")
                lw("Inner wall", w.innerWall, "Dinding dalam boleh lebih lebar untuk menambah kekuatan dan mempercepat cetak; tidak terlihat dari luar.")
                lw("Top surface", w.topSurface, "Lebar garis permukaan paling atas. Lebih sempit membuat permukaan atas lebih rapat dan halus.")
                lw("Sparse infill", w.sparseInfill, "Lebar garis infill (pengisi) jarang. Lebih lebar membuat infill lebih kaku dan lebih cepat dicetak.")
                lw("Internal solid infill", w.solidInfill, "Lebar garis isian padat di dalam model, mis. lapisan atap dan alas yang tertutup.")
                lw("Support", w.support, "Lebar garis struktur support. Garis lebih sempit membuat support lebih mudah dilepas.")
            }
            group("Seam") {
                set("Seam position", v.seam.label, Visual.Seam(v.seam),
                    "Titik awal/akhir setiap putaran dinding meninggalkan bekas kecil (seam). Aligned menyusunnya dalam satu garis lurus, " +
                        "Back menyembunyikannya di sisi belakang, Nearest memilih titik terdekat (paling cepat), Random menyebarkannya acak.",
                    note = if (vase) "Tidak dipakai di spiral vase (tanpa seam)" else if (v.seam == SeamMode.ALIGNED) "Back untuk silinder" else "",
                    active = !vase)
                set("Staggered inner seams", onOff(v.staggeredSeams), Visual.Seam(v.seam, staggered = true),
                    "Menggeser seam dinding dalam agar tidak bertumpuk tepat di belakang seam luar, sehingga tonjolan di garis seam berkurang.")
                set("Seam gap", "${v.seamGapPercent}%", Visual.Seam(v.seam),
                    "Memendekkan ujung putaran dinding sedikit (persen dari diameter nozzle) agar ujung tidak menumpuk menjadi benjolan. " +
                        "Terlalu besar meninggalkan celah di seam.", note = "Uji 4–10%")
                set("Scarf joint seam", "None", Visual.Seam(v.seam, scarf = true),
                    "Menyambung ujung dinding secara miring (landai) sehingga seam hampir tak terlihat. Contour hanya untuk dinding bulat/kontur, All untuk semua dinding.",
                    note = "Contour untuk model bulat/silinder", origin = Origin.DEFAULT)
                val scarf = Visual.Seam(v.seam, scarf = true)
                idle("Conditional scarf joint", "On", scarf, "Scarf hanya dipakai di dinding tanpa sudut tajam dan tanpa overhang; sudut tajam tetap memakai seam biasa.", "Berlaku jika scarf dipakai")
                idle("Conditional angle threshold", "155°", scarf, "Scarf dipakai bila sudut di titik seam lebih besar dari nilai ini (dinding hampir lurus atau melengkung).")
                idle("Conditional overhang threshold", "40%", scarf, "Scarf dilewati bila bagian dinding menggantung melebihi persentase lebar garis ini.")
                idle("Scarf joint speed", "100%", scarf, "Kecepatan saat mencetak bagian scarf, persen dari kecepatan dinding.")
                idle("Scarf start height", "0", scarf, "Tinggi awal tanjakan scarf; 0 berarti mulai dari dasar layer.")
                idle("Scarf around entire wall", "Off", scarf, "Tanjakan scarf mengelilingi seluruh dinding, bukan hanya di sekitar titik seam.")
                idle("Scarf length", "20 mm", scarf, "Panjang tanjakan scarf. Lebih panjang memberi transisi lebih halus.")
                idle("Scarf steps", "10", scarf, "Jumlah anak tangga ketinggian di sepanjang scarf.")
                idle("Scarf joint flow ratio", "1.0", scarf, "Pengali aliran pada bagian scarf untuk mengoreksi kelebihan atau kekurangan plastik.")
                idle("Scarf joint for inner walls", "On", scarf, "Scarf juga dipakai di dinding dalam.", "Berlaku jika scarf dipakai")
                val wipe = Visual.Retraction(v.retractLength, 0.0, wipe = true)
                keep("Role base wipe speed", "On", wipe, "Kecepatan wipe mengikuti kecepatan fitur yang baru dicetak, sehingga gerakan wipe menyatu dengan garis.")
                keep("Wipe speed", "80%", wipe, "Kecepatan gerakan wipe (menyeka ujung nozzle di atas garis) sebagai persen dari kecepatan travel.")
                set("Wipe on loops", onOff(!t.flexible), Visual.Seam(v.seam),
                    "Setelah menutup putaran dinding, nozzle bergerak sedikit ke dalam model untuk menyeka sisa lelehan sehingga seam lebih rapi.")
                keep("Wipe before external loop", "Off", wipe, "Mundur dan menyeka sebelum memulai dinding luar agar awal dinding luar tidak berlubang atau menggumpal.")
            }
            group("Precision") {
                keep("Slice gap closing radius", "0.049 mm", Visual.Resolution, "Celah di irisan model yang lebih kecil dari radius ini ditutup. Membantu model dengan mesh yang kurang rapat.")
                keep("Resolution", "0.012 mm", Visual.Resolution, "Titik jalur yang lebih rapat dari nilai ini digabung untuk memperkecil G-code tanpa mengubah bentuk yang terlihat.")
                keep("Arc fitting", "Off", Visual.Resolution, "Mengubah rangkaian garis pendek menjadi perintah busur G2/G3. Di firmware Klipper K2 Pro biasanya tidak memberi keuntungan.")
                keep("X-Y hole compensation", "0 mm", Visual.HoleCompensation,
                    "Memperbesar (+) atau memperkecil (−) lubang vertikal. Lubang hasil cetak biasanya sedikit lebih kecil dari desain.", "0.05–0.10 jika lubang kekecilan")
                keep("X-Y contour compensation", "0 mm", Visual.HoleCompensation, "Memperbesar atau memperkecil kontur luar model untuk mengoreksi ukuran luar.")
                set("Elephant foot compensation", mm(v.elephantFoot), Visual.ElephantFoot(v.elephantFoot),
                    "Menyusutkan layer pertama sedikit ke dalam, karena layer pertama yang ditekan ke plat cenderung melebar seperti kaki gajah.")
                keep("Elephant foot compensation layers", "1", Visual.ElephantFoot(v.elephantFoot), "Jumlah layer awal yang ikut dikompensasi, mengecil bertahap.")
                set("Precise wall", "On", walls, "Mengatur jarak dinding luar dan dalam agar ukuran luar lebih akurat dan dinding luar lebih rata.")
                keep("Convert holes to polyholes", "Off", Visual.HoleCompensation, "Mengubah lubang bulat menjadi poligon (polyhole) agar diameter lubang vertikal lebih presisi, mis. untuk baut dan pin.")
                idle("Polyhole detection margin", "0.01 mm", Visual.HoleCompensation, "Toleransi untuk mengenali lubang yang hampir bulat sebagai lubang.")
                idle("Polyhole twist", "On", Visual.HoleCompensation, "Memutar poligon setiap layer agar lubang lebih bulat.")
                keep("Precise Z height", "Off", layers, "Menyesuaikan tinggi layer terakhir agar tinggi total model persis sesuai desain.")
            }
            group("Ironing", note = if (v.ironing == null) "Biarkan mati pada cetakan pertama." else "Ironing aktif untuk permukaan atas datar.") {
                val iron = v.ironing
                val on = iron != null
                set("Ironing type", if (on) "Topmost surface" else "No ironing", Visual.Ironing,
                    "Setelah permukaan atas dicetak, nozzle panas lewat lagi dengan aliran sangat kecil untuk meratakan dan mengilapkan permukaan. Menambah waktu cetak.",
                    note = when {
                        on -> "Matikan untuk model tanpa permukaan atas datar"
                        petg -> "PETG mudah menempel di nozzle; Topmost surface hanya jika atasnya datar"
                        else -> "Topmost surface untuk permukaan atas datar"
                    })
                fun ir(name: String, value: String, desc: String) = set(name, value, Visual.Ironing, desc, origin = Origin.DEFAULT, active = on)
                ir("Ironing pattern", "Rectilinear", "Pola gerakan ironing. Rectilinear bolak-balik lurus; Concentric mengikuti kontur.")
                ir("Ironing speed", "${iron?.speed ?: 30} mm/s", "Kecepatan nozzle saat ironing; lebih lambat hasilnya lebih rata.")
                ir("Ironing flow", "${iron?.flowPercent ?: 10}%", "Jumlah plastik yang dikeluarkan saat ironing (persen dari normal) untuk mengisi celah halus.")
                ir("Ironing line spacing", mm(iron?.spacing ?: 0.1), "Jarak antargaris ironing. Lebih rapat lebih halus tetapi lebih lama.")
                ir("Ironing angle", "-1", "Arah ironing; -1 berarti otomatis tegak lurus garis permukaan atas.")
            }
            group("Wall generator", note = "Parameter di bawah Wall generator hanya berlaku untuk Arachne.") {
                set("Wall generator", v.wallGenerator.label, Visual.WallGen(arachne),
                    "Cara slicer membagi dinding menjadi garis. Classic memakai lebar garis tetap (konsisten). Arachne mengubah lebar garis " +
                        "sehingga dinding tipis, teks kecil, dan sudut sempit terisi penuh tanpa celah.",
                    note = if (arachne) "Arachne untuk detail halus & dinding tipis" else "Arachne untuk teks kecil atau dinding tipis")
                fun ar(name: String, value: String, desc: String) = set(name, value, Visual.WallGen(true), desc, origin = Origin.DEFAULT, active = arachne)
                ar("Wall transitioning threshold angle", "10°", "Sudut minimum agar Arachne membuat transisi jumlah garis pada bagian yang menyempit.")
                ar("Wall transitioning filter margin", "25%", "Mencegah transisi bolak-balik pada bagian yang ketebalannya hampir sama.")
                ar("Wall transition length", "100%", "Panjang daerah transisi saat jumlah garis dinding berubah, persen dari diameter nozzle.")
                ar("Wall distribution count", "1", "Jumlah dinding (dihitung dari tengah) yang menyerap perubahan lebar garis.")
                ar("First layer minimum wall width", "85%", "Lebar garis terkecil yang boleh dibuat di layer pertama.")
                ar("Minimum wall width", "85%", "Lebar garis minimum untuk fitur tipis; bagian yang lebih tipis digabung menjadi satu garis lebih lebar.")
                ar("Minimum feature size", "25%", "Fitur lebih tipis dari nilai ini (persen nozzle) diabaikan; di atasnya dipertebal sampai lebar minimum.")
                ar("Minimum wall length", "0.5", "Potongan dinding yang lebih pendek dari nilai ini tidak dicetak untuk menghindari gumpalan kecil.")
            }
            group("Walls and surfaces") {
                set("Walls printing order", v.wallOrder.label, walls,
                    "Urutan cetak dinding. Inner/Outer: dinding dalam dulu, permukaan luar rapi dan overhang aman. Outer/Inner: ukuran luar paling akurat. " +
                        "Inner/Outer/Inner: dinding luar diapit, akurat dan tetap baik untuk overhang (perlu ≥ 3 dinding).")
                keep("Print infill first", "Off", Visual.Walls(v.walls, v.wallOrder, infillFirst = true),
                    "Mencetak infill sebelum dinding. Dinding lebih kuat menempel, tetapi pola infill bisa tercetak di permukaan luar.")
                keep("Wall loop direction", "Auto", walls, "Arah putaran dinding (searah atau berlawanan jarum jam). Auto mengikuti bawaan slicer.")
                keep("Flow ratio", "1.0", Visual.Flow(1.0), "Pengali aliran tingkat proses yang dikalikan dengan flow ratio filamen. Biarkan 1.0 dan kalibrasi di profil filamen.")
                keep("Top surface flow ratio", "1.0", Visual.Flow(1.0), "Pengali aliran khusus permukaan atas. Turunkan sedikit bila permukaan atas menggumpal atau bergelombang.", "0.97 jika menggumpal")
                keep("Bottom surface flow ratio", "1.0", Visual.Flow(1.0), "Pengali aliran untuk permukaan bawah yang menyentuh plat.")
                keep("Only one wall on top surfaces", "On", Visual.Walls(1, v.wallOrder),
                    "Permukaan atas hanya memakai satu dinding sehingga ada ruang lebih banyak untuk garis permukaan atas yang rapi.")
                keep("One wall threshold", "300%", Visual.Walls(1, v.wallOrder), "Permukaan atas yang lebih sempit dari nilai ini tetap memakai dinding penuh.")
                keep("Only one wall on first layer", "Off", Visual.Walls(1, v.wallOrder), "Layer pertama hanya satu dinding agar lebih banyak garis padat yang menempel ke plat.")
                set("Avoid crossing wall", "On", Visual.Travel(avoidWalls = true),
                    "Gerakan travel memutar di dalam model alih-alih melewati dinding, sehingga stringing dan bekas di permukaan luar berkurang.")
                keep("Avoid crossing wall: max detour length", "0", Visual.Travel(avoidWalls = true), "Batas panjang jalan memutar; 0 berarti tanpa batas.", "0 = tanpa batas")
                keep("Small area flow compensation", "Off", Visual.Flow(0.9), "Mengurangi aliran pada area infill yang sangat kecil untuk mencegah penumpukan plastik.")
                idle("Flow compensation model", "Default", Visual.Flow(0.9), "Kurva koreksi aliran untuk area kecil; hanya dipakai bila kompensasi aktif.")
                set("Smoothing wall speed along Z", "On", Visual.Speed(s.outerWall),
                    "Menghaluskan perubahan kecepatan dinding antarlayer agar tekstur dinding seragam (fitur Creality Print).")
            }
            group("Bridging") {
                set("Bridge flow ratio", fmt(v.bridgeFlow), Visual.Bridge,
                    "Aliran saat mencetak jembatan (bagian melayang di antara dua tumpuan). Sedikit di bawah 1 membuat garis lebih tipis dan kencang sehingga tidak melendut.")
                keep("Internal bridge flow ratio", "1.0", Visual.Bridge, "Aliran untuk jembatan di dalam model, yaitu di atas infill jarang.")
                keep("Bridge density", "100%", Visual.Bridge, "Kerapatan garis jembatan. Di bawah 100% memberi celah udara agar garis lebih cepat dingin.")
                keep("Thick bridges", "Off", Visual.Bridge, "Jembatan dicetak dengan garis setebal nozzle: lebih andal, tetapi lebih mudah melendut dan permukaannya kasar.")
                keep("Thick internal bridges", "On", Visual.Bridge, "Garis tebal untuk jembatan internal agar permukaan atas di atas infill lebih rapat.")
                keep("Don't filter out small internal bridges", "Filter", Visual.Bridge, "Menentukan apakah jembatan internal kecil tetap dibuat. Filter membuang yang tidak perlu agar cetak lebih cepat.")
                keep("Bridge counterbore holes", "None", Visual.HoleCompensation, "Membuat jembatan di lubang counterbore (lubang bertingkat untuk kepala baut) agar bisa dicetak tanpa support.")
            }
            group("Overhangs") {
                keep("Detect overhang wall", "On", Visual.Overhang(45), "Mendeteksi dinding yang menggantung lalu memperlambat cetak dan menambah kipas di bagian itu.")
                keep("Make overhangs printable", "Off", Visual.Overhang(55), "Mengubah geometri overhang curam menjadi miring agar bisa dicetak tanpa support. Bentuk model ikut berubah.")
                idle("Maximum angle", "55°", Visual.Overhang(55), "Sudut overhang maksimum yang dipertahankan saat Make overhangs printable aktif.")
                idle("Hole area", "0", Visual.HoleCompensation, "Lubang dengan luas lebih kecil dari ini ikut diisi saat overhang dibuat bisa dicetak.")
                keep("Extra perimeters on overhangs", "Off", Visual.Overhang(50), "Menambah dinding ekstra di bawah overhang untuk menopangnya.")
                keep("Reverse on odd", "Off", Visual.Overhang(50), "Membalik arah dinding di layer ganjil agar overhang tidak melengkung ke satu arah.")
                idle("Reverse only internal perimeters", "Off", Visual.Overhang(50), "Pembalikan arah hanya untuk dinding dalam.")
                idle("Reverse threshold", "50%", Visual.Overhang(50), "Pembalikan arah hanya bila overhang melebihi persentase lebar garis ini.")
                keep("Overhang optimization", "Off", Visual.Overhang(50), "Optimasi jalur tambahan Creality Print untuk area overhang.")
            }
        }

        fun strength() = tab("Strength") {
            group("Walls") {
                set("Wall loops", "${v.walls}", walls,
                    "Jumlah garis dinding (perimeter). Dinding adalah penyumbang kekuatan terbesar: menambah satu dinding lebih efektif daripada menaikkan infill.",
                    note = "≈ ${fmt(round2(w.outerWall + (v.walls - 1) * w.innerWall))} mm tebal dinding" + if (v.option != ResultOption.STRONG && !vase) " · 4 untuk part fungsional" else "")
                keep("Embedding the wall into the infill", "Off", walls, "Menanamkan sebagian dinding ke infill supaya ikatan dinding dan infill lebih kuat.")
                set("Alternate extra wall", onOff(v.alternateExtraWall), Visual.Walls(v.walls + 1, v.wallOrder),
                    "Menambah satu dinding ekstra di layer berselang-seling sehingga infill terkunci ke dinding dan part lebih kuat.")
                keep("Detect thin wall", "Off", Visual.WallGen(false), "Mendeteksi dinding yang terlalu tipis untuk dua garis lalu mencetaknya dengan satu garis (mode Classic).",
                    "On jika dinding tipis hilang di preview")
            }
            group("Top/bottom shells") {
                val shells = Visual.Shells(v.topLayers, v.bottomLayers)
                set("Top surface pattern", InfillPattern.MONOTONIC_LINE.label, Visual.Infill(InfillPattern.MONOTONIC_LINE, 100),
                    "Pola garis permukaan atas. Monotonic mencetak garis searah sehingga pantulan cahaya seragam dan permukaan tampak rata.")
                set("Top shell layers", "${v.topLayers}", shells,
                    "Jumlah layer padat di atas infill. Terlalu sedikit membuat permukaan atas berlubang atau infill terlihat (pillowing).",
                    note = if (vase) "Spiral vase tanpa atap" else "≈ ${fmt(round2(v.topLayers * v.layerHeight))} mm")
                set("Top shell thickness", mm(v.topShellMm), shells, "Tebal minimum atap. Jika jumlah layer × tinggi layer kurang dari ini, slicer menambah layer.", active = !vase)
                set("Bottom surface pattern", InfillPattern.MONOTONIC.label, solid, "Pola garis permukaan bawah yang menempel ke plat.")
                set("Bottom shell layers", "${v.bottomLayers}", shells, "Jumlah layer padat di bawah infill (alas model).",
                    note = "≈ ${fmt(round2(v.firstLayerHeight + (v.bottomLayers - 1) * v.layerHeight))} mm")
                set("Bottom shell thickness", mm(v.bottomShellMm), shells, "Tebal minimum alas; slicer menambah layer bila belum tercapai.")
                keep("Top/Bottom solid infill/wall overlap", "25%", Visual.WallOverlap(25), "Tumpang tindih garis padat atas/bawah dengan dinding agar tidak ada celah di tepi permukaan.")
            }
            group("Infill", note = "Parameter skin, skeleton, dan lattice hanya berlaku untuk pola Locked Zag atau Lateral Lattice.") {
                set("Sparse infill density", "${v.infillPercent}%", infill,
                    "Persentase isi bagian dalam model. 10–20% untuk display, 25–40% untuk part fungsional; di atas 50% jarang perlu karena dinding lebih berpengaruh.",
                    note = if (vase) "Spiral vase tanpa infill" else if (v.option != ResultOption.STRONG) "25–40% untuk part fungsional" else "")
                idle("Start sparse infill density", "${v.infillPercent}%", infill, "Kepadatan awal untuk infill bertingkat (gradual).")
                idle("End sparse infill density", "${v.infillPercent}%", infill, "Kepadatan akhir untuk infill bertingkat.")
                idle("Gradual direction", "Default", infill, "Arah perubahan kepadatan infill bertingkat.")
                keep("AI infill", "Off", infill, "Creality Print menganalisis model dan mengatur kepadatan infill per area secara otomatis.")
                set("Sparse infill pattern", v.infillPattern?.label ?: "—", infill,
                    pattern.summary + " Buka Galeri pola infill untuk membandingkan semua pola.",
                    note = when {
                        vase -> "Spiral vase tanpa infill"
                        petg -> "Gyroid: garis tidak bersilang dalam satu layer, nozzle tidak menyeret PETG"
                        t.flexible -> "Gyroid: lentur merata, tidak bersilang"
                        else -> ""
                    }, active = !vase)
                keep("Sparse infill anchor length", "400%", infill, "Panjang garis infill yang menyambung ke dinding (jangkar) agar infill terikat ke dinding.")
                keep("Maximum length of the infill anchor", "20 mm", infill, "Batas maksimum jangkar infill: ujung garis infill disambung sepanjang dinding agar tidak lepas.")
                set("Internal solid infill pattern", InfillPattern.MONOTONIC.label, solid, "Pola isian padat di dalam model. Monotonic memberi permukaan atas yang lebih rata di atasnya.")
                set("Apply gap fill", "Top and bottom surfaces", Visual.LineWidth(w.default * 0.6, v.nozzle),
                    "Mengisi celah sempit yang tidak muat garis normal. Membatasi ke permukaan atas & bawah menghemat waktu dan mengurangi getaran.")
                keep("Filter out tiny gaps", "0", Visual.LineWidth(w.default * 0.6, v.nozzle), "Celah lebih kecil dari ini tidak diisi.")
                set("Infill/Wall overlap", "${v.infillWallOverlap}%", Visual.WallOverlap(v.infillWallOverlap), "Tumpang tindih infill dengan dinding agar infill terikat kuat ke dinding.")
                keep("Anchor solid infill by X mm", "Default", solid, "Panjang jangkar infill padat ke dinding.")
                keep("Fill multiline", "1", Visual.LineWidth(w.sparseInfill, v.nozzle), "Setiap garis infill dicetak sebagai beberapa garis berdampingan; 1 berarti normal.")
                val lattice = Visual.Infill(InfillPattern.CROSS_HATCH, v.infillPercent.coerceAtLeast(5))
                idle("Skin infill pattern", "Default", lattice, "Pola kulit infill di dekat dinding (Locked Zag).")
                idle("Skeleton infill pattern", "Default", lattice, "Pola rangka infill di bagian tengah (Locked Zag).")
                idle("Skin infill density", "25%", lattice, "Kepadatan kulit (skin) pola Locked Zag: bagian infill yang menempel ke dinding agar sisi model tetap kokoh.")
                idle("Skeleton infill density", "25%", lattice, "Kepadatan rangka (skeleton) pola Locked Zag: struktur utama yang memberi kekakuan di bagian dalam.")
                idle("Infill lock depth", "1 mm", lattice, "Kedalaman penguncian antara kulit dan rangka infill.")
                idle("Skin infill depth", "2 mm", lattice, "Tebal kulit infill diukur dari dinding ke dalam; makin tebal makin kaku tetapi makin berat.")
                idle("Skin line width", "Default", lattice, "Lebar garis kulit infill Locked Zag; lebih lebar memperkuat ikatan antar garis.")
                idle("Skeleton line width", "Default", lattice, "Lebar garis rangka infill Locked Zag; lebih lebar membuat rangka lebih kaku.")
                keep("Infill rotate step", "0°", infill, "Memutar arah infill setiap layer sebesar sudut ini; 0 berarti arah tetap sesuai pola.")
                keep("Symmetric infill y axis", "Off", infill, "Membuat pola infill simetris terhadap sumbu Y model.")
                keep("Infill shift step", "Default", infill, "Pergeseran pola infill setiap layer (untuk pola tertentu).")
                idle("Lateral lattice angle 1", "-45°", lattice, "Sudut set garis pertama pada pola Lateral Lattice.")
                idle("Lateral lattice angle 2", "45°", lattice, "Sudut set garis kedua pada pola Lateral Lattice.")
                idle("Infill overhang angle", "60°", Visual.Overhang(60), "Sudut overhang di dalam infill Lateral Lattice.")
            }
            group("Advanced") {
                keep("Sparse infill direction", "45°", infill, "Sudut dasar garis infill jarang terhadap sumbu X.")
                keep("Solid infill direction", "45°", solid, "Sudut dasar garis infill padat.")
                keep("Rotate solid infill direction", "On", solid, "Arah infill padat diputar 90° setiap layer agar saling mengunci.")
                keep("Bridge infill direction", "0", Visual.Bridge, "Arah garis jembatan; 0 berarti otomatis memilih bentang terpendek.")
                keep("Minimum sparse infill threshold", "15 mm²", solid, "Area infill jarang yang lebih kecil dari ini diganti infill padat agar tidak lemah.")
                set("Infill combination", onOff(v.infillCombination), layers,
                    "Mencetak infill setebal dua layer sekaligus untuk mempercepat cetak; dinding tetap memakai layer tipis.",
                    note = if (v.infillCombination) "Hemat waktu di opsi cepat" else "")
                keep("Detect narrow internal solid infill", "On", Visual.Infill(InfillPattern.CONCENTRIC, 100), "Area padat yang sempit diisi pola konsentris agar tidak ada banyak gerakan pendek.")
                keep("Ensure vertical shell thickness", "All", Visual.Shells(v.topLayers, v.bottomLayers), "Menambah infill padat di dinding miring agar ketebalan cangkang tetap terjaga.")
            }
        }

        fun speed() = tab("Speed", note = "Kecepatan otomatis dibatasi MVS: v ≤ ${fmt(v.maxVolumetricSpeed)} ÷ (layer × lebar garis).") {
            group("Initial layer speed") {
                set("Initial layer", "${s.firstLayer} mm/s", Visual.Speed(s.firstLayer, SpeedLine.FIRST_LAYER), "Kecepatan dinding layer pertama. Lambat agar plastik menempel kuat ke plat.", limitedNote("layer pertama"))
                set("Initial layer infill", "${s.firstLayerInfill} mm/s", Visual.Speed(s.firstLayerInfill, SpeedLine.FIRST_LAYER_INFILL), "Kecepatan isian padat layer pertama.", limitedNote("infill layer pertama"))
                keep("Initial layer travel speed", "100%", Visual.Speed(s.travel, SpeedLine.TRAVEL), "Kecepatan travel di layer pertama, persen dari travel normal.")
                set("Number of slow layers", "${v.slowLayers}", layers, "Kecepatan dinaikkan bertahap dari kecepatan layer pertama ke kecepatan normal selama sekian layer.")
            }
            group("Other layers speed") {
                set("Outer wall", "${s.outerWall} mm/s", Visual.Speed(s.outerWall, SpeedLine.OUTER_WALL),
                    "Dinding luar menentukan tampilan. Lebih lambat membuat permukaan lebih halus dan ringing/ghosting berkurang.",
                    limitedNote("dinding luar").ifEmpty { "Turunkan bila masih terlihat ghosting" })
                set("Inner wall", "${s.innerWall} mm/s", Visual.Speed(s.innerWall, SpeedLine.INNER_WALL), "Dinding dalam tidak terlihat sehingga boleh lebih cepat dari dinding luar.", limitedNote("dinding dalam"))
                keep("Small perimeters", "50%", Visual.Speed(s.outerWall / 2), "Dinding pada lingkaran atau fitur kecil diperlambat (persen dari dinding luar) agar sempat dingin dan rapi.")
                keep("Small perimeters threshold", "6.5 mm", Visual.Speed(s.outerWall / 2), "Fitur dengan radius lebih kecil dari ini dianggap kecil.")
                set("Sparse infill", "${s.sparseInfill} mm/s", Visual.Speed(s.sparseInfill, SpeedLine.SPARSE_INFILL), "Infill tidak terlihat; kecepatannya dibatasi MVS agar plastik tetap meleleh sempurna.", limitedNote("infill"))
                set("Internal solid infill", "${s.solidInfill} mm/s", Visual.Speed(s.solidInfill, SpeedLine.SOLID_INFILL), "Kecepatan isian padat di dalam model.", limitedNote("infill padat"))
                set("Top surface", "${s.topSurface} mm/s", Visual.Speed(s.topSurface, SpeedLine.TOP_SURFACE), "Permukaan atas terlihat; lebih lambat memberi garis yang rata dan rapat.", limitedNote("permukaan atas"))
                set("Gap infill", "${s.gapFill} mm/s", Visual.Speed(s.gapFill), "Kecepatan mengisi celah sempit di antara dinding.")
                set("Support", "${s.support} mm/s", Visual.Speed(s.support, SpeedLine.SUPPORT), "Kecepatan mencetak badan support. Support tidak perlu rapi sehingga boleh lebih cepat dari dinding.", limitedNote("support"))
                set("Support interface", "${s.supportInterface} mm/s", Visual.Speed(s.supportInterface, SpeedLine.SUPPORT_INTERFACE), "Lapisan antarmuka yang menyentuh model dicetak lebih lambat agar permukaan bawah model rapi.")
            }
            group("Overhang speed") {
                val o = v.overhangSpeeds
                keep("Slow down for overhang", "On", Visual.Overhang(50), "Memperlambat dinding yang menggantung sehingga plastik sempat dingin sebelum melendut.")
                keep("Classic mode", "Off", Visual.Overhang(50), "Mode lama: satu kecepatan untuk semua overhang. Off memakai kecepatan bertingkat menurut persentase overhang.")
                keep("Slow down for curled perimeters", "On", Visual.Overhang(60), "Memperlambat di area yang diprediksi melengkung naik (curl) agar nozzle tidak menabrak.")
                set("Overhang 10–25%", "${o.from10to25} mm/s", Visual.Overhang(25), "Kecepatan saat 10–25% lebar garis menggantung tanpa tumpuan.")
                set("Overhang 25–50%", "${o.from25to50} mm/s", Visual.Overhang(40), "Kecepatan saat 25–50% lebar garis menggantung.")
                set("Overhang 50–75%", "${o.from50to75} mm/s", Visual.Overhang(55), "Kecepatan saat 50–75% lebar garis menggantung.")
                set("Overhang 75–100%", "${o.from75to100} mm/s", Visual.Overhang(65), "Kecepatan saat 75–100% lebar garis menggantung.")
                set("Overhang 100%", "${o.full} mm/s", Visual.Overhang(75), "Kecepatan untuk garis yang sepenuhnya menggantung tanpa tumpuan.")
                set("Bridge (external)", "${s.bridge} mm/s", Visual.Bridge, "Kecepatan jembatan di luar model. Lambat dengan kipas penuh agar garis kencang dan tidak melendut.")
                keep("Bridge (internal)", "150%", Visual.Bridge, "Kecepatan jembatan di dalam model, persen dari jembatan luar.")
                keep("Smooth speed discontinuity area", "On", Visual.Speed(s.outerWall), "Menghaluskan perubahan kecepatan mendadak antara overhang dan dinding normal agar tidak muncul garis bekas.")
                keep("Smooth coefficient", "Default", Visual.Speed(s.outerWall), "Seberapa kuat penghalusan perubahan kecepatan.")
            }
            group("Travel speed") {
                set("Travel", "${s.travel} mm/s", Visual.Speed(s.travel, SpeedLine.TRAVEL), "Kecepatan bergerak tanpa mencetak. Lebih cepat mempersingkat waktu dan mengurangi stringing.")
            }
            group("Acceleration") {
                set("Normal printing", "${a.normal} mm/s²", Visual.Acceleration(a.normal),
                    "Akselerasi bawaan untuk gerakan yang tidak diatur khusus. Akselerasi tinggi mempersingkat waktu tetapi menambah getaran (ringing).")
                set("Outer wall", "${a.outerWall} mm/s²", Visual.Acceleration(a.outerWall, label = "dinding luar"), "Akselerasi rendah di dinding luar mengurangi ringing/ghosting di permukaan.")
                set("Inner wall", "${a.innerWall} mm/s²", Visual.Acceleration(a.innerWall, label = "dinding dalam"), "Akselerasi dinding dalam. Tidak terlihat dari luar sehingga boleh lebih tinggi dari dinding luar.")
                keep("Bridge", "50%", Visual.Acceleration(a.outerWall / 2), "Akselerasi jembatan, persen dari akselerasi dinding luar.")
                set("Sparse infill", "${a.sparseInfill} mm/s²", Visual.Acceleration(a.sparseInfill, label = "infill"), "Infill tidak terlihat sehingga boleh memakai akselerasi tinggi.")
                keep("Internal solid infill", "100%", Visual.Acceleration(a.normal), "Akselerasi infill padat, persen dari akselerasi normal.")
                set("Initial layer", "${a.firstLayer} mm/s²", Visual.Acceleration(a.firstLayer, label = "layer pertama"), "Akselerasi rendah di layer pertama agar garis tidak tertarik lepas dari plat.")
                set("Top surface", "${a.topSurface} mm/s²", Visual.Acceleration(a.topSurface, label = "permukaan atas"), "Akselerasi permukaan atas; rendah agar garis atas rata.")
                set("Travel", "${a.travel} mm/s²", Visual.Acceleration(a.travel, label = "travel"), "Akselerasi travel; tinggi agar perpindahan singkat dan plastik tidak sempat menetes.")
                set("Initial layer travel", "${a.firstLayerTravel} mm/s²", Visual.Acceleration(a.firstLayerTravel), "Akselerasi travel di layer pertama, lebih rendah agar garis yang baru menempel tidak terganggu.")
                keep("Enable accel_to_decel", "On", Visual.Acceleration(a.normal, v.decelPercent), "Membatasi perlambatan Klipper sebagai persentase akselerasi sehingga gerakan zig-zag pendek lebih halus.")
                set("accel_to_decel", "${v.decelPercent}%", Visual.Acceleration(a.normal, v.decelPercent), "Persentase akselerasi yang dipakai untuk perlambatan.")
                keep("Travel short distance acceleration", "Default", Visual.Acceleration(a.travel / 2), "Akselerasi untuk travel jarak pendek.")
                keep("Travel short distance threshold", "Default", Visual.Acceleration(a.travel / 2), "Batas jarak yang dianggap travel pendek.")
            }
            group("Jerk (XY)", note = "Jerk di Klipper setara square corner velocity: kecepatan yang boleh berubah seketika di sudut.") {
                fun jk(name: String, x: Int, desc: String) = set(name, "$x mm/s", Visual.Jerk(x), desc)
                jk("Default", j.default, "Jerk bawaan. Rendah membuat sudut lebih rapi tanpa getaran; tinggi membuat cetak lebih cepat.")
                jk("Outer wall", j.outerWall, "Jerk rendah di dinding luar agar sudut tajam tanpa ringing.")
                jk("Inner wall", j.innerWall, "Jerk dinding dalam; boleh sedikit lebih tinggi dari dinding luar karena tidak terlihat.")
                jk("Infill", j.infill, "Infill tidak terlihat sehingga jerk boleh lebih tinggi.")
                jk("Top surface", j.topSurface, "Jerk permukaan atas; rendah agar garis atas tetap lurus dan rata.")
                jk("Initial layer", j.firstLayer, "Jerk layer pertama; rendah agar garis tidak tertarik lepas.")
                jk("Travel", j.travel, "Jerk saat travel. Lebih tinggi mempercepat perpindahan tetapi menambah getaran rangka.")
            }
            group("Advanced") {
                keep("Extrusion rate smoothing", "0", Visual.PressureAdvance(v.pressureAdvance),
                    "Membatasi perubahan laju ekstrusi mendadak saat kecepatan berubah. 0 berarti mati; pressure advance sudah menangani di K2 Pro.", "0 = mati")
                idle("Smoothing segment length", "3", Visual.PressureAdvance(v.pressureAdvance), "Panjang segmen untuk penghalusan laju ekstrusi.")
                keep("Material shortage recovery after overhang", "Off", Visual.Overhang(60), "Menambah plastik sesaat setelah overhang untuk mengganti tekanan yang berkurang.")
                keep("Safe acceleration after overhang", "Default", Visual.Acceleration(a.outerWall), "Akselerasi aman setelah keluar dari area overhang.")
                keep("Safe speed after overhang", "Default", Visual.Speed(s.outerWall), "Kecepatan aman setelah keluar dari area overhang.")
                keep("Weight limit speed and acceleration", "Default", Visual.Acceleration(a.normal), "Menurunkan kecepatan dan akselerasi untuk model yang berat.")
                keep("Height limit speed and acceleration", "Default", Visual.Acceleration(a.normal), "Menurunkan kecepatan dan akselerasi untuk model tinggi yang mudah goyang.")
            }
        }

        fun support() = tab("Support", note = "Nyalakan support hanya bila model membutuhkannya.") {
            group("Support") {
                set("Enable support", "Off", supportVisual, "Membuat struktur penopang di bawah bagian yang menggantung atau melayang.",
                    note = "On jika ada bagian menggantung", origin = Origin.DEFAULT)
                set("Type", "Tree (auto)", supportVisual,
                    "Tree: cabang seperti pohon, hemat material dan mudah dilepas, cocok untuk model organik. Normal: kolom grid di bawah seluruh overhang, kokoh untuk bidang datar.",
                    note = "Normal (auto) untuk bidang datar lebar")
                keep("Style", "Default", supportVisual, "Gaya struktur support (Grid/Snug untuk Normal, Organic/Slim/Strong/Hybrid untuk Tree).")
                keep("Threshold angle", "30°", Visual.Overhang(60),
                    "Permukaan yang kemiringannya kurang dari sudut ini terhadap bidang datar (horizontal) diberi support. Lebih besar = lebih banyak support.",
                    "30° dari horizontal = 60° dari vertikal")
                keep("On build plate only", "Off", supportVisual, "Support hanya tumbuh dari plat, tidak dari atas permukaan model.", "On jika support cukup dari plat saja")
                keep("Support critical regions only", "Off", supportVisual, "Hanya membuat support untuk area kritis seperti ujung tajam dan kantilever.")
                keep("Remove small overhangs", "On", supportVisual, "Overhang kecil yang masih bisa dicetak tanpa support tidak diberi support.")
            }
            group("Raft") {
                keep("Raft layers", "0", Visual.Raft, "Jumlah lapisan rakit di bawah model. Raft membantu alas kecil/material mudah melengkung, tetapi permukaan bawah jadi kasar.")
                idle("Raft contact Z distance", mm(v.support.topZ), Visual.Raft, "Celah vertikal antara raft dan model. Lebih besar membuat raft mudah dilepas, terlalu besar membuat bagian bawah kasar.")
            }
            group("Support filament") {
                keep("Support/raft base", "Default", supportVisual, "Filamen untuk badan support. Default berarti filamen yang sedang dipakai.")
                set("Support/raft interface", "Default", supportVisual,
                    "Filamen untuk lapisan antarmuka yang bersentuhan dengan model. Material berbeda membuat support sangat mudah dilepas.",
                    note = t.supportPairing, origin = Origin.GENERIC)
                keep("Avoid interface filament for base", "On", supportVisual, "Filamen antarmuka hanya dipakai di lapisan kontak, bukan di badan support, sehingga lebih hemat.")
            }
            group("Support ironing") {
                keep("Ironing support interface", "Off", Visual.Ironing, "Meratakan permukaan antarmuka support agar sisi bawah model lebih halus.")
                idle("Support ironing pattern", "Rectilinear", Visual.Ironing, "Pola garis ironing di antarmuka support agar permukaan bawah model lebih halus.")
                idle("Support ironing flow", "10%", Visual.Ironing, "Aliran saat ironing antarmuka support.")
                idle("Support ironing line spacing", "0.10 mm", Visual.Ironing, "Jarak garis ironing antarmuka support.")
            }
            group("Advanced") {
                val sp = v.support
                keep("Initial layer density", "90%", supportVisual, "Kepadatan support di layer pertama agar support menempel ke plat.")
                keep("Initial layer expansion", "2 mm", supportVisual, "Memperlebar dasar support di layer pertama supaya lebih stabil.")
                set("Top Z distance", mm(sp.topZ), Visual.Support(tree = true, gapMm = sp.topZ),
                    "Celah vertikal antara puncak support dan model. Lebih besar = mudah dilepas, tetapi sisi bawah model lebih kasar.",
                    note = "0 jika interface memakai material berbeda")
                keep("Base pattern (Normal)", "Default", Visual.Support(tree = false, gapMm = sp.topZ), "Pola badan support Normal (Rectilinear, Honeycomb, dan lainnya).")
                keep("Support wall loops (Normal)", "1", Visual.Support(tree = false, gapMm = sp.topZ), "Jumlah dinding di sekeliling support Normal.")
                keep("Base pattern spacing", "2.5 mm", Visual.Support(tree = false, gapMm = sp.topZ), "Jarak antargaris badan support. Lebih renggang = lebih hemat dan mudah dilepas.")
                keep("Pattern angle", "0°", Visual.Support(tree = false, gapMm = sp.topZ), "Sudut garis pola badan support terhadap sumbu X; ubah bila support sejajar sisi model dan mudah roboh.")
                set("Top interface layers", "${sp.topInterfaceLayers}", supportVisual, "Jumlah layer rapat di puncak support sebagai alas permukaan bawah model.")
                set("Bottom interface layers", "${sp.bottomInterfaceLayers}", supportVisual, "Jumlah layer rapat di dasar support yang berdiri di atas model.")
                keep("Minimum support contact area", "Default", supportVisual, "Luas minimum area yang dianggap perlu disangga.")
                keep("Interface pattern", "Default", supportVisual, "Pola garis lapisan antarmuka support.")
                set("Top interface spacing", "0.50 mm", supportVisual, "Jarak antargaris antarmuka atas. 0 berarti rapat penuh: permukaan bawah halus tetapi lengket.",
                    note = "0 jika interface memakai material berbeda")
                keep("Bottom interface spacing", "0.50 mm", supportVisual, "Jarak antargaris antarmuka bawah.")
                keep("Normal support expansion", "0 mm", Visual.Support(tree = false, gapMm = sp.topZ), "Memperlebar area support Normal secara horizontal.")
                set("Support/object xy distance", mm(sp.xyDistance), supportVisual, "Jarak horizontal antara support dan dinding model agar support tidak menempel ke samping.")
                keep("Support/object first layer gap", "0.20 mm", supportVisual, "Jarak support dari model di layer pertama.")
                keep("Support distance priority", "Default", supportVisual, "Mana yang diutamakan bila jarak XY dan Z bertabrakan.")
                keep("Don't support bridges", "Off", Visual.Bridge, "Tidak memberi support di bawah jembatan pendek yang bisa dicetak melayang.")
                keep("Max bridge length", "10 mm", Visual.Bridge, "Jembatan yang lebih panjang dari ini tetap diberi support.")
                keep("Independent support layer height", "On", layers, "Support boleh memakai tinggi layer sendiri yang lebih tebal agar lebih cepat (prime tower harus mati).")
                keep("Validation and repair support", "Default", supportVisual, "Memeriksa dan memperbaiki support yang tidak terhubung.")
                keep("Cross support height limitation", "Default", supportVisual, "Batas tinggi support yang menumpang di atas model.")
            }
            group("Tree supports") {
                val tree = Visual.Support(tree = true, gapMm = v.support.topZ)
                keep("Tree support branch distance", "5 mm", tree, "Jarak antartitik sentuh cabang ke model. Rapat = tumpuan lebih baik tetapi lebih sulit dilepas.")
                keep("Tree support branch diameter", "2 mm", tree, "Diameter ujung cabang tree support yang menyentuh model; kecil mudah dilepas, besar lebih stabil.")
                keep("Tree support branch angle", "45°", tree, "Kemiringan maksimum cabang. Lebih besar = cabang menjangkau lebih jauh tetapi kurang stabil.")
                keep("Branch diameter angle", "5°", tree, "Seberapa cepat diameter cabang membesar ke bawah; lebih besar = lebih kokoh.")
                keep("Base pattern (Tree)", "Default", tree, "Pola isi batang tree support. Pola rapat membuat cabang lebih kaku tetapi lebih lama dicetak.")
                keep("Support wall loops (Tree)", "1", tree, "Jumlah dinding pada batang dan cabang tree support.")
            }
        }

        fun multifilament() = tab("Multifilament", note = "Untuk satu warna, matikan prime tower dan abaikan sisanya. Nilai di bawah dipakai saat multiwarna lewat CFS.") {
            group("Prime tower") {
                val tower = Visual.PrimeTower
                set("Enable", "Off", tower, "Menara kecil untuk membuang (purge) sisa filamen lama setiap ganti warna/material agar model tetap bersih.",
                    note = "On untuk multiwarna", origin = Origin.DEFAULT)
                keep("Width", "40 mm", tower, "Lebar menara; lebih lebar = lebih stabil dan muat lebih banyak purge.")
                keep("Square prime tower", "Default", tower, "Bentuk prime tower. Persegi paling umum; bentuk lain dipakai untuk menara tinggi agar lebih stabil.")
                keep("Skip points", "On", tower, "Melewati titik yang tidak perlu di menara agar lebih cepat.")
                keep("Internal ribs", "On", tower, "Rusuk di dalam menara agar menara tinggi tidak roboh.")
                keep("Prime volume", "45 mm³", tower, "Volume plastik yang dibuang ke menara setiap ganti filamen.")
                keep("Brim width", "5 mm", Visual.Brim(5), "Brim di sekitar menara agar menara tidak lepas dari plat.")
                keep("Prime tower rotation angle", "0°", tower, "Sudut putar prime tower di plat agar tidak sejajar arah gerak utama dan lebih stabil.")
                keep("Maximal bridging distance", "10 mm", Visual.Bridge, "Panjang maksimum jembatan di dalam menara jarang.")
                keep("Prime tower enhance type", "Default", tower, "Cara memperkuat prime tower yang tinggi agar tidak goyah atau roboh di cetakan panjang.")
                keep("Stabilization cone apex angle", "30°", tower, "Sudut kerucut penstabil di dasar menara tinggi.")
                keep("Wipe tower purge lines spacing", "100%", tower, "Jarak antargaris purge di menara.")
                keep("Extra flow for purging", "100%", Visual.Flow(1.0), "Pengali aliran saat purge di prime tower; sedikit lebih tinggi membantu membersihkan warna lama.")
                keep("Maximum wipe tower print speed", "60 mm/s", Visual.Speed(60), "Batas kecepatan mencetak menara.")
                keep("No sparse layers", "Off", tower, "Di layer tanpa ganti warna menara tidak dicetak. Lebih cepat, tetapi menara bisa tidak stabil.")
            }
            group("Filament for features") {
                val note = "Slot ${t.category.short} utama"
                keep("Walls", "Filament 1", Visual.PrimeTower, "Slot filamen CFS untuk dinding. Default berarti mengikuti filamen objek.", note)
                keep("Infill", "Filament 1", Visual.PrimeTower, "Slot filamen CFS untuk infill jarang. Bisa memakai filamen murah karena tidak terlihat.", note)
                keep("Solid infill", "Filament 1", Visual.PrimeTower, "Slot filamen CFS untuk infill padat di dalam model (bukan permukaan atas/bawah).", note)
            }
            group("Ooze prevention") {
                val heat = Visual.Temperature(HeatTarget.NOZZLE, v.nozzleTemp)
                keep("Enable", "Off", heat, "Menurunkan suhu nozzle yang sedang menganggur agar tidak menetes. Ditujukan untuk printer multi-nozzle; K2 Pro memakai satu nozzle.")
                idle("Temperature variation", "-5", heat, "Penurunan suhu nozzle saat menganggur.")
                idle("Preheat time", "30 s", heat, "Waktu pemanasan ulang sebelum nozzle dipakai lagi.")
                idle("Preheat steps", "1", heat, "Jumlah tahap pemanasan ulang nozzle setelah standby agar suhu naik bertahap sebelum mencetak lagi.")
            }
            group("Flush options") {
                keep("Flush into objects' infill", "Off", Visual.Flush, "Sisa filamen lama dibuang ke infill model alih-alih ke menara untuk menghemat filamen.",
                    if (petg) "Warna bisa tembus di PETG transparan" else "On untuk hemat bila infill tidak terlihat")
                keep("Flush into this object", "Off", Visual.Flush, "Seluruh objek ini dijadikan tempat membuang purge.")
                keep("Flush into objects' support", "On", Visual.Flush, "Purge dibuang ke support yang nanti dilepas.", "Bila support memakai material yang sama")
                keep("Flush into objects' skeleton", "Off", Visual.Flush, "Purge dibuang ke rangka infill (Locked Zag).")
            }
            group("Advanced") {
                keep("Use beam interlocking", "Off", Visual.Interlocking, "Untuk part dua material: balok saling mengunci dibuat di batas kedua material agar tidak mudah lepas.")
                keep("Interface shells", "Off", Visual.Interlocking, "Membuat dinding di batas antarmaterial.")
                keep("Interlocking depth of a segmented region", "0", Visual.Interlocking, "Kedalaman penguncian pada region yang disegmentasi.")
                idle("Interlocking beam width", "0.8 mm", Visual.Interlocking, "Lebar balok pengunci (interlocking) yang saling mengait di batas dua material yang sulit menempel.")
                idle("Interlocking direction", "22.5°", Visual.Interlocking, "Orientasi balok pengunci di batas material; diputar per layer agar kaitan kuat ke segala arah.")
                idle("Interlocking beam layers", "2", Visual.Interlocking, "Tinggi balok pengunci dalam jumlah layer.")
                idle("Interlocking depth", "2", Visual.Interlocking, "Jumlah sel pengunci dari batas material.")
                idle("Interlocking boundary avoidance", "2", Visual.Interlocking, "Jarak dari tepi luar model agar balok tidak terlihat.")
            }
        }

        fun others() = tab("Others") {
            group("Skirt") {
                val skirt = Visual.Brim(5, skirt = true)
                set("Skirt type", "Combined", skirt, "Skirt adalah garis keliling di sekitar model (tidak menempel) untuk memancing aliran plastik sebelum mencetak. Combined: satu skirt untuk semua objek.")
                set("Skirt loops", "2", skirt, "Jumlah putaran skirt di sekeliling model. Satu sampai dua putaran cukup untuk memancing aliran plastik.")
                keep("Skirt minimum extrusion length", "0 mm", skirt, "Panjang plastik minimum yang dikeluarkan skirt.")
                set("Skirt distance", "5 mm", skirt, "Jarak skirt dari model: cukup jauh agar tidak menempel, cukup dekat untuk memeriksa level bed.")
                keep("Skirt height", "1 layer", skirt, "Tinggi skirt dalam jumlah layer. Skirt tinggi bisa menjadi pelindung angin (draft shield) untuk ABS.")
                set("Skirt speed", "${s.skirt} mm/s", Visual.Speed(s.skirt), "Kecepatan mencetak skirt; lambat agar plastik mengalir stabil sebelum model dicetak.")
                keep("Draft shield", "Disabled", skirt, "Skirt setinggi model untuk melindungi dari angin dan udara dingin. Tidak perlu di K2 Pro yang tertutup.")
            }
            group("Brim") {
                val brimMm = if (v.brimMm > 0) v.brimMm else 5
                val brim = Visual.Brim(brimMm)
                set("Brim type", if (v.brimMm > 0) "Outer brim only" else "Auto", brim,
                    "Brim adalah beberapa garis yang menempel di sekeliling dasar model untuk menambah daya rekat dan mencegah warping. Auto menambah brim bila perlu.",
                    note = if (v.brimMm > 0) "Material ini mudah melengkung" else "Outer brim only untuk part tinggi dan ramping")
                set("Brim width", "$brimMm mm", brim, "Lebar brim. Lebih lebar = rekat lebih kuat tetapi lebih lama dibersihkan.")
                set("Brim-object gap", mm(v.brimObjectGap), brim, "Celah kecil antara brim dan model agar brim mudah dikelupas.")
                keep("Brim ear max angle", "125°", brim, "Mode brim ears: brim hanya dibuat di sudut yang lebih tajam dari nilai ini.")
                keep("Brim ear detection radius", "1 mm", brim, "Radius untuk mendeteksi sudut yang diberi brim ears.")
            }
            group("Special mode") {
                keep("Slicing mode", "Regular", Visual.Resolution, "Cara slicer menangani mesh: Regular (normal), Even-odd (model bertumpuk), Close holes (menutup semua lubang).")
                keep("Print sequence", "By layer", Visual.Sequence(byObject = false), "By layer: semua objek naik bersamaan. By object: satu objek selesai dulu (perlu jarak aman dari hotend).")
                keep("Intra-layer order", "Default", Visual.Sequence(byObject = false), "Urutan mencetak objek dalam satu layer.")
                set("Spiral vase", onOff(vase), Visual.Vase, "Mode vas: satu dinding naik terus berbentuk spiral tanpa seam, tanpa atap, dan tanpa infill.",
                    origin = if (vase) Origin.DERIVED else Origin.DEFAULT)
                keep("Ignore inner color", "Default", Visual.PrimeTower, "Mengabaikan warna bagian dalam model multiwarna yang tidak terlihat, agar purge lebih sedikit.")
                set("Smooth spiral", onOff(vase), Visual.Vase, "Menghaluskan transisi spiral di arah XY sehingga garis seam tidak terlihat pada vas.",
                    origin = if (vase) Origin.DERIVED else Origin.DEFAULT, active = vase)
                set("Max XY smoothing", "200%", Visual.Vase, "Jarak geser XY maksimum saat menghaluskan spiral, persen dari diameter nozzle.", origin = Origin.DEFAULT, active = vase)
                keep("Timelapse", "Traditional", Visual.Timelapse,
                    "Traditional: kepala bergerak ke samping setiap layer untuk difoto (menambah waktu). Smooth: tanpa gerakan tambahan tetapi perlu prime tower.",
                    "Hanya berpengaruh bila timelapse direkam")
            }
            group("Fuzzy skin") {
                keep("Fuzzy skin", "None", Visual.FuzzySkin, "Menggetarkan dinding luar secara acak sehingga permukaan bertekstur kasar seperti kain atau kulit, sekaligus menyamarkan garis layer.")
                idle("Fuzzy skin generator mode", "Displacement", Visual.FuzzySkin, "Cara tekstur dibuat: menggeser titik (Displacement) atau mengubah aliran (Extrusion).")
                idle("Fuzzy skin noise type", "Classic", Visual.FuzzySkin, "Jenis derau acak (Classic, Perlin, Billow, Ridged Multifractal, Voronoi).")
                idle("Fuzzy skin point distance", "0.3 mm", Visual.FuzzySkin, "Jarak antartitik getaran. Lebih kecil = tekstur lebih rapat.")
                idle("Fuzzy skin thickness", "0.2 mm", Visual.FuzzySkin, "Amplitudo getaran. Lebih besar = tekstur lebih kasar.")
                idle("Fuzzy skin feature size", "1 mm", Visual.FuzzySkin, "Ukuran fitur derau untuk tipe selain Classic.")
                idle("Fuzzy skin noise octaves", "4", Visual.FuzzySkin, "Jumlah lapisan derau; lebih banyak = detail lebih halus.")
                idle("Fuzzy skin noise persistence", "0.5", Visual.FuzzySkin, "Kekuatan lapisan derau berikutnya.")
                keep("Apply fuzzy skin to first layer", "Off", Visual.FuzzySkin, "Tekstur juga diterapkan di layer pertama.")
            }
            group("G-code output") {
                keep("Reduce infill retraction", "Off", Visual.Retraction(v.retractLength, v.zHop, v.wipe),
                    "Tidak retraksi saat travel di dalam area infill (bekasnya tersembunyi) sehingga waktu berkurang.")
                keep("Add line number", "Off", Visual.GCode, "Menambah nomor baris di setiap perintah G-code.")
                keep("Verbose G-code", "Off", Visual.GCode, "Menambah komentar penjelasan di G-code (file lebih besar).")
                keep("Label objects", "Off", Visual.GCode, "Menambah label objek di G-code sebagai komentar.")
                set("Exclude objects", "On", Visual.GCode, "Menambah data objek sehingga satu objek yang gagal bisa dibatalkan dari layar printer tanpa menghentikan objek lain.")
                keep("Filename format", "Default", Visual.GCode, "Pola nama file G-code hasil slicing.")
                keep("Post-processing scripts", "Empty", Visual.GCode, "Skrip yang dijalankan untuk mengubah G-code setelah slicing.")
                keep("Configuration notes", "Empty", Visual.GCode, "Catatan bebas yang disimpan di profil.")
            }
        }

        fun filament() = tab("Filament", note = "Cek dan setel di profil filamen Creality Print (bukan di profil proses).") {
            group("Basic information") {
                set("Type", t.category.short, Visual.Spool(1.75, t.density), "Jenis material. Menentukan preset suhu, kipas, dan kompatibilitas CFS.", note = t.polymer, origin = src)
                set("Vendor", f.brand, Visual.Spool(1.75, t.density), "Merek filamen. Dipakai Creality Print untuk mencocokkan profil dan data RFID di CFS.", origin = src)
                set("Diameter", "1.75 mm", Visual.Spool(1.75, t.density), "Diameter filamen. K2 Pro memakai filamen 1.75 mm.", origin = src)
                set("Density", "${fmt(t.density)} g/cm³", Visual.Spool(1.75, t.density), "Massa jenis untuk menghitung berat dan biaya filamen.", origin = Origin.GENERIC)
                set("Flow ratio", fmt(v.flowRatio), Visual.Flow(v.flowRatio),
                    "Pengali jumlah plastik yang keluar. Di bawah 1 mengurangi, di atas 1 menambah. Kalibrasi agar permukaan atas rapat tanpa menggumpal.", origin = src)
                set("Enable pressure advance", "On", Visual.PressureAdvance(v.pressureAdvance),
                    "Mengaktifkan nilai pressure advance dari profil filamen.",
                    note = if (t.flexible) "Matikan Auto PA Calibration untuk TPU" else "", origin = Origin.DERIVED)
                set("Pressure advance", fmt(v.pressureAdvance), Visual.PressureAdvance(v.pressureAdvance),
                    "Mengompensasi tekanan di nozzle: menambah dorongan saat mulai/percepatan dan mengurangi saat berhenti, sehingga sudut tajam tanpa gumpalan dan garis rata.",
                    note = if (at04) "" else "Diturunkan dari nilai 0.4 mm; kalibrasi", origin = if (at04) src else Origin.DERIVED)
                set("Recommended nozzle temperature", "${t.nozzleRange.first}–${minOf(t.nozzleRange.last, K2Pro.MAX_NOZZLE_TEMP)} °C",
                    Visual.Temperature(HeatTarget.NOZZLE, v.nozzleTemp), "Rentang suhu aman material; slicer memberi peringatan bila suhu di luar rentang ini.", origin = Origin.GENERIC)
                set("Abrasive material", if (t.abrasive == com.filatune.k2.backend.model.Abrasive.NONE) "No" else "Yes", Visual.Spool(1.75, t.density),
                    "Menandai filamen berserat/partikel yang mengikis nozzle kuningan; wajib nozzle keras.", origin = Origin.GENERIC)
            }
            group("Print temperature") {
                set("Chamber temperature", "${v.chamberTemp} °C", Visual.Temperature(HeatTarget.CHAMBER, v.chamberTemp),
                    "Suhu udara di dalam ruang cetak. Material suhu tinggi (ABS/ASA/PC/Nylon) butuh chamber hangat agar tidak melengkung dan retak; PLA/PETG butuh chamber dingin.",
                    note = "${chamberMode(v.chamberTemp)}: ≤ ${K2Pro.CHAMBER_FAN_ONLY_MAX} °C hanya kipas", origin = from(v.chamberTemp == base.chamberTemp))
                set("Nozzle — Initial layer", "${v.nozzleTempFirstLayer} °C", Visual.Temperature(HeatTarget.NOZZLE, v.nozzleTempFirstLayer),
                    "Suhu nozzle di layer pertama; sedikit lebih panas agar plastik menempel lebih baik ke plat.", origin = from(v.nozzleTempFirstLayer == base.nozzleTemp))
                set("Nozzle — Other layers", "${v.nozzleTemp} °C", Visual.Temperature(HeatTarget.NOZZLE, v.nozzleTemp),
                    "Suhu nozzle untuk layer berikutnya. Lebih panas = ikatan antarlayer kuat dan aliran lancar; terlalu panas = stringing dan detail meleleh.",
                    origin = from(v.nozzleTemp == base.nozzleTemp))
                set("Bed — Initial layer", "${v.bedTempFirstLayer} °C", Visual.Temperature(HeatTarget.BED, v.bedTempFirstLayer),
                    "Suhu plat di layer pertama. Plat hangat membuat layer pertama menempel dan mengurangi warping.", note = t.plate, origin = src)
                set("Bed — Other layers", "${v.bedTemp} °C", Visual.Temperature(HeatTarget.BED, v.bedTemp), "Suhu plat setelah layer pertama; sedikit lebih rendah dari layer pertama mengurangi elephant foot.", origin = src)
            }
            group("Volumetric speed limitation") {
                set("Max volumetric speed", "${fmt(v.maxVolumetricSpeed)} mm³/s", Visual.VolumetricSpeed(v.maxVolumetricSpeed),
                    "Volume plastik maksimum per detik yang bisa dilelehkan hotend untuk filamen ini. Slicer otomatis menurunkan kecepatan fitur yang melebihi batas ini.",
                    note = "Infill aktual ≈ ${fmt(v.infillFlow)} mm³/s", origin = if (at04) src else Origin.DERIVED)
            }
            group("Cooling") {
                val part = FanKind.PART
                set("No cooling for the first", "${v.noFanFirstLayers} layers", Visual.Fan(0, part),
                    "Kipas part mati di beberapa layer awal agar layer pertama tetap panas dan menempel ke plat.")
                set("Min fan speed threshold", "${v.fanMin}% · ${v.fanMinLayerTime} s", Visual.Fan(v.fanMin, part),
                    "Kipas berputar di kecepatan minimum ini bila waktu cetak satu layer lebih lama dari waktu yang ditentukan.",
                    origin = from(v.fanMin == base.fanMin))
                set("Max fan speed threshold", "${v.fanMax}% · ${v.slowDownLayerTime} s", Visual.Fan(v.fanMax, part),
                    "Kipas naik ke kecepatan maksimum bila waktu layer lebih singkat dari waktu ini (layer kecil butuh pendinginan lebih).",
                    origin = from(v.fanMax == base.fanMax))
                set("Keep fan always on", onOff(v.keepFanAlwaysOn), Visual.Fan(v.fanMin, part), "Kipas tidak pernah dimatikan setelah layer awal (minimal di kecepatan minimum).")
                set("Slow printing down for better layer cooling", "On", Visual.LayerTime(v.minLayerTime, v.slowDownLayerTime),
                    "Bila satu layer selesai lebih cepat dari ${v.slowDownLayerTime} s, printer diperlambat agar layer sempat dingin sebelum layer berikutnya.", origin = src)
                keep("Min print speed", "10 mm/s", Visual.Speed(10), "Kecepatan terendah saat printer diperlambat untuk pendinginan.")
                keep("Don't slow down outer walls", "Off", Visual.Speed(s.outerWall), "Dinding luar tidak ikut diperlambat agar teksturnya tetap seragam.")
                keep("Force cooling for overhangs and bridges", "On", Visual.Fan(v.overhangFan, FanKind.OVERHANG), "Kipas dipaksa ke kecepatan overhang saat mencetak overhang dan jembatan.")
                set("Cooling overhang threshold", "${v.overhangThreshold}%", Visual.Fan(v.overhangFan, FanKind.OVERHANG),
                    "Persentase lebar garis yang menggantung sebelum kipas overhang diaktifkan. 0% berarti selalu aktif.", origin = src)
                set("Overhangs and bridges fan speed", "${v.overhangFan}%", Visual.Fan(v.overhangFan, FanKind.OVERHANG),
                    "Kecepatan kipas part saat mencetak overhang dan jembatan.", origin = src)
                set("Auxiliary part cooling fan", "${v.auxFan}%", Visual.Fan(v.auxFan, FanKind.AUX),
                    "Kipas samping besar di dinding chamber yang meniupkan udara ke model. Membantu PLA; dikurangi atau dimatikan untuk material yang mudah retak.",
                    origin = from(v.auxFan == base.auxFan))
            }
            group("Exhaust fan") {
                val e = v.exhaust
                set("Activate air filtration", onOff(e.airFiltration), Visual.Fan(e.duringPrint, FanKind.EXHAUST),
                    "Mengaktifkan kipas buang/filter chamber untuk mengatur panas dan menyaring uap material.")
                set("During print", "${e.duringPrint}%", Visual.Fan(e.duringPrint, FanKind.EXHAUST),
                    "Kipas buang saat mencetak. Tinggi untuk PLA/PETG agar chamber tidak terlalu panas (heat creep); 0% untuk ABS/ASA/PC agar panas tertahan.")
                set("Complete print", "${e.completePrint}%", Visual.Fan(e.completePrint, FanKind.EXHAUST),
                    "Kipas buang setelah cetak selesai, untuk membuang uap material sebelum pintu dibuka.")
            }
            group("Retraction") {
                val r = Visual.Retraction(v.retractLength, v.zHop, v.wipe)
                set("Length", mm(v.retractLength), r, "Panjang filamen yang ditarik mundur sebelum travel agar plastik tidak menetes (stringing). Ekstruder direct drive K2 cukup < 1 mm.", origin = src)
                set("Retraction speed", "${v.retractSpeed} mm/s", r, "Kecepatan menarik filamen. Terlalu cepat bisa menggerus filamen; terlalu lambat kurang efektif.", origin = src)
                keep("Deretraction speed", "0", r, "Kecepatan mendorong kembali filamen; 0 berarti sama dengan Retraction speed.")
                set("Z hop height", mm(v.zHop), r, "Nozzle naik sedikit saat travel agar tidak menyeret permukaan yang baru dicetak.",
                    note = if (vase) "Tidak dipakai di spiral vase" else "")
                set("Z hop type", "Spiral", r, "Spiral: nozzle naik sambil berputar sehingga tidak meninggalkan bekas titik.", origin = Origin.DEFAULT, active = v.zHop > 0)
                keep("Travel distance threshold", "1 mm", Visual.Travel(avoidWalls = true), "Retraksi hanya dilakukan bila travel lebih panjang dari nilai ini.")
                keep("Retract when change layer", "On", r, "Retraksi setiap pindah layer agar tidak ada tetesan di titik awal layer.")
                set("Wipe while retracting", onOff(v.wipe), r, "Nozzle bergerak mundur di atas garis sambil retraksi sehingga sisa lelehan tersapu ke model.",
                    note = if (t.flexible) "Mati untuk filamen lentur" else "")
                set("Wipe distance", "1 mm", r, "Panjang gerakan wipe: nozzle menyapu balik di atas garis saat retraksi agar sisa plastik tidak menggumpal.", origin = Origin.DEFAULT, active = v.wipe)
                set("Retract amount before wipe", "70%", r, "Bagian retraksi yang dilakukan sebelum wipe; sisanya selama wipe.", origin = Origin.DEFAULT, active = v.wipe)
            }
        }
    }
}
