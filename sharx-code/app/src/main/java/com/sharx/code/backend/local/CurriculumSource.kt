package com.sharx.code.backend.local

import android.content.Context
import com.sharx.code.backend.model.Curriculum
import com.sharx.code.backend.model.CurriculumIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Materi bawaan (offline) yang dikemas di assets/curriculum. */
class CurriculumSource(private val context: Context, private val json: Json) {
    private val mutex = Mutex()
    private var index: CurriculumIndex? = null
    private val cache = mutableMapOf<String, Curriculum>()

    suspend fun index(): CurriculumIndex = mutex.withLock {
        index ?: withContext(Dispatchers.IO) {
            json.decodeFromString<CurriculumIndex>(read("curriculum/index.json"))
        }.also { index = it }
    }

    suspend fun curriculum(languageId: String): Curriculum = mutex.withLock {
        cache[languageId] ?: withContext(Dispatchers.IO) {
            json.decodeFromString<Curriculum>(read("curriculum/$languageId.json"))
        }.also { cache[languageId] = it }
    }

    private fun read(path: String): String =
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
