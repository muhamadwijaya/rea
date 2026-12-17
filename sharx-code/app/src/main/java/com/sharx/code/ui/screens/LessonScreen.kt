package com.sharx.code.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.backend.Services
import com.sharx.code.backend.model.ExerciseFeedback
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.ui.components.AccentButton
import com.sharx.code.ui.components.CodeEditor
import com.sharx.code.ui.components.GhostButton
import com.sharx.code.ui.components.MarkdownText
import com.sharx.code.ui.components.Pill
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.RunPanel
import com.sharx.code.ui.components.SectionTitle
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.Navy950
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LessonState(
    val language: LanguageInfo? = null,
    val lessons: List<Lesson> = emptyList(),
    val lesson: Lesson? = null,
) {
    val index: Int get() = lessons.indexOfFirst { it.id == lesson?.id }
    val previous: Lesson? get() = lessons.getOrNull(index - 1)
    val next: Lesson? get() = lessons.getOrNull(index + 1)
}

data class ExerciseState(val loading: Boolean = false, val feedback: ExerciseFeedback? = null, val error: String = "")

class LessonViewModel(private val services: Services, languageId: String, lessonId: String) : ViewModel() {
    private val _state = MutableStateFlow(LessonState())
    val state: StateFlow<LessonState> = _state.asStateFlow()
    val code = MutableStateFlow(TextFieldValue(""))
    val session = CodeSession(viewModelScope, services.runner, services.ai)
    private val _exercise = MutableStateFlow(ExerciseState())
    val exercise: StateFlow<ExerciseState> = _exercise.asStateFlow()
    val progress = services.progress.state

    init {
        viewModelScope.launch {
            val language = services.repository.language(languageId) ?: return@launch
            val lessons = services.repository.lessons(languageId)
            val lesson = lessons.firstOrNull { it.id == lessonId } ?: lessons.firstOrNull() ?: return@launch
            _state.value = LessonState(language, lessons, lesson)
            code.value = TextFieldValue(lesson.code)
            services.progress.setLast(languageId, lesson.id)
            // Langsung tampilkan hasil contoh agar visual terlihat tanpa menekan apa pun.
            session.run(language, lesson, lesson.code)
        }
    }

    fun run() {
        val s = _state.value
        val language = s.language ?: return
        session.run(language, s.lesson, code.value.text)
    }

    fun reset() {
        val s = _state.value
        val lesson = s.lesson ?: return
        code.value = TextFieldValue(lesson.code)
        _exercise.value = ExerciseState()
        s.language?.let { session.run(it, lesson, lesson.code) }
    }

    fun explain() {
        val language = _state.value.language ?: return
        session.explain(language, code.value.text)
    }

    fun checkExercise() {
        val s = _state.value
        val language = s.language ?: return
        val lesson = s.lesson ?: return
        _exercise.value = ExerciseState(loading = true)
        viewModelScope.launch {
            _exercise.value = runCatching { services.ai.checkExercise(language, lesson, code.value.text) }.fold(
                onSuccess = { ExerciseState(feedback = it) },
                onFailure = { ExerciseState(error = it.message ?: "Gagal memeriksa jawaban.") },
            )
        }
    }

    fun markDone(done: Boolean = true) {
        val s = _state.value
        val language = s.language ?: return
        val lesson = s.lesson ?: return
        services.progress.markDone(language.id, lesson.id, done)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonScreen(
    languageId: String,
    lessonId: String,
    onBack: () -> Unit,
    onOpenLesson: (String) -> Unit,
) {
    val vm = sharxViewModel(key = "lesson-$languageId-$lessonId") { LessonViewModel(it, languageId, lessonId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val code by vm.code.collectAsStateWithLifecycle()
    val run by vm.session.run.collectAsStateWithLifecycle()
    val explain by vm.session.explain.collectAsStateWithLifecycle()
    val exercise by vm.exercise.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val language = state.language
    val lesson = state.lesson
    Scaffold(
        containerColor = Navy950,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(lesson?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (language != null && state.index >= 0) {
                            Text(
                                "${language.name} • Materi ${state.index + 1}/${state.lessons.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = language.group.accent(),
                            )
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") } },
                actions = {
                    if (language != null && lesson != null) {
                        val done = progress.isDone(language.id, lesson.id)
                        IconButton(onClick = { vm.markDone(!done) }) {
                            Icon(Icons.Filled.CheckCircle, "Tandai selesai", tint = if (done) YellowLight else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy950),
            )
        },
    ) { padding ->
        if (language == null || lesson == null) return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(lesson.level, language.group.accent(), filled = true)
                Pill("Kelompok ${language.group.label}", language.group.accent())
                if (lesson.source == "ai") Pill("Google AI Studio", RedLight)
            }
            if (lesson.summary.isNotBlank()) {
                Text(lesson.summary, style = MaterialTheme.typography.titleSmall, color = YellowLight)
            }
            MarkdownText(lesson.explanation)

            SectionTitle("Contoh Kode") {
                IconButton(onClick = { copy(context, code.text) }) { Icon(Icons.Filled.Share, "Salin kode", tint = BlueLight) }
                IconButton(onClick = vm::reset) { Icon(Icons.Filled.Refresh, "Kembalikan kode", tint = RedLight) }
            }
            CodeEditor(
                value = code,
                onValueChange = { vm.code.value = it },
                languageId = language.id,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Jalankan", vm::run, icon = Icons.Filled.PlayArrow, loading = run.running, modifier = Modifier.weight(1f))
                GhostButton("Jelaskan AI", vm::explain, icon = Icons.Filled.Info, loading = explain.loading, color = RedLight, modifier = Modifier.weight(1f))
            }
            Text(
                if (language.runner.name == "CONSOLE") {
                    "Kode contoh sudah diverifikasi. Ubah kodenya lalu tekan Jalankan — kode yang diubah dijalankan lewat Google AI Studio."
                } else {
                    "Kode dijalankan langsung di perangkat. Ubah lalu tekan Jalankan untuk melihat perubahan di Visual."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionTitle("Hasil")
            RunPanel(language, run, onConsole = vm.session::onConsole, modifier = Modifier.fillMaxWidth())

            AiExplanationCard(explain, onClose = vm.session::dismissExplain)

            if (lesson.exercise.isNotBlank()) {
                SharxCard(Modifier.fillMaxWidth(), borderColor = YellowLight.copy(alpha = 0.4f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Star, null, tint = YellowLight)
                            Text("  Latihan", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(lesson.exercise, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Tulis jawabanmu di editor di atas, lalu cek dengan AI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AccentButton("Cek Jawaban dengan AI", vm::checkExercise, icon = Icons.Filled.Done, loading = exercise.loading, modifier = Modifier.fillMaxWidth())
                        exercise.feedback?.let { feedback ->
                            Text(
                                if (feedback.correct) "✅ Benar!" else "❌ Belum tepat",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (feedback.correct) YellowLight else RedLight,
                            )
                            Text(feedback.feedback, style = MaterialTheme.typography.bodyMedium)
                            if (feedback.solution.isNotBlank()) {
                                MarkdownText("**Contoh jawaban:**\n```\n${feedback.solution}\n```")
                            }
                            if (feedback.correct) {
                                LaunchedEffect(feedback) { vm.markDone() }
                            }
                        }
                        if (exercise.error.isNotBlank()) Text(exercise.error, color = RedLight, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 24.dp)) {
                GhostButton(
                    "Sebelumnya",
                    { state.previous?.let { onOpenLesson(it.id) } },
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    enabled = state.previous != null,
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    if (state.next != null) "Selesai & Lanjut" else "Selesai",
                    {
                        vm.markDone()
                        val next = state.next
                        if (next != null) onOpenLesson(next.id) else onBack()
                    },
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun AiExplanationCard(state: AiTextState, onClose: () -> Unit) {
    if (state.text.isBlank() && state.error.isBlank()) return
    SharxCard(Modifier.fillMaxWidth(), borderColor = RedLight.copy(alpha = 0.5f)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Penjelasan AI Tutor", style = MaterialTheme.typography.titleMedium, color = RedLight, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Tutup") }
            }
            if (state.error.isNotBlank()) Text(state.error, color = RedLight)
            if (state.text.isNotBlank()) MarkdownText(state.text)
        }
    }
}

fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("kode", text))
    Toast.makeText(context, "Kode disalin", Toast.LENGTH_SHORT).show()
}
