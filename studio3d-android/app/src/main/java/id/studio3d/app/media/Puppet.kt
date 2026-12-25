package id.studio3d.app.media

import android.opengl.Matrix
import com.google.android.filament.Engine
import com.google.android.filament.Scene
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import id.studio3d.app.core.Native
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

/**
 * Karakter bersendi yang geraknya sudah disiapkan inti Rust (core/src/rig.rs): menghadap +Z dengan kaki di lantai, dan nama geraknya tetap.
 * Jurus dan semburan roketnya mengikuti simpul "studio asal" dan "studio jet" di badannya.
 */
class Puppet private constructor(private val engine: Engine, private val loader: AssetLoader, private val resources: ResourceLoader, private val scene: Scene, val asset: FilamentAsset) {
    private val animator = asset.instance.animator
    private val names = (0 until animator.animationCount).associateBy(animator::getAnimationName)
    private val tm = engine.transformManager
    private val skull = asset.getFirstEntityByName("studio kepala")
    val tall = (asset.boundingBox.halfExtent[1] * 2).coerceAtLeast(1e-4f)
    val flies = "Flying" in names
    val strikes = "Power" in names

    /** Mesh sebuah jurus, simpul asalnya, dan jenisnya. */
    private class Ray(val from: Int, val kind: String, val mesh: FilamentAsset)
    private val rays = asset.entities.toList().mapNotNull { e ->
        val name = asset.getName(e) ?: return@mapNotNull null
        if (name.startsWith("studio asal ")) name.split(' ').let { Ray(e, it[2], ray(it[2], it.getOrNull(3)?.toIntOrNull(16) ?: 0x66CCFF)) }
        else if (name.startsWith("studio jet ")) Ray(e, "JET", ray("JET", 0xFF8A2E)) else null
    }

    private var now = ""; private var last = ""; private var at = 0f; private var lastAt = 0f; private var since = 0f; private var clock = 0f
    private val a = FloatArray(16); private val b = FloatArray(16); private val c = FloatArray(16); private val d = FloatArray(16)

    init { engine.renderableManager.run { for (e in asset.renderableEntities) setCulling(getInstance(e), false) } }

    private fun ray(kind: String, color: Int): FilamentAsset {
        val glb = Native.mesh("ray:$kind", color, 0)
        val mesh = checkNotNull(loader.createAsset(ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() })) { "Jurus tidak bisa dimuat" }
        resources.loadResources(mesh); mesh.releaseSourceData(); scene.addEntities(mesh.entities)
        engine.renderableManager.run { for (e in mesh.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false) } }
        return mesh
    }

    /** Mulai dari awal, tanpa peralihan dari gerak sebelumnya. */
    fun reset() { now = ""; last = "" }
    fun lasts(name: String) = names[name]?.let(animator::getAnimationDuration) ?: 0f
    private fun put(name: String, t: Float): Pair<Int, Float>? {
        val i = names[name] ?: return null; val length = animator.getAnimationDuration(i).coerceAtLeast(0.02f)
        return i to if (name in ONCE) t.coerceIn(0f, length - 0.01f) else t.mod(length)
    }

    /**
     * Satu gambar: badan di [root], gerak [name] pada detik [t], [time] jam yang terus berjalan. Pergantian gerak dihaluskan sendiri.
     * [mouth] 0..1 bukaan mulut, [look] arah kepala dalam radian, [air] 0..1 seberapa kuat roketnya menyala.
     */
    fun show(root: FloatArray, name: String, t: Float, time: Float, mouth: Float = 0f, look: Float = 0f, air: Float = 0f) {
        if (name != now) { last = now; lastAt = at; since = time; now = name }
        at = t; clock = time
        put(name, t)?.let { (i, x) -> animator.applyAnimation(i, x) }
        val k = (time - since) / FADE
        if (k in 0f..1f && last.isNotEmpty()) put(last, lastAt + time - since)?.let { (i, x) -> animator.applyCrossFade(i, x, k * k * (3 - 2 * k)) }
        val blink = (time + 0.6f).mod(3.7f)
        val face = names["Mouth"] ?: names["Jaw"]
        if (face != null) animator.applyAnimation(face, mouth.coerceIn(0f, 1f) * 0.99f)
        if (mouth < 0.03f && blink < 0.16f) names["Blink"]?.let { animator.applyAnimation(it, sin(blink / 0.16f * Math.PI.toFloat()).coerceIn(0f, 0.99f)) }
        tm.setTransform(tm.getInstance(asset.root), root)
        if (skull != 0 && kotlin.math.abs(look) > 0.01f) turn(skull, root, look)
        animator.updateBoneMatrices()
        val beat = if (name == "Power") t / lasts("Power").coerceAtLeast(0.1f) else -1f
        for (r in rays) if (r.kind == "JET") jet(r, air) else strike(r, beat)
    }

    /** Memutar kepala terhadap sumbu tegak badan. */
    private fun turn(entity: Int, root: FloatArray, angle: Float) {
        val i = tm.getInstance(entity); val up = tm.getParent(i); if (up == 0) return
        tm.getWorldTransform(i, a); tm.getWorldTransform(tm.getInstance(up), b)
        val l = kotlin.math.sqrt(root[4] * root[4] + root[5] * root[5] + root[6] * root[6]).coerceAtLeast(1e-9f)
        Matrix.setIdentityM(c, 0); Matrix.translateM(c, 0, a[12], a[13], a[14]); Matrix.rotateM(c, 0, Math.toDegrees(angle.toDouble()).toFloat(), root[4] / l, root[5] / l, root[6] / l); Matrix.translateM(c, 0, -a[12], -a[13], -a[14])
        Matrix.multiplyMM(d, 0, c, 0, a, 0)
        if (Matrix.invertM(c, 0, b, 0)) { Matrix.multiplyMM(a, 0, c, 0, d, 0); tm.setTransform(i, a) }
    }

    private fun jet(r: Ray, air: Float) { val k = air * (0.85f + 0.25f * sin(clock * 61f)); place(r, k, 0f, 1f, k) }

    /** Tembakannya menyala di antara 0,3 dan 0,78 gerak "Power", bersamaan dengan hentakan badannya. */
    private fun strike(r: Ray, p: Float) {
        val u = (p - 0.3f) / 0.48f
        if (u !in 0f..1f) { place(r, 0f, 0f, 0f, 0f); return }
        val grow = minOf(1f, u / 0.14f); val fade = minOf(1f, (1 - u) / 0.12f); val flick = 1f + 0.16f * sin(clock * 73f)
        when (r.kind) {
            "BOLA_ENERGI" -> { val far = maxOf(0f, u - 0.3f) / 0.7f; val s = minOf(1f, u / 0.3f) * (1.4f + 0.12f * flick) * minOf(1f, (1 - far) * 6); place(r, s, far * 1.7f, 1f, s) }
            "HANTAMAN" -> { val s = 0.5f + 2.2f * u; place(r, s, 0f, 1f, 1.6f * sin(u * Math.PI.toFloat())) }
            "API" -> place(r, fade * (0.95f + 0.1f * flick), 0f, 1f, grow * fade * 0.85f)
            "PETIR" -> place(r, if ((clock * 24).toInt() % 3 == 0) -fade else fade, 0f, 1f, grow * 1.3f)
            "JARING" -> place(r, fade, 0f, 1f, grow * 1.35f)
            else -> place(r, fade * flick, 0f, 1f, grow * 1.5f)
        }
    }

    /** [wide] tebal dan [long] panjang, dalam kelipatan tinggi badan; [far] jarak pangkalnya dari simpul asal. */
    private fun place(r: Ray, wide: Float, far: Float, on: Float, long: Float) {
        val i = tm.getInstance(r.mesh.root)
        if (on == 0f || kotlin.math.abs(wide) < 0.01f || long < 0.01f) { Matrix.setIdentityM(a, 0); Matrix.translateM(a, 0, 0f, -60f, 0f); Matrix.scaleM(a, 0, 1e-3f, 1e-3f, 1e-3f); tm.setTransform(i, a); return }
        tm.getWorldTransform(tm.getInstance(r.from), a)
        Matrix.translateM(a, 0, 0f, 0f, far * tall); Matrix.rotateM(a, 0, 90f, 1f, 0f, 0f); Matrix.scaleM(a, 0, wide * tall, long * tall, wide * tall)
        tm.setTransform(i, a)
    }

    fun destroy() { for (r in rays) { scene.removeEntities(r.mesh.entities); loader.destroyAsset(r.mesh) } }

    companion object {
        private const val FADE = 0.32f
        private val ONCE = setOf("Wave", "ThumbsUp", "Yes", "No", "Jump", "Punch", "Death", "Power")
        /** null bila modelnya tidak bertubuh orang; model seperti itu digerakkan sebagai satu badan lewat [Motions]. */
        fun of(engine: Engine, loader: AssetLoader, resources: ResourceLoader, scene: Scene, asset: FilamentAsset) =
            if (asset.getFirstEntityByName("studio") == 0) null else Puppet(engine, loader, resources, scene, asset)
    }
}
