package com.filatune.k2.backend.printer

import org.json.JSONObject

/**
 * Arti kode error CFS K2. Teksnya terjemahan pesan firmware Klipper K2 yang open source
 * ("!! {"code":"key8xx", "msg": …}"). Printer mengirim objek `err` {errcode, key} lewat websocket.
 */
object K2Errors {
    private val CFS = mapOf(
        831 to "komunikasi dengan CFS terputus (RS-485 timeout)",
        834 to "perintah ke CFS ditolak (parameter salah)",
        835 to "gagal memuat filamen: kemungkinan tersangkut di sambungan CFS",
        836 to "gagal memuat filamen: tersangkut antara sambungan dan sensor filamen",
        837 to "gagal memuat filamen: tersangkut antara sensor filamen dan gigi ekstruder",
        838 to "filamen melewati sambungan tetapi tidak keluar dari CFS",
        839 to "tidak ada filamen di posisi keluar CFS",
        840 to "status CFS tidak sesuai dengan aksi yang sedang berjalan",
        841 to "pisau pemotong filamen tidak kembali",
        843 to "RFID filamen tidak terbaca dengan benar",
        844 to "sambungan selang pneumatik tidak normal (mungkin tertekuk)",
        845 to "nozzle tersumbat",
        846 to "cetak kosong: CFS memasok filamen lebih lambat dari ekstruder",
        847 to "cetak kosong: filamen terlilit di spool",
        848 to "filamen mungkin putus di sambungan",
        849 to "gagal menarik filamen keluar dari sambungan",
        850 to "penarikan filamen tak terduga (beberapa sambungan aktif)",
        851 to "penarikan filamen: buffer tidak mencapai batas kosong",
        852 to "periksa sensor filamen ekstruder dan CFS",
        853 to "sensor kelembapan CFS error",
        855 to "posisi pemotong filamen salah",
        856 to "pemotong filamen tidak terdeteksi",
        857 to "motor CFS kelebihan beban",
        858 to "memori (EEPROM) CFS error",
        859 to "roda pengukur filamen CFS error",
        860 to "buffer filamen CFS error",
        861 to "pembaca RFID kiri CFS error",
        862 to "pembaca RFID kanan CFS error",
        863 to "filamen sudah ditarik tetapi sensor masih mendeteksi filamen",
        864 to "memuat filamen: buffer tidak mencapai batas penuh",
        865 to "gagal menarik filamen keluar dari sambungan",
    )

    /** Pesan untuk objek `err` printer, mis. "kode error 2, key 841: pisau pemotong filamen tidak kembali"; null bila tidak ada error. */
    fun describe(err: JSONObject?): String? {
        val code = err?.optInt("errcode", 0) ?: 0
        val key = err?.optInt("key", 0) ?: 0
        if (code == 0 && key == 0) return null
        val parts = buildList {
            if (code != 0) add("kode error $code")
            if (key != 0) add("key $key")
        }.joinToString(", ")
        val meaning = CFS[key] ?: CFS[code]
        return if (meaning != null) "$parts: $meaning" else parts
    }
}
