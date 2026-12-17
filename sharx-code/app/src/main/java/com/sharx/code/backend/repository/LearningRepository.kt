package com.sharx.code.backend.repository

import com.sharx.code.backend.local.CurriculumSource
import com.sharx.code.backend.local.UpdateStore
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.backend.model.LibrarySnapshot
import com.sharx.code.backend.model.UpdateState
import com.sharx.code.backend.remote.AiTutor
import kotlinx.coroutines.flow.StateFlow

data class SyncReport(
    val librariesUpdated: Int,
    val newLesson: Pair<LanguageInfo, Lesson>?,
    val errors: List<String>,
) {
    val ok: Boolean get() = errors.isEmpty()
}

/** Satu pintu data untuk UI: materi bawaan + pembaruan dari Google AI Studio. */
class LearningRepository(
    private val curriculum: CurriculumSource,
    private val updates: UpdateStore,
    private val ai: AiTutor,
) {
    val updateState: StateFlow<UpdateState> = updates.state

    suspend fun languages(): List<LanguageInfo> = curriculum.index().languages

    suspend fun language(id: String): LanguageInfo? = languages().firstOrNull { it.id == id }

    suspend fun builtinLessons(languageId: String): List<Lesson> = curriculum.curriculum(languageId).lessons

    fun aiLessons(languageId: String, state: UpdateState = updates.state.value): List<Lesson> =
        state.aiLessons[languageId].orEmpty()

    suspend fun lessons(languageId: String, state: UpdateState = updates.state.value): List<Lesson> =
        builtinLessons(languageId) + aiLessons(languageId, state)

    suspend fun lesson(languageId: String, lessonId: String): Lesson? =
        lessons(languageId).firstOrNull { it.id == lessonId }

    /** Info library: hasil sinkron AI jika ada, jika belum pakai daftar bawaan. */
    fun library(language: LanguageInfo, state: UpdateState = updates.state.value): LibrarySnapshot =
        state.libraries[language.id] ?: LibrarySnapshot(
            languageId = language.id,
            latestVersion = language.version,
            libraries = language.libraries,
        )

    suspend fun generateLesson(language: LanguageInfo, topic: String = ""): Lesson {
        val titles = lessons(language.id).map { it.title }
        val lesson = ai.generateLesson(language, titles, topic)
        updates.update { state ->
            val list = state.aiLessons[language.id].orEmpty() + lesson
            state.copy(aiLessons = state.aiLessons + (language.id to list))
        }
        return lesson
    }

    suspend fun deleteAiLesson(languageId: String, lessonId: String) {
        updates.update { state ->
            val list = state.aiLessons[languageId].orEmpty().filterNot { it.id == lessonId }
            state.copy(aiLessons = state.aiLessons + (languageId to list))
        }
    }

    suspend fun syncLibraries(group: LanguageGroup? = null): Int {
        val all = languages()
        val groups = group?.let { listOf(it) } ?: LanguageGroup.entries
        var count = 0
        for (g in groups) {
            val snapshots = ai.fetchLibraries(g, all.filter { it.group == g })
            count += snapshots.size
            updates.update { state ->
                state.copy(
                    libraries = state.libraries + snapshots.associateBy { it.languageId },
                    lastSync = System.currentTimeMillis(),
                    lastError = null,
                )
            }
        }
        return count
    }

    /**
     * Pembaruan otomatis (dipanggil worker harian): sinkron library kedua kelompok
     * lalu menambah 1 materi baru untuk bahasa berikutnya secara bergiliran.
     */
    suspend fun autoUpdate(): SyncReport {
        val errors = mutableListOf<String>()
        val updated = runCatching { syncLibraries() }
            .onFailure { errors += "Library: ${it.message}" }
            .getOrDefault(0)

        val all = languages()
        val rotation = updates.state.value.rotation
        val target = all.getOrNull(rotation % all.size.coerceAtLeast(1))
        val newLesson = target?.let { language ->
            runCatching { language to generateLesson(language) }
                .onFailure { errors += "Materi ${language.name}: ${it.message}" }
                .getOrNull()
        }
        updates.update {
            it.copy(
                rotation = rotation + 1,
                lastSync = System.currentTimeMillis(),
                lastError = errors.joinToString("\n").ifBlank { null },
            )
        }
        return SyncReport(updated, newLesson, errors)
    }

    suspend fun recordError(message: String) {
        updates.update { it.copy(lastError = message) }
    }

    suspend fun clearAiData() = updates.clear()
}
