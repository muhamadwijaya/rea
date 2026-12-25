package id.studio3d.app.core

/** Pintu ke inti Rust (folder core/). Semua data lewat sebagai JSON. */
object Native {
    init { System.loadLibrary("studio") }

    @JvmStatic external fun open(setup: String, host: Any): Long
    /** Mengembalikan {"ok": …} atau {"error": "…"}; menahan thread sampai selesai. */
    @JvmStatic external fun call(app: Long, cmd: String, arg: String): String
    @JvmStatic external fun mesh(name: String, a: Int, b: Int): ByteArray
    @JvmStatic external fun officeOpen(people: Int, seed: Long): Long
    @JvmStatic external fun officeRoom(id: Long, accent: Int, night: Int): ByteArray
    @JvmStatic external fun officeStep(id: Long, dt: Float, busy: BooleanArray): FloatArray
    /** Enam angka tiap bidang: x, y, z, arah (derajat), lebar, tinggi. Urutannya papan tulis, TV, lalu monitor tiap meja. */
    @JvmStatic external fun officeScreens(id: Long): FloatArray
    /** Nomor percakapan, atau 0 bila salah satunya masih bicara dengan orang lain. */
    @JvmStatic external fun officeTalk(id: Long, from: Int, to: Int, say: Float, reply: Float, scold: Boolean): Int
    /** Karyawan yang bisa terbang menempuh jalan jauh di udara. */
    @JvmStatic external fun officeWings(id: Long, who: Int, on: Boolean)
    @JvmStatic external fun officeClose(id: Long)
}
