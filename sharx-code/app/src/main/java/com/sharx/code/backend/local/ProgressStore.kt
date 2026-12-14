package com.sharx.code.backend.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Progress(
    val completed: Set<String> = emptySet(),
    val lastLanguage: String = "",
    val lastLesson: String = "",
) {
    fun isDone(languageId: String, lessonId: String) = key(languageId, lessonId) in completed
    fun doneCount(languageId: String) = completed.count { it.startsWith("$languageId/") }

    companion object {
        fun key(languageId: String, lessonId: String) = "$languageId/$lessonId"
    }
}

/** Progres belajar disimpan lokal. */
class ProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("sharx_progress", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        Progress(
            completed = prefs.getStringSet(KEY_DONE, emptySet()).orEmpty().toSet(),
            lastLanguage = prefs.getString(KEY_LAST_LANG, "").orEmpty(),
            lastLesson = prefs.getString(KEY_LAST_LESSON, "").orEmpty(),
        ),
    )
    val state: StateFlow<Progress> = _state.asStateFlow()

    fun markDone(languageId: String, lessonId: String, done: Boolean = true) {
        val key = Progress.key(languageId, lessonId)
        val next = if (done) _state.value.completed + key else _state.value.completed - key
        prefs.edit().putStringSet(KEY_DONE, next).apply()
        _state.value = _state.value.copy(completed = next)
    }

    fun setLast(languageId: String, lessonId: String) {
        prefs.edit().putString(KEY_LAST_LANG, languageId).putString(KEY_LAST_LESSON, lessonId).apply()
        _state.value = _state.value.copy(lastLanguage = languageId, lastLesson = lessonId)
    }

    fun reset() {
        prefs.edit().clear().apply()
        _state.value = Progress()
    }

    private companion object {
        const val KEY_DONE = "done"
        const val KEY_LAST_LANG = "last_lang"
        const val KEY_LAST_LESSON = "last_lesson"
    }
}
