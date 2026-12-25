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
    @JvmStatic external fun officeClose(id: Long)
}
