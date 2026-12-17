package com.filatune.k2.ui.live

import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.live.LiveTracker
import com.filatune.k2.backend.live.Playhead
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.LiveGeometry
import java.io.File

/**
 * Satu G-code yang siap ditampilkan live: timeline gerakan, geometri GPU, dan playhead.
 * Dipakai tampilan cetak live (playhead digerakkan [tracker] dari laporan printer)
 * dan simulasi di slicer (playhead berjalan sendiri).
 */
class LiveScene(val name: String, val timeline: GcodeTimeline, val geometry: LiveGeometry) {
    val playhead = Playhead(timeline.duration)
    val tracker = LiveTracker(timeline, playhead)

    companion object {
        /** Baca & siapkan [file]. [progress] 0..1. Berat: panggil di thread latar. */
        fun load(name: String, file: File, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): LiveScene {
            val tl = GcodeTimeline.parse(file, { progress(it * 0.9f) }, cancelled)
            val g = Geometry.live(tl)
            tl.objectBounds // dihitung di thread latar, bukan saat kamera dibingkai
            progress(1f)
            return LiveScene(name, tl, g)
        }
    }
}
