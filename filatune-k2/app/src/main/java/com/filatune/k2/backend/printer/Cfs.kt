package com.filatune.k2.backend.printer

import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.slicer.ToolSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Satu slot filamen yang dilaporkan printer lewat `boxsInfo`.
 * [box] 1..4 = nomor unit CFS seperti dilaporkan printer (boxId colorMatch Creality Print), 0 = spool holder luar.
 * [slot] 0..3 = A..D di dalam unit.
 */
data class CfsSlot(
    val box: Int,
    val slot: Int,
    val loaded: Boolean,
    /** Firmware baru melaporkan slot yang sedang dipilih (state 1 vs 2); null bila tidak diketahui. */
    val selected: Boolean?,
    val vendor: String,
    val type: String,
    val name: String,
    /** "#RRGGBB" atau null. */
    val color: String?,
    /** Sisa filamen (persen) bila dilaporkan. */
    val percent: Int?,
) {
    val external get() = box == 0
    val label: String get() = if (external) "Spool holder" else "$box${'A' + slot}"

    /** Ringkasan isi slot, mis. "Hyper PETG (PETG)" atau "PLA". */
    val content: String
        get() = when {
            !loaded -> "kosong"
            name.isNotBlank() && type.isNotBlank() && !name.contains(type, ignoreCase = true) -> "$name ($type)"
            name.isNotBlank() -> name
            type.isNotBlank() -> type
            else -> "filamen tanpa RFID"
        }
}

/**
 * Isi CFS yang dibaca dari printer. [boxCount] = 0 berarti printer menjawab tetapi tidak ada CFS aktif.
 * [raw] = objek `boxsInfo` apa adanya (untuk diagnosis), null bila printer hanya melaporkan `cfsConnect = 0`.
 */
data class CfsInfo(
    val boxCount: Int,
    val slots: List<CfsSlot>,
    val external: CfsSlot?,
    val raw: String? = null,
    /** Jumlah kotak yang dilaporkan printer (termasuk spool holder & unit tidak aktif). */
    val reportedBoxes: Int = 0,
) {
    val detected get() = boxCount > 0
    val loaded get() = slots.filter { it.loaded }
    /** Nomor unit CFS aktif seperti dilaporkan printer (mis. [1] atau [1, 2]; tidak selalu mulai dari 1). */
    val boxes get() = slots.map { it.box }.distinct().sorted()
    /** Printer hanya melaporkan cfsConnect = 0, tanpa daftar kotak. */
    val disconnectedFlag get() = raw == null && boxCount == 0

    fun slot(box: Int, slot: Int) = slots.firstOrNull { it.box == box && it.slot == slot }

    companion object {
        /** Printer melaporkan cfsConnect = 0 dan tidak mengirim daftar slot. */
        val NONE = CfsInfo(0, emptyList(), null)

        /**
         * Parser `{"boxsInfo":{"materialBoxs":[{"id","state","type",materials:[…]}]}}`.
         * Unit CFS = type 0 dengan state 1; type 1 = spool holder luar. Warna "#dRRGGBB" → "#RRGGBB".
         */
        fun parse(root: JSONObject): CfsInfo? {
            val info = root.optJSONObject("boxsInfo") ?: return null
            val boxes = info.optJSONArray("materialBoxs") ?: return null
            val slots = ArrayList<CfsSlot>()
            var external: CfsSlot? = null
            var count = 0
            val ordered = (0 until boxes.length()).mapNotNull { boxes.optJSONObject(it) }.sortedBy { it.optInt("id", 0) }
            // Firmware baru (K2 Plus 1.1.5.5+): 1 = dimuat & dipilih, 2 = dimuat tidak dipilih. Lama: 1 = dimuat.
            val threeState = ordered.any { b ->
                val mats = b.optJSONArray("materials") ?: JSONArray()
                (0 until mats.length()).any { mats.optJSONObject(it)?.optInt("state", 0) == 2 }
            }
            for (b in ordered) {
                val type = b.optInt("type", -1)
                val mats = b.optJSONArray("materials") ?: JSONArray()
                if (type == 1) {
                    val m = mats.optJSONObject(0)
                    external = m?.let { slotOf(0, 0, it, threeState) } ?: CfsSlot(0, 0, false, null, "", "", "", null, null)
                    continue
                }
                if (type != 0 || b.optInt("state", 0) != 1) continue
                // Nomor unit asli dari printer (sama dengan boxId colorMatch Creality Print); urutan hanya bila id aneh.
                val id = b.optInt("id", -1)
                val box = if (id in 1..4 && slots.none { it.box == id }) id else (1..4).firstOrNull { n -> slots.none { it.box == n } } ?: continue
                count++
                for (i in 0 until mats.length()) {
                    val m = mats.optJSONObject(i) ?: continue
                    val idx = m.optInt("id", i).coerceIn(0, 3)
                    slots += slotOf(box, idx, m, threeState)
                }
                // Slot yang tidak dilaporkan tetap ditampilkan kosong.
                for (idx in 0..3) if (slots.none { it.box == box && it.slot == idx }) slots += CfsSlot(box, idx, false, null, "", "", "", null, null)
            }
            slots.sortWith(compareBy({ it.box }, { it.slot }))
            return CfsInfo(count, slots, external, raw = info.toString().take(RAW_LIMIT), reportedBoxes = ordered.size)
        }

        /** Batas teks mentah yang disimpan (cukup untuk 4 CFS + spool holder). */
        private const val RAW_LIMIT = 8_000

        private fun slotOf(box: Int, idx: Int, m: JSONObject, threeState: Boolean): CfsSlot {
            val state = m.optInt("state", 0)
            val vendor = m.optString("vendor", "").trim()
            val type = m.optString("type", "").trim()
            val name = m.optString("name", "").trim()
            val color = normalizeColor(m.optString("color", ""))
            val loaded = state != 0 && (vendor.isNotEmpty() || type.isNotEmpty() || color != null)
            val percent = if (m.has("percent")) m.optInt("percent", -1).takeIf { it in 0..100 } else null
            return CfsSlot(
                box = box, slot = idx, loaded = loaded,
                selected = if (threeState && loaded) state == 1 else null,
                vendor = vendor, type = type, name = name, color = color, percent = percent,
            )
        }

        internal fun normalizeColor(raw: String): String? {
            val s = raw.trim()
            val hex = when {
                s.length == 8 && s.startsWith("#") -> s.substring(2)
                s.length == 7 && s.startsWith("#") -> s.substring(1)
                s.length == 9 && s.startsWith("#") -> s.substring(1, 7)
                s.length == 6 -> s
                else -> return null
            }
            return if (hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) "#" + hex.uppercase() else null
        }
    }
}

/** Pilihan pengguna untuk asal filamen saat mulai cetak. */
sealed interface FilamentSource {
    /** CFS bila terdeteksi (slot dengan bahan yang cocok), jika tidak spool holder. */
    data object Auto : FilamentSource
    data object SpoolHolder : FilamentSource
    data class Slot(val box: Int, val slot: Int) : FilamentSource {
        val label get() = "$box${'A' + slot}"
    }

    fun encode(): String = when (this) {
        Auto -> "auto"
        SpoolHolder -> "spool"
        is Slot -> "cfs:$box:$slot"
    }

    companion object {
        fun decode(s: String?): FilamentSource = when {
            s == "spool" -> SpoolHolder
            s != null && s.startsWith("cfs:") -> {
                val p = s.split(':')
                val b = p.getOrNull(1)?.toIntOrNull(); val i = p.getOrNull(2)?.toIntOrNull()
                if (b != null && i != null && b in 1..4 && i in 0..3) Slot(b, i) else Auto
            }
            else -> Auto
        }
    }
}

/** Target pemberian filamen yang dikirim ke printer saat mulai cetak. */
sealed interface FeedTarget {
    data object SpoolHolder : FeedTarget
    /** [type]/[color] dikirim dalam colorMatch untuk alat T1A (filamen pertama G-code). */
    data class Cfs(val box: Int, val slot: Int, val type: String, val color: String) : FeedTarget {
        val label get() = "$box${'A' + slot}"
    }

    /** Multi-warna: alat G-code T0, T1, … → slot CFS [tools]`[i]`. */
    data class CfsTools(val tools: List<Cfs>) : FeedTarget
}

/** Hasil keputusan sumber filamen untuk satu cetakan. */
sealed interface FeedPlan {
    val summary: String

    data class Ready(val target: FeedTarget, override val summary: String, val warning: String? = null) : FeedPlan
    /** Perlu keputusan pengguna (mis. CFS ada tapi tidak ada slot dengan bahan yang cocok). */
    data class Blocked(override val summary: String) : FeedPlan
}

object FilamentRouting {
    /** "1A" → (1, 0); null bila bukan label slot CFS 1A..4D. */
    fun parseSlot(label: String): Pair<Int, Int>? {
        val t = label.trim().uppercase()
        if (t.length != 2) return null
        val box = t[0].digitToIntOrNull() ?: return null
        val slot = t[1] - 'A'
        return if (box in 1..4 && slot in 0..3) box to slot else null
    }

    /** Nama alat Creality untuk alat G-code ke-[index] (0 → "T1A", 4 → "T2A"), seperti colorMatch Creality Print. */
    fun toolName(index: Int): String = "T${index / 4 + 1}${'A' + index % 4}"

    /**
     * Rencana cetak multi-warna: setiap alat harus berada di slot CFS yang terisi. Jenis bahan berbeda dari profil
     * hanya diberi peringatan (suhu tetap mengikuti profil).
     */
    fun planTools(tools: List<ToolSpec>, info: CfsInfo?, filament: Filament?): FeedPlan {
        val typeCode = filament?.let { typeOf(it.name).first } ?: ""
        val slots = tools.map { t -> parseSlot(t.slot) ?: return FeedPlan.Blocked("Warna ${t.color} belum dipetakan ke slot CFS (1A–4D).") }
        if (slots.distinct().size != slots.size) return FeedPlan.Blocked("Dua alat memakai slot CFS yang sama; slice ulang setelah memeriksa pemetaan warna.")
        val names = tools.indices.joinToString { i -> "${toolName(i)}→${tools[i].slot}" }
        if (info == null) {
            val targets = tools.mapIndexed { i, t -> FeedTarget.Cfs(slots[i].first, slots[i].second, t.type.ifBlank { typeCode }, t.color) }
            return FeedPlan.Ready(FeedTarget.CfsTools(targets), "Multi-warna ${tools.size} filamen: $names.", "Isi CFS belum terbaca dari printer, jadi slot tidak bisa dicek.")
        }
        if (!info.detected) return FeedPlan.Blocked("Cetak multi-warna butuh CFS, tetapi printer tidak melaporkan CFS aktif.")
        val warnings = ArrayList<String>()
        val targets = tools.mapIndexed { i, t ->
            val (box, idx) = slots[i]
            val label = "$box${'A' + idx}"
            val s = info.slot(box, idx) ?: return FeedPlan.Blocked("Slot $label tidak ada pada CFS yang terhubung (${info.boxCount} unit).")
            if (!s.loaded) return FeedPlan.Blocked("Slot $label (untuk warna ${t.color}) kosong. Muat filamen atau ubah pemetaan warna.")
            if (filament != null && score(s, filament) == 0) warnings += "$label berisi ${s.content}"
            FeedTarget.Cfs(box, idx, s.type.ifBlank { t.type.ifBlank { typeCode } }, s.color ?: t.color)
        }
        val warning = if (warnings.isEmpty()) null else "${warnings.joinToString()} — berbeda dari profil ${filament?.name}; suhu & kecepatan profil tetap dipakai."
        return FeedPlan.Ready(FeedTarget.CfsTools(targets), "Multi-warna ${tools.size} filamen: $names.", warning)
    }

    private val BASES = listOf("PETG", "PCTG", "PET", "PLA", "ABS", "ASA", "HIPS", "TPU", "TPE", "PPA", "PPS", "PVA", "BVOH", "PVB", "PC", "PA", "PP")

    /** Jenis dasar dari nama/jenis bahan: "Hyper PETG-CF" → ("PETG", "CF"). */
    internal fun typeOf(text: String): Pair<String?, String?> {
        val u = text.uppercase()
        val tokens = u.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        var base: String? = null
        loop@ for (t in tokens) for (b in BASES) {
            if (t == b || (t.startsWith(b) && t.drop(b.length).all { it.isDigit() })) { base = b; break@loop }
        }
        if (base == null) base = BASES.firstOrNull { u.contains(it) }
        val fiber = when {
            Regex("(^|[^A-Z])CF([^A-Z]|$)").containsMatchIn(u) || u.contains("CARBON") -> "CF"
            Regex("(^|[^A-Z])GF([^A-Z]|$)").containsMatchIn(u) || u.contains("GLASS") -> "GF"
            else -> null
        }
        return base to fiber
    }

    /** Skor kecocokan isi slot dengan filamen profil: 3 = nama sama, 2 = jenis sama, 0 = tidak cocok. */
    fun score(slot: CfsSlot, filament: Filament): Int {
        if (!slot.loaded) return 0
        if (slot.name.isNotBlank() && slot.name.equals(filament.name, ignoreCase = true)) return 3
        val (fb, ff) = typeOf(filament.name)
        val (sb, sf) = typeOf(listOf(slot.type, slot.name).filter { it.isNotBlank() }.joinToString(" "))
        if (fb == null || sb == null) return 0
        return if (fb == sb && ff == sf) 2 else 0
    }

    /**
     * Sumber filamen untuk cetak satu warna. [color] = warna pilihan pengguna ("#RRGGBB", null = bebas): dalam mode
     * Otomatis slot berbahan cocok dengan warna itu diutamakan, dan colorMatch memakai warna itu bila isi slot tidak terbaca.
     */
    fun plan(choice: FilamentSource, info: CfsInfo?, filament: Filament?, color: String? = null): FeedPlan {
        val typeCode = filament?.let { typeOf(it.name).first } ?: ""
        val wanted = FilamentColors.normalize(color)
        fun cfsTarget(s: CfsSlot) = FeedTarget.Cfs(s.box, s.slot, s.type.ifBlank { typeCode }, s.color ?: wanted ?: "#FFFFFF")
        fun colorNote(s: CfsSlot): String? =
            if (wanted == null || FilamentColors.same(s.color, wanted)) null
            else "Slot ${s.label} berwarna ${s.color?.let { FilamentColors.name(it) } ?: "tidak diketahui"}, bukan ${FilamentColors.name(wanted)} seperti pilihan warna."
        return when (choice) {
            FilamentSource.SpoolHolder -> FeedPlan.Ready(FeedTarget.SpoolHolder, "Spool holder (dipilih manual).")
            is FilamentSource.Slot -> {
                val s = info?.slot(choice.box, choice.slot)
                when {
                    info == null -> FeedPlan.Ready(
                        FeedTarget.Cfs(choice.box, choice.slot, typeCode, wanted ?: "#FFFFFF"),
                        "Slot CFS ${choice.label} (dipilih manual).",
                        "Isi CFS belum terbaca dari printer, jadi bahan di slot ${choice.label} tidak bisa dicek.",
                    )
                    !info.detected -> FeedPlan.Blocked("Printer tidak melaporkan CFS. Pilih \"Otomatis\" atau \"Spool holder\".")
                    s == null -> FeedPlan.Blocked("Slot ${choice.label} tidak ada pada CFS yang terhubung (${info.boxCount} unit).")
                    !s.loaded -> FeedPlan.Blocked("Slot ${choice.label} kosong. Muat filamen atau pilih slot lain.")
                    filament != null && score(s, filament) == 0 -> FeedPlan.Ready(
                        cfsTarget(s),
                        "Slot CFS ${s.label}: ${s.content}.",
                        "Isi slot ${s.label} (${s.content}) tidak sama dengan profil ${filament.name}. Suhu & kecepatan profil mungkin tidak cocok.",
                    )
                    else -> FeedPlan.Ready(cfsTarget(s), "Slot CFS ${s.label}: ${s.content}.", colorNote(s))
                }
            }
            FilamentSource.Auto -> when {
                info == null -> FeedPlan.Ready(FeedTarget.SpoolHolder, "CFS tidak terdeteksi → memakai spool holder.")
                !info.detected -> FeedPlan.Ready(FeedTarget.SpoolHolder, "Printer melaporkan tanpa CFS → memakai spool holder.")
                filament == null -> FeedPlan.Blocked("Profil filamen tidak diketahui; pilih slot CFS secara manual.")
                else -> {
                    // Warna pilihan lebih dulu (bila ada), lalu kecocokan nama/jenis bahan, slot aktif, urutan slot.
                    val best = info.loaded
                        .map { it to score(it, filament) }
                        .filter { it.second > 0 }
                        .sortedWith(
                            compareBy<Pair<CfsSlot, Int>> { if (wanted == null || FilamentColors.same(it.first.color, wanted)) 0 else 1 }
                                .thenByDescending { it.second }
                                .thenBy { if (wanted == null) 0.0 else FilamentColors.distance(it.first.color, wanted) }
                                .thenByDescending { it.first.selected == true }
                                .thenBy { it.first.box }
                                .thenBy { it.first.slot },
                        )
                        .firstOrNull()?.first
                    if (best != null) {
                        val color = if (wanted != null && FilamentColors.same(best.color, wanted)) " warna ${FilamentColors.name(wanted)}" else ""
                        FeedPlan.Ready(cfsTarget(best), "Otomatis: slot CFS ${best.label} berisi ${best.content}$color.", colorNote(best))
                    } else {
                        val loaded = info.loaded.joinToString { "${it.label} ${it.content}" }.ifBlank { "semua slot kosong" }
                        FeedPlan.Blocked(
                            "CFS terdeteksi, tetapi tidak ada slot berisi ${typeCode.ifBlank { filament.name }} ($loaded). " +
                                "Muat filamen ke CFS, pilih slot secara manual, atau pilih Spool holder.",
                        )
                    }
                }
            }
        }
    }
}

/** Penulis JSON kecil: garis miring tidak di-escape (seperti klien resmi), angka & boolean apa adanya. */
internal object Json {
    fun write(v: Any?): String = buildString { put(this, v) }

    private fun put(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> sb.append(CrealityLink.jsonString(v))
            is Number, is Boolean -> sb.append(v.toString())
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    sb.append(CrealityLink.jsonString(k.toString())).append(':')
                    put(sb, value)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { i, x -> if (i > 0) sb.append(','); put(sb, x) }
                sb.append(']')
            }
            else -> sb.append(CrealityLink.jsonString(v.toString()))
        }
    }
}
