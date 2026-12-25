package id.studio3d.app.render

import id.studio3d.app.core.Prop
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pembuat model low-poly. Hasilnya GLB standar sehingga dimuat lewat jalur yang sama dengan maskot. */
class MeshBuilder {
    private class V(val x: Float, val y: Float, val z: Float)
    private val parts = LinkedHashMap<Int, MutableList<Float>>()
    private var ox = 0f; private var oy = 0f; private var oz = 0f; private var tilt = 0f

    /** Menempatkan bentuk berikutnya; [deg] memutar terhadap sumbu Z. */
    fun at(x: Float, y: Float, z: Float = 0f, deg: Float = 0f) = apply { ox = x; oy = y; oz = z; tilt = deg * PI.toFloat() / 180 }

    private fun place(v: V): V {
        val c = cos(tilt); val s = sin(tilt)
        return V(v.x * c - v.y * s + ox, v.x * s + v.y * c + oy, v.z + oz)
    }

    private fun tri(color: Int, a: V, b: V, c: V) {
        val p = place(a); val q = place(b); val r = place(c)
        val ux = q.x - p.x; val uy = q.y - p.y; val uz = q.z - p.z
        val vx = r.x - p.x; val vy = r.y - p.y; val vz = r.z - p.z
        val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
        val l = sqrt(nx * nx + ny * ny + nz * nz)
        if (l < 1e-9f) return
        val out = parts.getOrPut(color) { mutableListOf() }
        for (v in listOf(p, q, r)) out += listOf(v.x, v.y, v.z, nx / l, ny / l, nz / l)
    }

    private fun quad(color: Int, a: V, b: V, c: V, d: V) { tri(color, a, b, c); tri(color, a, c, d) }

    /** Benda putar: [profile] berisi pasangan (jari-jari, tinggi) dari bawah ke atas. */
    fun lathe(color: Int, profile: List<Pair<Float, Float>>, sides: Int = 14) = apply {
        fun v(i: Int, k: Int): V {
            val a = 2 * PI.toFloat() * (k % sides) / sides
            return V(profile[i].first * cos(a), profile[i].second, -profile[i].first * sin(a))
        }
        for (i in 0 until profile.size - 1) for (k in 0 until sides) quad(color, v(i, k), v(i, k + 1), v(i + 1, k + 1), v(i + 1, k))
    }

    fun box(color: Int, w: Float, h: Float, d: Float) = apply {
        val x = w / 2; val y = h / 2; val z = d / 2
        prism(color, listOf(-x to -y, x to -y, x to y, -x to y), z * 2)
    }

    fun cylinder(color: Int, r: Float, h: Float, top: Float = r, sides: Int = 14) =
        lathe(color, listOf(0f to -h / 2, r to -h / 2, top to h / 2, 0f to h / 2), sides)

    fun sphere(color: Int, r: Float, squash: Float = 1f, rings: Int = 8) = lathe(
        color, (0..rings).map { i -> val a = PI.toFloat() * i / rings - PI.toFloat() / 2; r * cos(a) to r * squash * sin(a) }, 14,
    )

    /** Koin atau cakram yang menghadap kamera. */
    fun disc(color: Int, r: Float, depth: Float, sides: Int = 24) =
        prism(color, (0 until sides).map { val a = 2 * PI.toFloat() * it / sides; r * cos(a) to r * sin(a) }, depth)

    /** Ekstrusi poligon berlawanan arah jarum jam; poligon harus terlihat utuh dari titik pusatnya. */
    fun prism(color: Int, outline: List<Pair<Float, Float>>, depth: Float) = apply {
        val z = depth / 2
        val cx = outline.map { it.first }.average().toFloat(); val cy = outline.map { it.second }.average().toFloat()
        for (i in outline.indices) {
            val (ax, ay) = outline[i]; val (bx, by) = outline[(i + 1) % outline.size]
            tri(color, V(cx, cy, z), V(ax, ay, z), V(bx, by, z))
            tri(color, V(cx, cy, -z), V(bx, by, -z), V(ax, ay, -z))
            quad(color, V(ax, ay, z), V(ax, ay, -z), V(bx, by, -z), V(bx, by, z))
        }
    }

    fun toGlb(): ByteArray {
        val bin = ByteArrayOutputStream()
        val accessors = mutableListOf<String>(); val views = mutableListOf<String>()
        val primitives = mutableListOf<String>(); val materials = mutableListOf<String>()
        for ((color, data) in parts) {
            val n = data.size / 6
            val start = bin.size()
            val buf = ByteBuffer.allocate(data.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (k in 0..1) for (i in 0 until n) for (j in 0..2) buf.putFloat(data[i * 6 + k * 3 + j])
            bin.write(buf.array())
            views += """{"buffer":0,"byteOffset":$start,"byteLength":${n * 12}}"""
            views += """{"buffer":0,"byteOffset":${start + n * 12},"byteLength":${n * 12}}"""
            val lo = (0..2).map { j -> (0 until n).minOf { data[it * 6 + j] } }
            val hi = (0..2).map { j -> (0 until n).maxOf { data[it * 6 + j] } }
            accessors += """{"bufferView":${views.size - 2},"componentType":5126,"count":$n,"type":"VEC3","min":$lo,"max":$hi}"""
            accessors += """{"bufferView":${views.size - 1},"componentType":5126,"count":$n,"type":"VEC3"}"""
            primitives += """{"attributes":{"POSITION":${accessors.size - 2},"NORMAL":${accessors.size - 1}},"material":${materials.size}}"""
            val rgb = linear(color)
            val glow = if (color ushr 24 == GLOW) ""","emissiveFactor":[${rgb.joinToString { (it * 0.6f).toString() }}]""" else ""
            materials += """{"pbrMetallicRoughness":{"baseColorFactor":[${rgb.joinToString()},1],"metallicFactor":0,"roughnessFactor":0.6}$glow}"""
        }
        return packGlb(
            """{"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],"meshes":[{"primitives":$primitives}],""" +
                """"materials":$materials,"accessors":$accessors,"bufferViews":$views,"buffers":[{"byteLength":${bin.size()}}]}""",
            bin.toByteArray(),
        )
    }

    companion object {
        /** Byte alpha ini menandai warna yang menyala sendiri. */
        const val GLOW = 0xEE
        fun glow(rgb: Int) = (GLOW shl 24) or (rgb and 0xFFFFFF)

        fun linear(color: Int): List<Float> = listOf(16, 8, 0).map { s ->
            val c = ((color shr s) and 0xFF) / 255f
            if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }

        fun packGlb(json: String, bin: ByteArray): ByteArray {
            val j = json.toByteArray().let { it.copyOf((it.size + 3) / 4 * 4).also { p -> p.fill(' '.code.toByte(), it.size) } }
            val b = bin.copyOf((bin.size + 3) / 4 * 4)
            return ByteBuffer.allocate(28 + j.size + b.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46546C67).putInt(2).putInt(28 + j.size + b.size)
                .putInt(j.size).putInt(0x4E4F534A).put(j).putInt(b.size).putInt(0x004E4942).put(b).array()
        }

        /** Bidang bertekstur tanpa pencahayaan untuk teks dan latar gradasi; teksturnya diganti saat berjalan. */
        fun texturedQuad(blend: Boolean): ByteArray {
            val png = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888).let { bmp ->
                ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
            val buf = ByteBuffer.allocate(6 * 20 + png.size).order(ByteOrder.LITTLE_ENDIAN)
            val corners = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to -1f, 1f to 1f, -1f to 1f)
            for ((x, y) in corners) buf.putFloat(x).putFloat(y).putFloat(0f)
            for ((x, y) in corners) buf.putFloat((x + 1) / 2).putFloat((1 - y) / 2)
            buf.put(png)
            return packGlb(
                """{"asset":{"version":"2.0"},"extensionsUsed":["KHR_materials_unlit"],"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
                "meshes":[{"primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1},"material":0}]}],
                "materials":[{"extensions":{"KHR_materials_unlit":{}},"doubleSided":true,"alphaMode":"${if (blend) "BLEND" else "OPAQUE"}",
                "pbrMetallicRoughness":{"baseColorTexture":{"index":0}}}],
                "textures":[{"source":0}],"images":[{"bufferView":2,"mimeType":"image/png"}],
                "accessors":[{"bufferView":0,"componentType":5126,"count":6,"type":"VEC3","min":[-1,-1,0],"max":[1,1,0]},
                {"bufferView":1,"componentType":5126,"count":6,"type":"VEC2"}],
                "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":72},{"buffer":0,"byteOffset":72,"byteLength":48},
                {"buffer":0,"byteOffset":120,"byteLength":${png.size}}],"buffers":[{"byteLength":${120 + png.size}}]}""",
                buf.array(),
            )
        }
    }
}

object PropFactory {
    /** Properti yang melayang di samping maskot; sisanya berdiri di tanah. */
    val floating = setOf(Prop.KOIN, Prop.HATI, Prop.BINTANG, Prop.PLANET, Prop.AWAN, Prop.LAMPU_IDE, Prop.PETIR, Prop.TANDA_TANYA, Prop.PONSEL, Prop.ROKET)

    fun ground(color: Int) = MeshBuilder().at(0f, -0.25f).cylinder(color, 40f, 0.5f, sides = 48).toGlb()
    fun stage(color: Int, rim: Int) = MeshBuilder().at(0f, -0.1f).cylinder(color, 1.7f, 0.24f, sides = 40)
        .at(0f, -0.03f).cylinder(rim, 1.85f, 0.06f, sides = 40).toGlb()

    /** Semua properti kira-kira muat dalam kubus 1 satuan; yang berdiri dimulai dari y = 0. */
    fun build(p: Prop): ByteArray = MeshBuilder().apply {
        when (p) {
            Prop.POHON -> at(0f, 0.2f).cylinder(0x8A5A3B, 0.08f, 0.4f).at(0f, 0.6f).cylinder(0x3E9B4F, 0.38f, 0.55f, 0.1f, 9)
                .at(0f, 0.95f).cylinder(0x4DB560, 0.28f, 0.5f, 0f, 9)
            Prop.GEDUNG -> {
                at(0f, 0.8f).box(0x5B7DB1, 0.6f, 1.6f, 0.5f).at(0f, 1.63f).box(0x47628C, 0.66f, 0.08f, 0.56f)
                for (r in 0..4) for (c in -1..1) at(c * 0.18f, 0.3f + r * 0.27f, 0.25f).box(MeshBuilder.glow(0xFFE08A), 0.1f, 0.14f, 0.03f)
            }
            Prop.RUMAH -> at(0f, 0.3f).box(0xF7E3C4, 0.8f, 0.6f, 0.6f).at(0f, 0.6f).prism(0xD9503F, listOf(-0.5f to 0f, 0.5f to 0f, 0f to 0.4f), 0.7f)
                .at(0f, 0.2f, 0.3f).box(0x7A4B32, 0.18f, 0.4f, 0.04f).at(0.26f, 0.35f, 0.3f).box(0x8FD3F4, 0.16f, 0.16f, 0.04f)
            Prop.KOIN -> disc(0xF2B01E, 0.42f, 0.1f).disc(0xFFD54A, 0.33f, 0.14f).box(0xD98E00, 0.08f, 0.36f, 0.18f)
            Prop.ROKET -> at(0f, 0.05f).lathe(0xF5F5F5, listOf(0f to -0.4f, 0.16f to -0.4f, 0.2f to -0.05f, 0.15f to 0.25f))
                .at(0f, 0.05f).lathe(0xE8423F, listOf(0.15f to 0.25f, 0.08f to 0.43f, 0f to 0.52f))
                .at(-0.22f, -0.28f).box(0xE8423F, 0.14f, 0.26f, 0.05f).at(0.22f, -0.28f).box(0xE8423F, 0.14f, 0.26f, 0.05f)
                .at(0f, 0.12f, 0.17f).sphere(0x4FC3F7, 0.07f).at(0f, -0.48f).cylinder(MeshBuilder.glow(0xFF9A2E), 0.02f, 0.3f, 0.11f)
            Prop.PONSEL -> box(0x22262E, 0.5f, 0.95f, 0.07f).at(0f, 0.02f, 0.04f).box(MeshBuilder.glow(0x4AA8FF), 0.43f, 0.78f, 0.02f)
                .at(0f, 0.15f, 0.06f).box(0xFFFFFF, 0.28f, 0.2f, 0.02f).at(0f, -0.12f, 0.06f).box(0xFFFFFF, 0.28f, 0.05f, 0.02f)
            Prop.HATI -> prism(0xF0405E, (0 until 40).map {
                val a = 2 * PI * it / 40
                val s = sin(a)
                (0.028 * 16 * s * s * s).toFloat() to (0.028 * (13 * cos(a) - 5 * cos(2 * a) - 2 * cos(3 * a) - cos(4 * a))).toFloat()
            }.reversed(), 0.22f)
            Prop.BINTANG -> prism(MeshBuilder.glow(0xFFC928), star(5, 0.48f, 0.22f), 0.18f)
            Prop.KADO -> at(0f, 0.3f).box(0x7B4DE0, 0.6f, 0.55f, 0.6f).at(0f, 0.6f).box(0x9166F0, 0.68f, 0.12f, 0.68f)
                .at(0f, 0.34f).box(0xFFD54A, 0.12f, 0.66f, 0.7f).at(-0.1f, 0.74f, 0f, 30f).box(0xFFD54A, 0.24f, 0.1f, 0.1f)
                .at(0.1f, 0.74f, 0f, -30f).box(0xFFD54A, 0.24f, 0.1f, 0.1f)
            Prop.BUKU -> listOf(0x2F7DD1, 0xE8583F, 0x2BA876).forEachIndexed { i, c ->
                at(i * 0.05f - 0.05f, 0.08f + i * 0.17f).box(c, 0.75f, 0.15f, 0.5f).at(i * 0.05f + 0.01f, 0.08f + i * 0.17f, 0.02f).box(0xFFF8E7, 0.7f, 0.1f, 0.5f)
            }
            Prop.PIALA -> at(0f, 0.08f).box(0x5A3A26, 0.42f, 0.16f, 0.42f).at(0f, 0.28f).cylinder(0xF2B01E, 0.05f, 0.28f)
                .at(0f, 0.62f).lathe(0xFFC83D, listOf(0f to -0.2f, 0.14f to -0.18f, 0.27f to 0.05f, 0.3f to 0.28f, 0.24f to 0.28f, 0f to 0f))
                .at(-0.34f, 0.7f).box(0xF2B01E, 0.06f, 0.26f, 0.06f).at(0.34f, 0.7f).box(0xF2B01E, 0.06f, 0.26f, 0.06f)
            Prop.PLANET -> sphere(0xE98B4A, 0.33f, rings = 12).at(0f, 0f, 0f, 18f)
                .lathe(0xF6D9A8, listOf(0.42f to -0.01f, 0.62f to -0.01f, 0.62f to 0.01f, 0.42f to 0.01f, 0.42f to -0.01f), 36)
            Prop.AWAN -> at(-0.25f, 0f).sphere(0xFFFFFF, 0.22f).at(0.02f, 0.08f).sphere(0xFFFFFF, 0.3f).at(0.32f, 0f).sphere(0xFFFFFF, 0.2f)
            Prop.GRAFIK_NAIK -> {
                listOf(0.25f, 0.45f, 0.7f, 1f).forEachIndexed { i, h ->
                    at(i * 0.24f - 0.36f, h / 2).box(listOf(0x59C3C3, 0x3BA7D9, 0x5A7DF0, 0x34C77B)[i], 0.18f, h, 0.2f)
                }
                at(0.42f, 1.16f).prism(MeshBuilder.glow(0x34E07B), listOf(-0.14f to -0.08f, 0.14f to -0.08f, 0f to 0.14f), 0.1f)
            }
            Prop.LAMPU_IDE -> at(0f, 0.1f).sphere(MeshBuilder.glow(0xFFE45C), 0.3f, rings = 10).at(0f, -0.24f).cylinder(0x9AA3AF, 0.13f, 0.2f)
                .at(0f, -0.37f).cylinder(0x5B6470, 0.09f, 0.06f)
            Prop.PETIR -> at(0.06f, 0.2f, 0f, -20f).box(MeshBuilder.glow(0xFFD21F), 0.17f, 0.45f, 0.14f)
                .at(0f, 0f).box(MeshBuilder.glow(0xFFD21F), 0.36f, 0.13f, 0.14f).at(-0.05f, -0.24f, 0f, -20f)
                .prism(MeshBuilder.glow(0xFFD21F), listOf(-0.11f to 0.24f, 0f to -0.28f, 0.11f to 0.24f), 0.14f)
            Prop.MOBIL -> {
                at(0f, 0.27f).box(0xE8423F, 1f, 0.26f, 0.48f).at(-0.04f, 0.49f).box(0x8FD3F4, 0.52f, 0.22f, 0.42f).at(-0.04f, 0.61f).box(0xE8423F, 0.54f, 0.05f, 0.44f)
                for (x in listOf(-0.3f, 0.3f)) for (z in listOf(-0.24f, 0.24f)) at(x, 0.14f, z).disc(0x22262E, 0.14f, 0.1f, 16).at(x, 0.14f, z).disc(0xD5DAE1, 0.07f, 0.12f, 12)
            }
            Prop.BURGER -> at(0f, 0.1f).cylinder(0xD98F45, 0.4f, 0.16f, 0.43f).at(0f, 0.22f).cylinder(0x6B3A21, 0.44f, 0.12f).at(0f, 0.3f).box(0xFFC83D, 0.72f, 0.04f, 0.72f)
                .at(0f, 0.35f).cylinder(0x58B84B, 0.46f, 0.06f, sides = 9).at(0f, 0.38f).lathe(0xE0A050, listOf(0f to 0f, 0.43f to 0f, 0.42f to 0.12f, 0.3f to 0.26f, 0f to 0.33f))
            Prop.GUNUNG -> at(0f, 0.5f).cylinder(0x6D7B8D, 0.8f, 1f, 0.2f, 7).at(0f, 1.1f).cylinder(0xFFFFFF, 0.24f, 0.32f, 0f, 7)
            Prop.TANDA_TANYA -> {
                for (i in 0..8) { val a = PI.toFloat() * (1f - i * 0.165f); at(0.2f * cos(a), 0.2f + 0.2f * sin(a)).sphere(0x7B4DE0, 0.085f) }
                at(0f, -0.06f).cylinder(0x7B4DE0, 0.08f, 0.16f).at(0f, -0.32f).sphere(0x7B4DE0, 0.1f)
            }
        }
    }.toGlb()

    private fun star(points: Int, outer: Float, inner: Float) = (0 until points * 2).map {
        val a = PI.toFloat() * it / points + PI.toFloat() / 2
        val r = if (it % 2 == 0) outer else inner
        r * cos(a) to r * sin(a)
    }
}
