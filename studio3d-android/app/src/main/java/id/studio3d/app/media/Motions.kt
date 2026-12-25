package id.studio3d.app.media

import com.google.android.filament.gltfio.FilamentAsset

/** Karakter unggahan: gerak bawaannya dicari dari namanya, dan ukurannya dari kotak pembatasnya. */
class Motions(asset: FilamentAsset) {
    val animator = asset.instance.animator
    private val names = (0 until animator.animationCount).associateBy { animator.getAnimationName(it).lowercase() }
    fun find(vararg words: String) = words.firstNotNullOfOrNull { w -> names.entries.firstOrNull { w in it.key }?.value }
    val idle = find("idle", "stand", "breath")
    val still = idle ?: names.values.firstOrNull()
    val walk = find("walk", "jalan", "run"); val sit = find("sit", "duduk"); val wave = find("wave", "hello")
    val cheer = find("thumb", "cheer"); val nod = find("yes", "nod"); val shake = find("no_", "shake")
    val center: FloatArray = asset.boundingBox.center.copyOf()
    val half: FloatArray = asset.boundingBox.halfExtent.copyOf()
    /** Tinggi yang diperhitungkan; model yang lebih lebar daripada tingginya ikut diperkecil. */
    val tall = maxOf(half[1] * 2, maxOf(half[0], half[2]) * 1.4f, 1e-4f)

    fun play(clip: Int?, t: Float) {
        val c = clip ?: still ?: return
        animator.applyAnimation(c, t % animator.getAnimationDuration(c).coerceAtLeast(0.01f)); animator.updateBoneMatrices()
    }
}
