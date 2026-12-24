package com.sharx.code.backend

import android.content.Context
import com.sharx.code.backend.local.CurriculumSource
import com.sharx.code.backend.local.ProgressStore
import com.sharx.code.backend.local.SettingsStore
import com.sharx.code.backend.local.UpdateStore
import com.sharx.code.backend.remote.AiTutor
import com.sharx.code.backend.remote.GeminiClient
import com.sharx.code.backend.repository.LearningRepository
import com.sharx.code.backend.runner.CodeRunner
import kotlinx.serialization.json.Json

/** Penyusun dependensi backend (DI manual sederhana). */
class Services(context: Context) {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
    }
    val settings = SettingsStore(context)
    val progress = ProgressStore(context)
    private val curriculum = CurriculumSource(context, json)
    private val updates = UpdateStore(context, json)
    val gemini = GeminiClient(settings, json)
    val ai = AiTutor(gemini)
    val repository = LearningRepository(curriculum, updates, ai)
    val runner = CodeRunner(ai, settings)
}
