package com.sharx.code.backend.local

import android.content.Context
import com.sharx.code.backend.model.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Penyimpanan pembaruan dari Google AI Studio (info library & materi AI).
 * Ditulis atomik (file sementara lalu rename) agar tidak rusak saat aplikasi ditutup.
 */
class UpdateStore(context: Context, private val json: Json) {
    private val file = File(context.filesDir, "ai_updates.json")
    private val mutex = Mutex()
    private val _state = MutableStateFlow(readFile())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private fun readFile(): UpdateState = runCatching {
        if (file.exists()) json.decodeFromString<UpdateState>(file.readText()) else UpdateState()
    }.getOrElse { UpdateState() }

    suspend fun update(transform: (UpdateState) -> UpdateState): UpdateState = mutex.withLock {
        val next = transform(_state.value)
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(UpdateState.serializer(), next))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
        _state.value = next
        next
    }

    suspend fun clear() = update { UpdateState() }
}
