package com.filatune.k2.backend.model

import kotlin.math.min
import org.json.JSONObject

/**
 * Hasil kalibrasi yang diterapkan pengguna untuk satu filamen (null = pakai profil). Suhu hasil uji
 * disimpan sebagai suhu kustom ([TempOverride]); nilai di sini menimpa profil setelah penyesuaian slicer.
 */
data class CalibrationValues(
    val flowRatio: Double? = null,
    val pressureAdvance: Double? = null,
    val retractLength: Double? = null,
    val maxVolumetricSpeed: Double? = null,
    /** Batas kecepatan dinding dari uji VFA (mm/s). */
    val maxWallSpeed: Int? = null,
) {
    val isEmpty get() = flowRatio == null && pressureAdvance == null && retractLength == null && maxVolumetricSpeed == null && maxWallSpeed == null

    fun applyTo(v: ProfileValues): ProfileValues = if (isEmpty) v else v.copy(
        flowRatio = flowRatio ?: v.flowRatio,
        pressureAdvance = pressureAdvance ?: v.pressureAdvance,
        retractLength = retractLength ?: v.retractLength,
        maxVolumetricSpeed = maxVolumetricSpeed ?: v.maxVolumetricSpeed,
        speeds = maxWallSpeed?.let { cap -> v.speeds.copy(outerWall = min(v.speeds.outerWall, cap), innerWall = min(v.speeds.innerWall, cap)) } ?: v.speeds,
        wallSpeedCap = maxWallSpeed ?: v.wallSpeedCap,
    )

    /** Ringkasan singkat, mis. "flow 0.970 · PA 0.036". */
    val summary: String
        get() = listOfNotNull(
            flowRatio?.let { "flow ${fmt(it, 3)}" },
            pressureAdvance?.let { "PA ${fmt(it, 3)}" },
            retractLength?.let { "retraksi ${fmt(it, 2)} mm" },
            maxVolumetricSpeed?.let { "MVS ${fmt(it, 1)} mm³/s" },
            maxWallSpeed?.let { "dinding ≤ $it mm/s" },
        ).joinToString(" · ")

    fun toJson(): JSONObject = JSONObject().apply {
        flowRatio?.let { put("flowRatio", it) }
        pressureAdvance?.let { put("pressureAdvance", it) }
        retractLength?.let { put("retractLength", it) }
        maxVolumetricSpeed?.let { put("maxVolumetricSpeed", it) }
        maxWallSpeed?.let { put("maxWallSpeed", it) }
    }

    companion object {
        val NONE = CalibrationValues()

        fun fromJson(j: JSONObject?): CalibrationValues {
            if (j == null) return NONE
            fun d(k: String) = if (j.has(k)) j.optDouble(k).takeIf { it.isFinite() } else null
            return CalibrationValues(
                flowRatio = d("flowRatio")?.coerceIn(0.5, 1.5),
                pressureAdvance = d("pressureAdvance")?.coerceIn(0.0, 1.0),
                retractLength = d("retractLength")?.coerceIn(0.0, 10.0),
                maxVolumetricSpeed = d("maxVolumetricSpeed")?.coerceIn(1.0, 100.0),
                maxWallSpeed = if (j.has("maxWallSpeed")) j.optInt("maxWallSpeed").coerceIn(10, 1000) else null,
            )
        }

        private fun fmt(x: Double, d: Int) = String.format(java.util.Locale.US, "%.${d}f", x)
    }
}
