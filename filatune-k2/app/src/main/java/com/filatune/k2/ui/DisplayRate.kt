package com.filatune.k2.ui

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display

/**
 * Refresh rate layar. Banyak ponsel 90/120 Hz menjalankan aplikasi di 60 Hz kecuali aplikasi meminta
 * mode layar yang lebih tinggi; [prefer] memilih mode tercepat dengan resolusi yang sama.
 */
object DisplayRate {
    private fun display(context: Context): Display? =
        (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)

    /** Refresh rate tertinggi yang didukung layar pada resolusi sekarang (Hz); 0 bila tidak diketahui. */
    fun maxRate(context: Context): Float = bestMode(display(context))?.refreshRate ?: 0f

    /** Refresh rate yang sedang dipakai layar (Hz). */
    fun currentRate(context: Context): Float = display(context)?.refreshRate ?: 0f

    private fun bestMode(d: Display?): Display.Mode? {
        d ?: return null
        val cur = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate }
    }

    /** Minta jendela aktivitas memakai mode layar tercepat (≥ 60 Hz; 90/120 Hz bila ada). */
    fun prefer(activity: Activity) {
        // Activity.display bisa menolak sebelum jendela terpasang (mis. di lingkungan uji): pakai layar utama.
        val own = if (Build.VERSION.SDK_INT >= 30) runCatching { activity.display }.getOrNull() else null
        val best = runCatching { bestMode(own ?: display(activity)) }.getOrNull() ?: return
        val attrs = activity.window.attributes
        if (attrs.preferredDisplayModeId != best.modeId) {
            attrs.preferredDisplayModeId = best.modeId
            activity.window.attributes = attrs
        }
    }
}
