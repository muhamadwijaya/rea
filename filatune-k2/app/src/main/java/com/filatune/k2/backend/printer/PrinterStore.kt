package com.filatune.k2.backend.printer

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Satu printer di daftar: nama tampilan, alamat LAN, mode (null = deteksi otomatis), dan foto opsional. */
data class SavedPrinter(
    val id: String,
    val name: String,
    val host: String,
    val protocol: PrinterProtocol?,
    /** Nama file foto di [PrinterStore.photoDir], atau null. */
    val photo: String? = null,
)

/**
 * Daftar printer dan pilihan tampilan tab Printer yang disimpan di perangkat (tidak dikirim ke mana pun).
 * Pemilik tunggal identitas printer: nama, alamat, mode, dan foto hanya dibaca/ditulis lewat kelas ini.
 * Pengaturan per printer lain (sumber filamen, kamera, sambung otomatis) ada di [prefsFor].
 */
class PrinterStore(context: Context) {
    private val app = context.applicationContext
    private val sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    val photoDir = File(app.filesDir, "printer-photos")

    /** Daftar tersimpan. Saat pertama kali dipakai, printer tunggal versi lama dipindahkan ke daftar. */
    fun load(): List<SavedPrinter> {
        if (!sp.contains(KEY_LIST)) migrate()
        val text = sp.getString(KEY_LIST, null) ?: return emptyList()
        return try {
            val arr = JSONArray(text)
            (0 until arr.length()).mapNotNull { i -> decode(arr.optJSONObject(i)) }.distinctBy { it.id }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    fun save(list: List<SavedPrinter>) {
        val arr = JSONArray()
        list.forEach { arr.put(encode(it)) }
        sp.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    /** Printer yang detailnya tampil di tab Printer. */
    var activeId: String?
        get() = sp.getString(KEY_ACTIVE, null)
        set(value) = sp.edit().putString(KEY_ACTIVE, value).apply()

    /** Jumlah kotak kamera (1–4). */
    var cameraLayout: Int
        get() = sp.getInt(KEY_CAM_LAYOUT, 1).coerceIn(1, MAX_CAMERAS)
        set(value) = sp.edit().putInt(KEY_CAM_LAYOUT, value.coerceIn(1, MAX_CAMERAS)).apply()

    /** Printer per kotak kamera (null = kosong); selalu [MAX_CAMERAS] elemen. */
    var cameraSlots: List<String?>
        get() {
            val arr = runCatching { JSONArray(sp.getString(KEY_CAM_SLOTS, "[]")) }.getOrNull()
            return List(MAX_CAMERAS) { i -> arr?.optString(i)?.takeIf { it.isNotEmpty() && it != "null" } }
        }
        set(value) {
            val arr = JSONArray()
            List(MAX_CAMERAS) { value.getOrNull(it) }.forEach { arr.put(it ?: "") }
            sp.edit().putString(KEY_CAM_SLOTS, arr.toString()).apply()
        }

    /** Printer yang tampil di Live print 3D. */
    var liveId: String?
        get() = sp.getString(KEY_LIVE, null)
        set(value) = sp.edit().putString(KEY_LIVE, value).apply()

    /** Printer yang terakhir dipilih untuk mencetak (dicentang lagi di dialog kirim berikutnya). */
    var lastTargets: Set<String>
        get() = sp.getStringSet(KEY_TARGETS, null)?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet(KEY_TARGETS, value.toSet()).apply()

    /** Pengaturan per printer. Printer hasil migrasi tetap memakai file pengaturan versi lama. */
    fun prefsFor(id: String) = PrinterPrefs(app, prefsName(id))

    /** Folder cache G-code live print untuk printer [id]. */
    fun liveDir(id: String) = File(app.filesDir, if (id == LEGACY_ID) "live-gcode" else "live-gcode-$id")

    /** Hapus semua file milik printer [id] (pengaturan, foto, cache live). Daftar diubah terpisah lewat [save]. */
    fun forget(p: SavedPrinter) {
        app.deleteSharedPreferences(prefsName(p.id))
        p.photo?.let { photoFile(it).delete() }
        liveDir(p.id).deleteRecursively()
    }

    fun photoFile(name: String) = File(photoDir, name)

    private fun prefsName(id: String) = if (id == LEGACY_ID) LEGACY_PREFS else "printer-$id"

    private fun migrate() {
        val old = app.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val host = old.getString("host", "").orEmpty().trim()
        val list = if (host.isEmpty()) {
            emptyList()
        } else {
            val protocol = old.getString("protocol", null)?.let { n -> PrinterProtocol.entries.firstOrNull { it.name == n } }
            listOf(SavedPrinter(LEGACY_ID, DEFAULT_NAME, host, protocol))
        }
        save(list)
        if (list.isNotEmpty()) {
            activeId = LEGACY_ID
            liveId = LEGACY_ID
            cameraSlots = listOf(LEGACY_ID)
        }
        // Alamat & mode sekarang dimiliki daftar ini; salinan lama dihapus agar tidak ada dua sumber.
        old.edit().remove("host").remove("protocol").apply()
    }

    companion object {
        const val MAX_CAMERAS = 4
        const val DEFAULT_NAME = "K2 Pro"
        /** Id printer yang dipindahkan dari versi lama (memakai file pengaturan "printer"). */
        const val LEGACY_ID = "k2"
        private const val LEGACY_PREFS = "printer"
        private const val FILE = "printers"
        private const val KEY_LIST = "list"
        private const val KEY_ACTIVE = "active"
        private const val KEY_CAM_LAYOUT = "cameraLayout"
        private const val KEY_CAM_SLOTS = "cameraSlots"
        private const val KEY_LIVE = "live"
        private const val KEY_TARGETS = "targets"

        fun newId(now: Long = System.currentTimeMillis()) = "p$now${(Math.random() * 1000).toInt()}"

        private fun encode(p: SavedPrinter) = JSONObject()
            .put("id", p.id)
            .put("name", p.name)
            .put("host", p.host)
            .put("protocol", p.protocol?.name ?: JSONObject.NULL)
            .put("photo", p.photo ?: JSONObject.NULL)

        private fun decode(j: JSONObject?): SavedPrinter? {
            if (j == null) return null
            val id = j.optString("id").takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() } } ?: return null
            val host = j.optString("host").trim()
            if (host.isEmpty()) return null
            return SavedPrinter(
                id = id,
                name = j.optString("name").trim().ifEmpty { DEFAULT_NAME },
                host = host,
                protocol = j.optString("protocol").let { n -> PrinterProtocol.entries.firstOrNull { it.name == n } },
                photo = j.optString("photo").takeIf { it.isNotBlank() && it != "null" && '/' !in it && !it.startsWith(".") },
            )
        }
    }
}
