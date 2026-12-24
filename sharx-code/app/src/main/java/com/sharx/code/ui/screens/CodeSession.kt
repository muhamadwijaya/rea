package com.sharx.code.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sharx.code.SharxApp
import com.sharx.code.backend.Services
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.backend.model.RunResult
import com.sharx.code.backend.model.RunSource
import com.sharx.code.backend.remote.AiTutor
import com.sharx.code.backend.runner.CodeRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RunUiState(
    val result: RunResult? = null,
    val runId: Int = 0,
    val running: Boolean = false,
    val consoleLines: List<String> = emptyList(),
)

data class AiTextState(
    val loading: Boolean = false,
    val text: String = "",
    val error: String = "",
)

/** Status menjalankan & menjelaskan kode, dipakai layar Materi dan Playground. */
class CodeSession(
    private val scope: CoroutineScope,
    private val runner: CodeRunner,
    private val ai: AiTutor,
) {
    private val _run = MutableStateFlow(RunUiState())
    val run: StateFlow<RunUiState> = _run.asStateFlow()
    private val _explain = MutableStateFlow(AiTextState())
    val explain: StateFlow<AiTextState> = _explain.asStateFlow()
    private var job: Job? = null

    fun run(language: LanguageInfo, lesson: Lesson?, code: String) {
        job?.cancel()
        _run.update { it.copy(running = true, consoleLines = emptyList()) }
        job = scope.launch {
            val result = runCatching { runner.run(language, lesson, code) }.getOrElse { error ->
                RunResult(stderr = error.message ?: "Gagal menjalankan kode.", exitCode = 1, source = RunSource.INFO)
            }
            _run.update { it.copy(result = result, runId = it.runId + 1, running = false, consoleLines = emptyList()) }
        }
    }

    fun onConsole(line: String) {
        _run.update { it.copy(consoleLines = it.consoleLines + line) }
    }

    fun clear() {
        job?.cancel()
        _run.value = RunUiState()
        _explain.value = AiTextState()
    }

    fun explain(language: LanguageInfo, code: String, question: String = "") {
        _explain.value = AiTextState(loading = true)
        scope.launch {
            _explain.value = runCatching { ai.explain(language, code, question) }.fold(
                onSuccess = { AiTextState(text = it) },
                onFailure = { AiTextState(error = it.message ?: "Gagal menghubungi AI.") },
            )
        }
    }

    fun dismissExplain() {
        _explain.value = AiTextState()
    }
}

/** Membuat ViewModel dengan akses ke [Services] backend. */
@Composable
inline fun <reified VM : ViewModel> sharxViewModel(
    key: String? = null,
    crossinline create: (Services) -> VM,
): VM {
    val services = (LocalContext.current.applicationContext as SharxApp).services
    return viewModel(key = key, factory = viewModelFactory { initializer { create(services) } })
}

@Composable
fun services(): Services = (LocalContext.current.applicationContext as SharxApp).services
