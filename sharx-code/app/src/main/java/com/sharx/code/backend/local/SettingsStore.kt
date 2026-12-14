package com.sharx.code.backend.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val apiKey: String = "",
    /** "auto" = pilih model Gemini Flash terbaru secara otomatis. */
    val model: String = AUTO_MODEL,
    val resolvedModel: String = "",
    val resolvedAt: Long = 0,
    val autoUpdate: Boolean = true,
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()
    val activeModel: String
        get() = when {
            model != AUTO_MODEL && model.isNotBlank() -> model
            resolvedModel.isNotBlank() -> resolvedModel
            else -> FALLBACK_MODEL
        }

    companion object {
        const val AUTO_MODEL = "auto"
        const val FALLBACK_MODEL = "gemini-flash-latest"
    }
}

/** Pengaturan aplikasi (API key Google AI Studio, model, pembaruan otomatis). */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("sharx_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    private fun load() = AppSettings(
        apiKey = prefs.getString(KEY_API, "").orEmpty(),
        model = prefs.getString(KEY_MODEL, AppSettings.AUTO_MODEL).orEmpty().ifBlank { AppSettings.AUTO_MODEL },
        resolvedModel = prefs.getString(KEY_RESOLVED, "").orEmpty(),
        resolvedAt = prefs.getLong(KEY_RESOLVED_AT, 0),
        autoUpdate = prefs.getBoolean(KEY_AUTO, true),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        prefs.edit()
            .putString(KEY_API, next.apiKey.trim())
            .putString(KEY_MODEL, next.model.trim().ifBlank { AppSettings.AUTO_MODEL })
            .putString(KEY_RESOLVED, next.resolvedModel)
            .putLong(KEY_RESOLVED_AT, next.resolvedAt)
            .putBoolean(KEY_AUTO, next.autoUpdate)
            .apply()
        _state.value = next.copy(apiKey = next.apiKey.trim())
    }

    private companion object {
        const val KEY_API = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_RESOLVED = "resolved_model"
        const val KEY_RESOLVED_AT = "resolved_at"
        const val KEY_AUTO = "auto_update"
    }
}
