package id.studio3d.app.core

/** Pintu ke inti Rust (folder core/). Semua data lewat sebagai JSON. */
object Native {
    init { System.loadLibrary("studio") }

    @JvmStatic external fun open(setup: String, host: Any): Long
    /** Mengembalikan {"ok": …} atau {"error": "…"}; menahan thread sampai selesai. */
    @JvmStatic external fun call(app: Long, cmd: String, arg: String): String
    @JvmStatic external fun mesh(name: String, a: Int, b: Int): ByteArray
    /** Koreografi dari core/src/motion.rs dan troupe.rs. [what] 0: gerak benda, 1: bagian-bagiannya, 2: perpindahan kamera, 3: rombongan karakter. */
    @JvmStatic external fun motion(what: Int, action: String, v: FloatArray): FloatArray
    /** Benda yang sama sebagai kartun 2D bergaris tepi; [wide] tebal garisnya, lihat core/src/toon.rs. */
    @JvmStatic external fun toon(glb: ByteArray, wide: Float): ByteArray
    /** Karakter bergerak yang tiap geraknya tidak meninggalkan sisa ke gerak berikutnya. */
    @JvmStatic external fun steady(glb: ByteArray): ByteArray
    /** Film ninja 2D dari core/src/anime; [reel] susunannya, hasilnya nomor untuk [animeNext] dan [animeClose]. */
    @JvmStatic external fun animeOpen(reel: String): Long
    /** Gambar berikutnya sebagai RGBA ke [page], ByteBuffer langsung; false bila filmnya habis. */
    @JvmStatic external fun animeNext(id: Long, page: java.nio.ByteBuffer): Boolean
    @JvmStatic external fun animeClose(id: Long)
    @JvmStatic external fun officeOpen(people: Int, seed: Long): Long
    /** Bagian kapal menurut nomornya; daftarnya di core/src/ship.rs. */
    @JvmStatic external fun officePart(id: Long, part: Int, accent: Int): ByteArray
    @JvmStatic external fun officeStep(id: Long, dt: Float, busy: BooleanArray): FloatArray
    /** Enam angka tiap bidang: x, y, z, arah (derajat), lebar, tinggi. Urutannya papan tulis, TV, lalu monitor tiap meja. */
    @JvmStatic external fun officeScreens(id: Long): FloatArray
    /** Nomor percakapan, atau 0 bila salah satunya masih bicara dengan orang lain. */
    @JvmStatic external fun officeTalk(id: Long, from: Int, to: Int, lines: FloatArray, scold: Boolean): Int
    /** Ada tontonan di layar besar, jadi yang luang berkumpul menonton. */
    @JvmStatic external fun officeFilm(id: Long, on: Boolean)
    /** Karyawan yang bisa terbang menempuh jalan jauh di udara. */
    @JvmStatic external fun officeWings(id: Long, who: Int, on: Boolean)
    /** Benda milik pemilik, tujuh angka tiap benda: nomor tetap, x, z, arah (derajat), jari-jari, berkeliaran, dan bisa dipakai. */
    @JvmStatic external fun officeFurnish(id: Long, things: FloatArray)
    /** Empat angka tiap benda: x, z, arah (radian), dan kecepatan jalannya. */
    @JvmStatic external fun officeStuff(id: Long): FloatArray
    @JvmStatic external fun officeClose(id: Long)
}
