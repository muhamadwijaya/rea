package id.studio3d.app.media

import android.opengl.Matrix
import com.google.android.filament.Engine
import com.google.android.filament.gltfio.Animator
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.sin

/** Satu karakter film menurut core/src/film.rs: berkas unggahan, atau robot bawaan yang diwarnai [color]. */
@Serializable class Player(val file: String? = null, val size: Float = 1f, val color: Int = 0)

/** Gerak rombongan, sama urutannya dengan CLIPS di core/src/troupe.rs. */
internal val CLIPS = listOf("Idle", "Talking", "Walking", "Running", "Punch", "Cheer", "Holding", "Carrying", "Dance", "Jump", "Yes", "No", "Wave", "Death")

/** Pemain di panggung, apa pun bentuk badannya. [unit] skala yang membuatnya setinggi robot bawaan. */
internal abstract class Actor(val entities: IntArray, val unit: Float) {
    /** [root] letak badannya, [clip] gerak dan [t] detiknya, [time] jam adegan, [mouth] bukaan mulut, [face] marah, kaget, sedih. */
    abstract fun show(root: FloatArray, clip: String, t: Float, time: Float, mouth: Float, face: FloatArray)
    open fun reset() {}
    open fun destroy() {}
}

internal class RobotActor(private val engine: Engine, private val root: Int, entities: IntArray, private val animator: Animator, unit: Float) : Actor(entities, unit) {
    private val names = (0 until animator.animationCount).associateBy(animator::getAnimationName)
    private val faces = engine.renderableManager.run { entities.filter { hasComponent(it) && getMorphTargetCount(getInstance(it)) == 3 } }
    private var now = ""; private var last = ""; private var at = 0f; private var lastAt = 0f; private var since = 0f
    override fun reset() { now = ""; last = "" }
    private fun at(name: String, t: Float): Pair<Int, Float>? { val i = names[name] ?: return null; val long = animator.getAnimationDuration(i).coerceAtLeast(0.02f); return i to if (name in ONCE) t.coerceIn(0f, long - 0.01f) else t.mod(long) }
    override fun show(root: FloatArray, clip: String, t: Float, time: Float, mouth: Float, face: FloatArray) {
        if (clip != now) { last = now; lastAt = at; since = time; now = clip }
        at = t; at(clip, t)?.let { (i, x) -> animator.applyAnimation(i, x) }
        val k = (time - since) / 0.22f
        if (k in 0f..1f && last.isNotEmpty()) at(last, lastAt + time - since)?.let { (i, x) -> animator.applyCrossFade(i, x, k * k * (3 - 2 * k)) }
        animator.updateBoneMatrices(); face[1] += mouth * 0.5f
        engine.renderableManager.run { for (e in faces) setMorphWeights(getInstance(e), face, 0) }
        engine.transformManager.run { setTransform(getInstance(this@RobotActor.root), root) }
    }
    private companion object { val ONCE = setOf("Punch", "Death", "Jump", "Yes", "No", "Wave") }
}

internal class PuppetActor(private val who: Puppet, entities: IntArray, unit: Float, private val own: Boolean) : Actor(entities, unit) {
    override fun show(root: FloatArray, clip: String, t: Float, time: Float, mouth: Float, face: FloatArray) = who.show(root, clip, t, time, mouth)
    override fun reset() = who.reset()
    override fun destroy() { if (own) who.destroy() }
}

/** Model tanpa sendi yang dikenal: gerak bawaannya dipakai bila ada, selebihnya badannya yang bergoyang. */
internal class BodyActor(private val engine: Engine, private val root: Int, private val who: Motions, entities: IntArray, unit: Float) : Actor(entities, unit) {
    override fun show(root: FloatArray, clip: String, t: Float, time: Float, mouth: Float, face: FloatArray) {
        val own = when (clip) { "Walking", "Carrying" -> who.walk; "Running" -> who.find("run") ?: who.walk; "Punch" -> who.find("punch", "attack"); "Dance" -> who.find("dance"); "Yes" -> who.nod; "No" -> who.shake; "Cheer" -> who.cheer ?: who.wave; "Death" -> who.find("death", "fall"); else -> who.idle }
        who.play(own, t); val m = root.copyOf()
        if (own == null) when (clip) {
            "Walking", "Running", "Carrying" -> { Matrix.translateM(m, 0, 0f, who.tall * 0.06f * abs(sin(t * 8f)), 0f); Matrix.rotateM(m, 0, 6f * sin(t * 8f), 0f, 0f, 1f) }
            "Punch" -> Matrix.rotateM(m, 0, 26f * sin((t / 0.8f).coerceIn(0f, 1f) * Math.PI.toFloat()), 1f, 0f, 0f)
            "Death" -> Matrix.rotateM(m, 0, -80f * (t / 0.5f).coerceIn(0f, 1f), 1f, 0f, 0f)
            "Dance" -> Matrix.rotateM(m, 0, 10f * sin(t * 6f), 0f, 0f, 1f); "No" -> Matrix.rotateM(m, 0, 18f * sin(t * 6f), 0f, 1f, 0f)
            else -> Matrix.rotateM(m, 0, 2.5f * sin(t * 2f) + 5f * mouth * sin(t * 9f), 0f, 0f, 1f)
        }
        Matrix.translateM(m, 0, -who.center[0], who.half[1] - who.center[1], -who.center[2])
        engine.transformManager.run { setTransform(getInstance(this@BodyActor.root), m) }
    }
}

/** Benda pegangan: beberapa kembaran dari satu model, dibagikan ulang tiap gambar. */
internal class Items(private val engine: Engine, val asset: FilamentAsset, private val each: Array<FilamentInstance?>, private val stretch: Float = 1f) {
    private val m = FloatArray(16); private var used = 0
    private val center: FloatArray = asset.boundingBox.center.copyOf(); private val half: FloatArray = asset.boundingBox.halfExtent.copyOf(); private val unit = 1f / (half.max() * 2).coerceAtLeast(1e-5f)
    val instances get() = each.filterNotNull()
    fun start() { used = 0 }
    /** [base] benda berdiri di titik itu; bila tidak, titik itu tengahnya. */
    fun put(x: Float, y: Float, z: Float, size: Float, turn: Float, tilt: Float = 0f, base: Boolean = true) {
        val i = each.getOrNull(used++) ?: return; val k = (size * unit).coerceAtLeast(1e-5f)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y + if (base) half[1] * k else 0f, z); Matrix.rotateM(m, 0, turn, 0f, 1f, 0f); Matrix.rotateM(m, 0, tilt, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, k * stretch, k, k); Matrix.translateM(m, 0, -center[0], -center[1], -center[2]); engine.transformManager.run { setTransform(getInstance(i.root), m) }
    }
    fun finish() { while (used < each.size) put(0f, -60f, 0f, 1e-3f, 0f) }
}
