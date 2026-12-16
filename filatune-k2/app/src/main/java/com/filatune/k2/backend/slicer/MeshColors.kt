package com.filatune.k2.backend.slicer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/**
 * Satu warna model. [argb] = warna tampilan; [extruder] = nomor filamen di proyek asal (Creality Print / Orca /
 * Bambu / PrusaSlicer, mulai 1) bila warnanya berasal dari pilihan filamen, null bila dari warna/material di file.
 */
data class ModelColor(val argb: Int, val name: String, val extruder: Int? = null) {
    val hex: String get() = "#%06X".format(argb and 0xFFFFFF)
}

/**
 * Warna per segitiga: [ids]`[t]` = indeks [palette] untuk segitiga t (urutan sama dengan Mesh.tris).
 * Hanya dibuat bila model punya ≥ 2 warna.
 */
class MeshColors(val ids: ByteArray, val palette: List<ModelColor>) {
    init {
        require(palette.size in 2..MAX_COLORS) { "Jumlah warna model harus 2..$MAX_COLORS" }
    }

    fun id(triangle: Int): Int = ids[triangle].toInt() and 0xFF

    /** Luas permukaan per warna (mm²) dari segitiga [tris]. */
    fun areas(tris: FloatArray): DoubleArray {
        val out = DoubleArray(palette.size)
        val t = FloatArray(9)
        for (k in ids.indices) {
            System.arraycopy(tris, k * 9, t, 0, 9)
            out[id(k)] += MeshStats.triangleArea(t)
        }
        return out
    }

    companion object {
        /** CFS paling banyak 4 unit × 4 slot. */
        const val MAX_COLORS = 16

        /** Warna pengganti untuk filamen/material tanpa warna di file. */
        val DEFAULTS = intArrayOf(
            0xFFE6E6E6.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(),
            0xFFFDD835.toInt(), 0xFF8E24AA.toInt(), 0xFFFB8C00.toInt(), 0xFF00ACC1.toInt(),
            0xFF6D4C41.toInt(), 0xFF212121.toInt(), 0xFFEC407A.toInt(), 0xFF7CB342.toInt(),
            0xFF3949AB.toInt(), 0xFF00897B.toInt(), 0xFFC0CA33.toInt(), 0xFF757575.toInt(),
        )

        /**
         * "#RRGGBB", "#RRGGBBAA" (3MF), "#AARRGGBB" tidak dipakai; "RRGGBB" tanpa # juga diterima. Alfa diabaikan
         * (filamen tidak tembus pandang di layar slicer).
         */
        fun parseHex(s: String?): Int? {
            val h = s?.trim()?.removePrefix("#") ?: return null
            if (h.length != 6 && h.length != 8) return null
            val v = h.substring(0, 6).toLongOrNull(16) ?: return null
            return (0xFF000000L or v).toInt()
        }

        /** Jarak warna yang mendekati penglihatan (redmean), 0..± 765. */
        fun distance(a: Int, b: Int): Double {
            val r1 = (a shr 16) and 0xFF; val g1 = (a shr 8) and 0xFF; val b1 = a and 0xFF
            val r2 = (b shr 16) and 0xFF; val g2 = (b shr 8) and 0xFF; val b2 = b and 0xFF
            val rm = (r1 + r2) / 2.0
            val dr = (r1 - r2).toDouble(); val dg = (g1 - g2).toDouble(); val db = (b1 - b2).toDouble()
            return sqrt((2 + rm / 256) * dr * dr + 4 * dg * dg + (2 + (255 - rm) / 256) * db * db)
        }

        // ---------- File pendamping (sesi & riwayat menyimpan mesh sebagai STL biner) ----------

        private const val MAGIC = 0x46544D43 // "FTMC"
        private const val VERSION = 1

        /** File warna di samping file mesh [meshFile] (mis. model.stl → model.stl.colors). */
        fun sidecar(meshFile: File) = File(meshFile.path + ".colors")

        /** Simpan (atau hapus bila model satu warna) file warna pendamping [meshFile]. */
        fun writeSidecar(mesh: Mesh, meshFile: File) {
            val f = sidecar(meshFile)
            val c = mesh.colors
            if (c == null) f.delete() else write(c, f)
        }

        /** [mesh] yang dibaca dari [meshFile] (STL tanpa warna) dengan warna dari file pendampingnya bila cocok. */
        fun attach(mesh: Mesh, meshFile: File): Mesh {
            if (mesh.colors != null) return mesh
            val c = read(sidecar(meshFile), mesh.triangleCount) ?: return mesh
            return Mesh(mesh.name, mesh.tris, c)
        }

        fun write(colors: MeshColors, file: File) {
            DataOutputStream(file.outputStream().buffered(1 shl 16)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(colors.palette.size)
                for (c in colors.palette) {
                    out.writeInt(c.argb)
                    out.writeUTF(c.name.take(200))
                    out.writeInt(c.extruder ?: 0)
                }
                out.writeInt(colors.ids.size)
                out.write(colors.ids)
            }
        }

        /** Warna untuk mesh berisi [triangles] segitiga; null bila file tidak ada, rusak, atau tidak cocok. */
        fun read(file: File, triangles: Int): MeshColors? {
            if (!file.isFile) return null
            return try {
                DataInputStream(file.inputStream().buffered(1 shl 16)).use { input ->
                    if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
                    val n = input.readInt()
                    if (n !in 2..MAX_COLORS) return null
                    val palette = List(n) {
                        val argb = input.readInt()
                        val name = input.readUTF()
                        val ext = input.readInt()
                        ModelColor(argb, name, ext.takeIf { it > 0 })
                    }
                    val count = input.readInt()
                    if (count != triangles) return null
                    val ids = ByteArray(count)
                    input.readFully(ids)
                    if (ids.any { (it.toInt() and 0xFF) >= n }) return null
                    MeshColors(ids, palette)
                }
            } catch (_: IOException) {
                null
            }
        }
    }
}
