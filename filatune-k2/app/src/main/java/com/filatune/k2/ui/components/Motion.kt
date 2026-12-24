package com.filatune.k2.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember

/**
 * true = animasi hiasan (ilustrasi pengaturan, tile pola, animasi dampak) berhenti di bingkai awalnya.
 * Dipakai selama slicing agar CPU & thread UI fokus ke progres dan tampilan build 3D.
 */
val LocalMotionPaused = compositionLocalOf { false }

/** Fase berulang [from] → [to] setiap [periodMs]; diam di [from] selama [LocalMotionPaused]. */
@Composable
fun loopPhase(from: Float, to: Float, periodMs: Int, label: String = "loop"): State<Float> {
    if (LocalMotionPaused.current) return remember(from) { mutableFloatStateOf(from) }
    return rememberInfiniteTransition(label = label)
        .animateFloat(from, to, infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart), label = "phase")
}
