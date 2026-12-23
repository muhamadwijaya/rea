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
    fun prefer(activity: Activity) = apply(activity) { bestMode(it) }

    /**
     * Kunci layar di mode ±60 Hz (resolusi sama) selama halaman berat terbuka, mis. SolidCraft: WebAssembly-nya
     * berjalan di satu thread dan tidak sempat menggambar 90/120 kali per detik, sehingga frame tersendat saat
     * zoom & putar. Di 60 Hz setiap frame punya waktu dua kali lebih lama: gerakan stabil 60 fps.
     */
    fun prefer60(activity: Activity) = apply(activity) { d -> d?.let { mode60(it) } }

    /** Mode dengan refresh rate paling dekat ke 60 Hz (resolusi sama); null bila tidak diketahui. */
    internal fun mode60(d: Display): Display.Mode? {
        val cur = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight && it.refreshRate >= 59f }
            .minByOrNull { it.refreshRate }
    }

    private fun apply(activity: Activity, pick: (Display?) -> Display.Mode?) {
        // Activity.display bisa menolak sebelum jendela terpasang (mis. di lingkungan uji): pakai layar utama.
        val own = if (Build.VERSION.SDK_INT >= 30) runCatching { activity.display }.getOrNull() else null
        val mode = runCatching { pick(own ?: display(activity)) }.getOrNull() ?: return
        val attrs = activity.window.attributes
        if (attrs.preferredDisplayModeId != mode.modeId) {
            attrs.preferredDisplayModeId = mode.modeId
            activity.window.attributes = attrs
        }
    }
}
