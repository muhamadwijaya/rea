package com.filatune.k2.backend.history

import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.model.WallOrder
import com.filatune.k2.backend.printer.FilamentColors
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.SpeedTune
import com.filatune.k2.backend.slicer.InterfacePattern
import com.filatune.k2.backend.slicer.IroningPattern
import com.filatune.k2.backend.slicer.IroningType
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.FlexiCodec
import com.filatune.k2.backend.slicer.PurgeLevel
import com.filatune.k2.backend.slicer.PurgeOptions
import com.filatune.k2.backend.slicer.SupportMark
import com.filatune.k2.backend.slicer.StartPurge
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.PlateLayout
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPattern
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.TreeOptions
import com.filatune.k2.backend.slicer.TuneOptions
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONException
import org.json.JSONObject
import com.filatune.k2.backend.model.CalibrationValues

/** Ringkasan hasil slice yang ditampilkan di daftar riwayat. */
data class HistorySummary(
    val filamentName: String,
    val quality: String,
    val printSeconds: Double,
    val grams: Double,
    val layers: Int,
    val layerHeight: Double,
    val infill: String,
    val sizeX: Double,
    val sizeY: Double,
    val sizeZ: Double,
)

/**
 * Satu cetakan tersimpan: model asli (sebelum skala/rotasi), semua parameter slicing, ringkasan,
 * gambar kecil, dan G-code hasilnya. [printed] = pernah dikirim untuk dicetak (bukan hanya disimpan).
 */
class HistoryEntry(
    val id: String,
    val createdAt: Long,
    val modelName: String,
    val gcodeName: String,
    val params: SliceParams,
    val summary: HistorySummary,
    val printed: Boolean,
    val dir: File,
) {
    val modelFile get() = File(dir, PrintHistory.MODEL)
    val thumbFile get() = File(dir, PrintHistory.THUMB)
    val gcodeFile get() = File(dir, PrintHistory.GCODE)
}

/**
 * Riwayat cetak di [root] (satu folder per entri). Pemilik tunggal format file riwayat: semua baca/
 * tulis lewat kelas ini. Entri yang rusak dilewati saat membaca daftar tetapi tetap bisa dihapus.
 */
class PrintHistory(private val root: File) {

    /** Simpan model + parameter (+ G-code & gambar bila ada). Folder dibuat lengkap dulu, lalu diumumkan. */
    @Throws(IOException::class)
    fun save(
        mesh: Mesh,
        params: SliceParams,
        summary: HistorySummary,
        gcode: File?,
        gcodeName: String,
        thumbnailPng: ByteArray?,
        printed: Boolean,
        now: Long = System.currentTimeMillis(),
    ): HistoryEntry {
        root.mkdirs()
        val id = "$now-${(Math.random() * 1e6).toInt()}"
        val tmp = File(root, ".$id.tmp")
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw IOException("Folder riwayat tidak bisa dibuat")
        try {
            writeStl(mesh, File(tmp, MODEL))
            MeshColors.writeSidecar(mesh, File(tmp, MODEL))
            if (gcode != null && gcode.isFile) gcode.copyTo(File(tmp, GCODE), overwrite = true)
            if (thumbnailPng != null) File(tmp, THUMB).writeBytes(thumbnailPng)
            val json = JSONObject()
                .put("version", FORMAT)
                .put("id", id)
                .put("createdAt", now)
                .put("modelName", mesh.name)
                .put("gcodeName", gcodeName)
                .put("printed", printed)
                .put("params", encode(params))
                .put("summary", encode(summary))
            File(tmp, ENTRY).writeText(json.toString(2))
            val dir = File(root, id)
            if (!tmp.renameTo(dir)) throw IOException("Riwayat tidak bisa disimpan")
            return HistoryEntry(id, now, mesh.name, gcodeName, params, summary, printed, dir)
        } catch (e: IOException) {
            tmp.deleteRecursively()
            throw e
        }
    }

    /** Semua entri, terbaru dulu. Entri tanpa/rusak `entry.json` dilewati. */
    fun list(): List<HistoryEntry> {
        val dirs = root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        return dirs.mapNotNull { read(it) }.sortedByDescending { it.createdAt }
    }

    fun get(id: String): HistoryEntry? = read(File(root, id))

    /** G-code tersimpan terbaru yang nama filenya cocok dengan [matches] (mis. file yang sedang dicetak printer). */
    fun findGcode(matches: (gcodeName: String) -> Boolean): File? =
        list().firstOrNull { matches(it.gcodeName) && it.gcodeFile.isFile }?.gcodeFile

    /** Tandai entri sudah dicetak (mis. disimpan dulu lalu dikirim ulang). */
    fun markPrinted(id: String) {
        val f = File(File(root, id), ENTRY)
        val json = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return
        f.writeText(json.put("printed", true).toString(2))
    }

    /**
     * Hapus entri beserta semua filenya; aman untuk entri yang rusak. Entri yang sudah ada di akun dicatat agar
     * salinannya di Google Drive ikut dihapus saat sinkron berikutnya ([propagate] false = penghapusan yang
     * datang dari akun itu sendiri).
     */
    fun delete(id: String, propagate: Boolean = true): Boolean {
        if (!validId(id)) return false
        val dir = File(root, id)
        if (propagate) cloudFileId(id)?.let { fileId -> editTombstones { it.put(id, fileId) } }
        return !dir.exists() || dir.deleteRecursively()
    }

    // ---------------------------------------------------------------- akun (Google Drive)

    /** Id file bundel entri [id] di Google Drive akun, null = belum diunggah. */
    fun cloudFileId(id: String): String? {
        if (!validId(id)) return null
        val f = File(File(root, id), CLOUD)
        return runCatching { JSONObject(f.readText()).optString("drive").ifBlank { null } }.getOrNull()
    }

    /** Catat entri [id] sudah ada di akun sebagai [fileId]; false = entri sudah dihapus (mis. saat diunggah). */
    fun markUploaded(id: String, fileId: String): Boolean {
        if (!validId(id)) return false
        val dir = File(root, id)
        if (!dir.isDirectory) return false
        File(dir, CLOUD).writeText(JSONObject().put("drive", fileId).toString())
        return true
    }

    /** Entri yang dihapus di ponsel ini sementara bundelnya masih di Drive: id entri → id file Drive. */
    fun remoteDeletes(): Map<String, String> {
        val j = readTombstones()
        return j.keys().asSequence().associateWith { j.optString(it) }.filterValues { it.isNotBlank() }
    }

    fun clearRemoteDelete(id: String) = editTombstones { it.remove(id) }

    /** Akun lain masuk: lupakan semua penanda unggah & penghapusan tertunda milik akun sebelumnya. */
    fun resetCloud() {
        root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.forEach { File(it, CLOUD).delete() }
        File(root, TOMBSTONES).delete()
    }

    /** Satu file zip berisi seluruh entri [id] (model, warna, gambar, G-code, parameter) untuk diunggah. */
    @Throws(IOException::class)
    fun writeBundle(id: String, out: File) {
        val dir = File(root, id)
        if (!validId(id) || !File(dir, ENTRY).isFile) throw IOException("Riwayat $id tidak ditemukan")
        ZipOutputStream(out.outputStream().buffered(1 shl 16)).use { zip ->
            for (name in BUNDLE_FILES) {
                val f = File(dir, name)
                if (!f.isFile) continue
                zip.putNextEntry(ZipEntry(name))
                f.inputStream().use { it.copyTo(zip, 1 shl 16) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Pasang bundel dari akun sebagai entri [id] (sudah diunggah sebagai [fileId]). Hanya nama file riwayat yang
     * dikenal yang dibaca; entri baru diumumkan setelah lengkap & `entry.json`-nya valid.
     */
    @Throws(IOException::class)
    fun installBundle(id: String, zip: File, fileId: String): HistoryEntry {
        if (!validId(id)) throw IOException("Id riwayat tidak valid: $id")
        root.mkdirs()
        val tmp = File(root, ".$id.in")
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw IOException("Folder riwayat tidak bisa dibuat")
        try {
            ZipInputStream(zip.inputStream().buffered(1 shl 16)).use { input ->
                while (true) {
                    val e = input.nextEntry ?: break
                    if (e.isDirectory || e.name !in BUNDLE_FILES) continue
                    File(tmp, e.name).outputStream().use { input.copyTo(it, 1 shl 16) }
                }
            }
            File(tmp, CLOUD).writeText(JSONObject().put("drive", fileId).toString())
            read(tmp) ?: throw IOException("Bundel riwayat $id rusak")
            val dir = File(root, id)
            if (dir.exists()) dir.deleteRecursively()
            if (!tmp.renameTo(dir)) throw IOException("Riwayat $id tidak bisa dipasang")
            return read(dir) ?: throw IOException("Bundel riwayat $id rusak")
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    private fun readTombstones(): JSONObject =
        runCatching { JSONObject(File(root, TOMBSTONES).readText()) }.getOrElse { JSONObject() }

    @Synchronized
    private fun editTombstones(edit: (JSONObject) -> Unit) {
        val j = readTombstones()
        edit(j)
        root.mkdirs()
        val f = File(root, TOMBSTONES)
        if (j.length() == 0) f.delete() else f.writeText(j.toString())
    }

    private fun validId(id: String) = id.isNotBlank() && !id.contains('/') && !id.contains('\\') && !id.startsWith(".") && id != ".."

    @Throws(IOException::class)
    fun loadMesh(e: HistoryEntry): Mesh = MeshColors.attach(MeshReader.read(e.modelFile, "${e.modelName}.stl").mesh, e.modelFile)

    private fun read(dir: File): HistoryEntry? {
        val f = File(dir, ENTRY)
        if (!f.isFile) return null
        return try {
            val j = JSONObject(f.readText())
            HistoryEntry(
                id = dir.name,
                createdAt = j.getLong("createdAt"),
                modelName = j.optString("modelName", "model"),
                gcodeName = j.optString("gcodeName", "print.gcode"),
                params = decodeParams(j.getJSONObject("params")),
                summary = decodeSummary(j.getJSONObject("summary")),
                printed = j.optBoolean("printed", false),
                dir = dir,
            )
        } catch (e: JSONException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    companion object {
        const val FORMAT = 1
        const val ENTRY = "entry.json"
        const val MODEL = "model.stl"
        const val THUMB = "thumb.png"
        const val GCODE = "print.gcode"
        /** Penanda sudah diunggah ke akun (id file Google Drive). */
        const val CLOUD = "cloud.json"
        private const val TOMBSTONES = ".cloud-deleted.json"
        private val BUNDLE_FILES = listOf(ENTRY, MODEL, "$MODEL.colors", THUMB, GCODE)

        /** STL biner dari segitiga mesh (normal dihitung ulang saat dibaca). */
        fun writeStl(mesh: Mesh, file: File) {
            val n = mesh.triangleCount
            file.outputStream().buffered(1 shl 16).use { out ->
                val title = "FilaTune K2 history: ${mesh.name}".toByteArray()
                out.write(title.copyOf(80))
                val b = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
                out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array())
                val t = mesh.tris
                for (i in 0 until n) {
                    b.clear()
                    b.putFloat(0f).putFloat(0f).putFloat(0f)
                    for (k in 0 until 9) b.putFloat(t[i * 9 + k])
                    b.putShort(0)
                    out.write(b.array(), 0, 50)
                }
            }
        }

        // ---------------------------------------------------------------- JSON

        fun encode(p: SliceParams): JSONObject = JSONObject()
            .put("filamentId", p.filamentId)
            .put("nozzle", p.nozzle)
            .put("option", p.option.name)
            .put("temps", JSONObject().apply {
                p.temps.nozzle?.let { put("nozzle", it) }
                p.temps.nozzleFirst?.let { put("nozzleFirst", it) }
                p.temps.bed?.let { put("bed", it) }
                p.temps.bedFirst?.let { put("bedFirst", it) }
                p.temps.chamber?.let { put("chamber", it) }
            })
            .put("support", encode(p.support))
            .put("brim", p.brim.name)
            .apply { p.infill?.let { put("infill", it.name) } }
            .apply { p.infillPercent?.let { put("infillPercent", it) } }
            .put("surface", JSONObject().apply {
                put("top", p.surface.top.name)
                put("bottom", p.surface.bottom.name)
                put("internal", p.surface.internal.name)
                p.surface.ironing?.let { put("ironing", it.name) }
                put("ironingPattern", p.surface.ironingPattern.name)
                p.surface.ironingFlow?.let { put("ironingFlow", it) }
                p.surface.ironingSpacing?.let { put("ironingSpacing", it) }
            })
            .put("tune", JSONObject().apply {
                p.tune.layerHeight?.let { put("layerHeight", it) }
                p.tune.walls?.let { put("walls", it) }
                p.tune.topLayers?.let { put("topLayers", it) }
                p.tune.bottomLayers?.let { put("bottomLayers", it) }
                p.tune.wallOrder?.let { put("wallOrder", it.name) }
                put("speedPercent", p.tune.speedPercent)
                if (!p.tune.speed.isDefault) put("speed", p.tune.speed.toJson())
            })
            .put("scalePercent", p.scalePercent)
            .put("orientation", JSONObject().put("x", p.orientation.x).put("y", p.orientation.y).put("z", p.orientation.z))
            .apply { if (!p.calibration.isEmpty) put("calibration", p.calibration.toJson()) }
            .apply { if (p.colorSlots.isNotEmpty()) put("colorSlots", org.json.JSONArray(p.colorSlots)) }
            .apply { p.filamentColor?.let { put("filamentColor", it) } }
            .apply {
                if (!p.plate.isDefault) put("plate", JSONObject().put("offsetX", p.plate.offsetX).put("offsetY", p.plate.offsetY).put("copies", p.plate.copies))
            }
            .apply {
                if (p.flexi != FlexiOptions()) put("flexi", FlexiCodec.encode(p.flexi))
            }
            .apply {
                if (p.purge != PurgeOptions()) put(
                    "purge",
                    JSONObject().put("start", p.purge.start.name).put("level", p.purge.level.name)
                        .put("intoInfill", p.purge.intoInfill).put("tower", p.purge.tower).put("wipeAfterChange", p.purge.wipe),
                )
            }
            .apply {
                if (p.supportMarks.isNotEmpty()) put(
                    "supportMarks",
                    org.json.JSONArray().apply {
                        p.supportMarks.forEach { m ->
                            put(JSONObject().put("x", m.x).put("y", m.y).put("z", m.z).put("r", m.radius).put("enforce", m.enforce))
                        }
                    },
                )
            }

        private fun encode(s: SupportOptions): JSONObject = JSONObject()
            .put("type", s.type.name)
            .put("style", s.style.name)
            .put("thresholdAngle", s.thresholdAngle)
            .put("onPlateOnly", s.onPlateOnly)
            .put("removeSmallOverhangs", s.removeSmallOverhangs)
            .put("supportBridges", s.supportBridges)
            .put("pattern", s.pattern.name)
            .put("patternSpacing", s.patternSpacing)
            .put("patternAngle", s.patternAngle)
            .put("wallLoops", s.wallLoops)
            .put("expansion", s.expansion)
            .apply { s.topZ?.let { put("topZ", it) } }
            .apply { s.bottomZ?.let { put("bottomZ", it) } }
            .apply { s.xyDistance?.let { put("xyDistance", it) } }
            .apply { s.topInterfaceLayers?.let { put("topInterfaceLayers", it) } }
            .apply { s.bottomInterfaceLayers?.let { put("bottomInterfaceLayers", it) } }
            .put("interfacePattern", s.interfacePattern.name)
            .put("interfaceSpacing", s.interfaceSpacing)
            .put("tree", JSONObject()
                .put("branchAngle", s.tree.branchAngle)
                .put("branchDistance", s.tree.branchDistance)
                .put("branchDiameter", s.tree.branchDiameter)
                .put("tipDiameter", s.tree.tipDiameter))
            .put("raftLayers", s.raftLayers)
            .put("raftExpansion", s.raftExpansion)
            .put("footLayers", s.footLayers)
            .put("footMargin", s.footMargin)
            .put("footConnect", s.footConnect)

        private fun encode(s: HistorySummary): JSONObject = JSONObject()
            .put("filamentName", s.filamentName)
            .put("quality", s.quality)
            .put("printSeconds", s.printSeconds)
            .put("grams", s.grams)
            .put("layers", s.layers)
            .put("layerHeight", s.layerHeight)
            .put("infill", s.infill)
            .put("sizeX", s.sizeX).put("sizeY", s.sizeY).put("sizeZ", s.sizeZ)

        private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, default: E): E =
            optString(key, "").let { name -> enumValues<E>().firstOrNull { it.name == name } ?: default }

        private inline fun <reified E : Enum<E>> JSONObject.enumOrNull(key: String): E? =
            if (!has(key)) null else optString(key, "").let { name -> enumValues<E>().firstOrNull { it.name == name } }

        private fun JSONObject.intOrNull(key: String): Int? = if (has(key)) optInt(key) else null
        private fun JSONObject.doubleOrNull(key: String): Double? = if (has(key)) optDouble(key).takeIf { it.isFinite() } else null

        fun decodeParams(j: JSONObject): SliceParams {
            val d = SupportOptions()
            val s = j.optJSONObject("support") ?: JSONObject()
            val tree = s.optJSONObject("tree") ?: JSONObject()
            val support = SupportOptions(
                type = s.enum("type", d.type),
                style = s.enum("style", d.style),
                thresholdAngle = s.optInt("thresholdAngle", d.thresholdAngle),
                onPlateOnly = s.optBoolean("onPlateOnly", d.onPlateOnly),
                removeSmallOverhangs = s.optBoolean("removeSmallOverhangs", d.removeSmallOverhangs),
                supportBridges = s.optBoolean("supportBridges", d.supportBridges),
                pattern = s.enum("pattern", SupportPattern.RECTILINEAR),
                patternSpacing = s.optDouble("patternSpacing", d.patternSpacing),
                patternAngle = s.optInt("patternAngle", d.patternAngle),
                wallLoops = s.optInt("wallLoops", d.wallLoops),
                expansion = s.optDouble("expansion", d.expansion),
                topZ = s.doubleOrNull("topZ"),
                bottomZ = s.doubleOrNull("bottomZ"),
                xyDistance = s.doubleOrNull("xyDistance"),
                topInterfaceLayers = s.intOrNull("topInterfaceLayers"),
                bottomInterfaceLayers = s.intOrNull("bottomInterfaceLayers"),
                interfacePattern = s.enum("interfacePattern", InterfacePattern.RECTILINEAR),
                interfaceSpacing = s.optDouble("interfaceSpacing", d.interfaceSpacing),
                tree = TreeOptions(
                    branchAngle = tree.optInt("branchAngle", d.tree.branchAngle),
                    branchDistance = tree.optDouble("branchDistance", d.tree.branchDistance),
                    branchDiameter = tree.optDouble("branchDiameter", d.tree.branchDiameter),
                    tipDiameter = tree.optDouble("tipDiameter", d.tree.tipDiameter),
                ),
                raftLayers = s.optInt("raftLayers", d.raftLayers),
                raftExpansion = s.optDouble("raftExpansion", d.raftExpansion),
                footLayers = s.optInt("footLayers", d.footLayers),
                footMargin = s.optDouble("footMargin", d.footMargin),
                footConnect = s.optBoolean("footConnect", d.footConnect),
            )
            val t = j.optJSONObject("temps") ?: JSONObject()
            val sf = j.optJSONObject("surface") ?: JSONObject()
            val ds = SurfaceOptions()
            val tu = j.optJSONObject("tune") ?: JSONObject()
            val o = j.optJSONObject("orientation") ?: JSONObject()
            return SliceParams(
                filamentId = j.getString("filamentId"),
                nozzle = j.getDouble("nozzle"),
                option = j.enum("option", ResultOption.STANDARD),
                temps = TempOverride(t.intOrNull("nozzle"), t.intOrNull("nozzleFirst"), t.intOrNull("bed"), t.intOrNull("bedFirst"), t.intOrNull("chamber")),
                support = support,
                brim = j.enum("brim", BrimMode.AUTO),
                infill = j.enumOrNull<InfillPattern>("infill"),
                infillPercent = j.intOrNull("infillPercent"),
                surface = SurfaceOptions(
                    top = sf.enum("top", ds.top),
                    bottom = sf.enum("bottom", ds.bottom),
                    internal = sf.enum("internal", ds.internal),
                    ironing = sf.enumOrNull<IroningType>("ironing"),
                    ironingPattern = sf.enum("ironingPattern", IroningPattern.RECTILINEAR),
                    ironingFlow = sf.intOrNull("ironingFlow"),
                    ironingSpacing = sf.doubleOrNull("ironingSpacing"),
                ),
                tune = TuneOptions(
                    layerHeight = tu.doubleOrNull("layerHeight"),
                    walls = tu.intOrNull("walls"),
                    topLayers = tu.intOrNull("topLayers"),
                    bottomLayers = tu.intOrNull("bottomLayers"),
                    wallOrder = tu.enumOrNull<WallOrder>("wallOrder"),
                    speedPercent = tu.optInt("speedPercent", 100),
                    speed = SpeedTune.fromJson(tu.optJSONObject("speed")),
                ),
                scalePercent = j.optDouble("scalePercent", 100.0),
                orientation = Orientation(o.optDouble("x", 0.0), o.optDouble("y", 0.0), o.optDouble("z", 0.0)),
                calibration = CalibrationValues.fromJson(j.optJSONObject("calibration")),
                colorSlots = j.optJSONArray("colorSlots")?.let { a -> (0 until a.length()).map { a.optString(it, "") }.take(MeshColors.MAX_COLORS) } ?: emptyList(),
                filamentColor = FilamentColors.normalize(j.optString("filamentColor", "")),
                plate = j.optJSONObject("plate")?.let { pl ->
                    PlateLayout(
                        pl.optDouble("offsetX", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        pl.optDouble("offsetY", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        pl.optInt("copies", 1).coerceIn(1, PlateLayout.MAX_COPIES),
                    )
                } ?: PlateLayout(),
                flexi = FlexiCodec.decode(j.optJSONObject("flexi")),
                purge = j.optJSONObject("purge")?.let { pg ->
                    PurgeOptions(
                        start = pg.enum("start", StartPurge.ECO),
                        level = pg.enum("level", PurgeLevel.AUTO),
                        intoInfill = pg.optBoolean("intoInfill", true),
                        tower = pg.optBoolean("tower", true),
                        // Kunci baru sejak lap nozzle bawaan mati (2.8.1): nilai "wipe" lama (bawaan nyala) diabaikan.
                        wipe = pg.optBoolean("wipeAfterChange", false),
                    )
                } ?: PurgeOptions(),
                supportMarks = j.optJSONArray("supportMarks")?.let { a ->
                    (0 until minOf(a.length(), SupportMark.MAX_MARKS)).mapNotNull { k ->
                        val m = a.optJSONObject(k) ?: return@mapNotNull null
                        val x = m.optDouble("x"); val y = m.optDouble("y"); val z = m.optDouble("z"); val r = m.optDouble("r")
                        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !r.isFinite()) null
                        else SupportMark(x, y, z, r.coerceIn(SupportMark.RADIUS_RANGE), m.optBoolean("enforce", true))
                    }
                } ?: emptyList(),
            )
        }

        private fun decodeSummary(j: JSONObject) = HistorySummary(
            filamentName = j.optString("filamentName", ""),
            quality = j.optString("quality", ""),
            printSeconds = j.optDouble("printSeconds", 0.0),
            grams = j.optDouble("grams", 0.0),
            layers = j.optInt("layers", 0),
            layerHeight = j.optDouble("layerHeight", 0.0),
            infill = j.optString("infill", ""),
            sizeX = j.optDouble("sizeX", 0.0), sizeY = j.optDouble("sizeY", 0.0), sizeZ = j.optDouble("sizeZ", 0.0),
        )
    }
}
