package com.sharx.code.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.backend.Services
import com.sharx.code.backend.local.Progress
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.backend.model.LibrarySnapshot
import com.sharx.code.ui.components.AccentButton
import com.sharx.code.ui.components.LanguageBadge
import com.sharx.code.ui.components.Pill
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.SectionTitle
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.components.SharxProgress
import com.sharx.code.ui.components.versionLabel
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.Navy950
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LanguageState(
    val language: LanguageInfo? = null,
    val lessons: List<Lesson> = emptyList(),
    val library: LibrarySnapshot? = null,
    val progress: Progress = Progress(),
)

class LanguageViewModel(private val services: Services, private val languageId: String) : ViewModel() {
    private val base = MutableStateFlow<Pair<LanguageInfo?, List<Lesson>>>(null to emptyList())
    val state: StateFlow<LanguageState> = combine(
        base,
        services.repository.updateState,
        services.progress.state,
    ) { (language, builtin), updates, progress ->
        LanguageState(
            language = language,
            lessons = builtin + services.repository.aiLessons(languageId, updates),
            library = language?.let { services.repository.library(it, updates) },
            progress = progress,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LanguageState())

    private val _generating = MutableStateFlow(false)
    val generating: StateFlow<Boolean> = _generating.asStateFlow()
    val messages = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            base.value = services.repository.language(languageId) to services.repository.builtinLessons(languageId)
        }
    }

    fun generate(topic: String) {
        val language = state.value.language ?: return
        _generating.value = true
        viewModelScope.launch {
            messages.value = runCatching { services.repository.generateLesson(language, topic) }.fold(
                onSuccess = { "Materi baru ditambahkan: ${it.title}" },
                onFailure = { it.message ?: "Gagal membuat materi." },
            )
            _generating.value = false
        }
    }

    fun delete(lesson: Lesson) {
        viewModelScope.launch { services.repository.deleteAiLesson(languageId, lesson.id) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageScreen(languageId: String, onBack: () -> Unit, onOpenLesson: (String) -> Unit) {
    val vm = sharxViewModel(key = "lang-$languageId") { LanguageViewModel(it, languageId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val generating by vm.generating.collectAsStateWithLifecycle()
    val message by vm.messages.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var askTopic by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.messages.value = null }
    }

    val language = state.language
    Scaffold(
        containerColor = Navy950,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(language?.name ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy950),
            )
        },
    ) { padding ->
        if (language == null) return@Scaffold
        val done = state.progress.doneCount(language.id)
        val nextLesson = state.lessons.firstOrNull { !state.progress.isDone(language.id, it.id) } ?: state.lessons.firstOrNull()
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                SharxCard(Modifier.fillMaxWidth(), borderColor = language.group.accent().copy(alpha = 0.4f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LanguageBadge(language, 60.dp)
                            Spacer(Modifier.size(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(language.name, style = MaterialTheme.typography.headlineSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Pill("Kelompok ${language.group.label}", language.group.accent())
                                    Pill(versionLabel(state.library?.latestVersion?.ifBlank { null } ?: language.version), BlueLight)
                                }
                            }
                        }
                        Text(language.tag, style = MaterialTheme.typography.labelLarge, color = language.group.accent())
                        Text(language.description, style = MaterialTheme.typography.bodyMedium)
                        SharxProgress(if (state.lessons.isEmpty()) 0f else done.toFloat() / state.lessons.size, language.group.accent())
                        Text("$done dari ${state.lessons.size} materi selesai", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrimaryButton(
                                if (done == 0) "Mulai Belajar" else "Lanjutkan",
                                { nextLesson?.let { onOpenLesson(it.id) } },
                                icon = Icons.Filled.PlayArrow,
                                modifier = Modifier.weight(1f),
                            )
                            AccentButton(
                                "Materi AI",
                                { askTopic = true },
                                icon = Icons.Filled.Star,
                                loading = generating,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            state.library?.let { library ->
                if (library.libraries.isNotEmpty()) {
                    item { SectionTitle("Library & Framework Populer") }
                    item { LibraryCard(library) }
                }
            }

            item { SectionTitle("Kurikulum (${state.lessons.size} materi)") }
            var lastLevel = ""
            state.lessons.forEachIndexed { index, lesson ->
                val levelLabel = if (lesson.source == "ai") "Materi dari Google AI Studio" else lesson.level
                if (levelLabel != lastLevel) {
                    lastLevel = levelLabel
                    item(key = "h-$levelLabel-$index") {
                        Text(
                            levelLabel.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (lesson.source == "ai") RedLight else YellowLight,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                item(key = lesson.id) {
                    LessonRow(
                        number = index + 1,
                        lesson = lesson,
                        done = state.progress.isDone(language.id, lesson.id),
                        onClick = { onOpenLesson(lesson.id) },
                        onDelete = if (lesson.source == "ai") ({ vm.delete(lesson) }) else null,
                    )
                }
            }
        }
    }

    if (askTopic) {
        var topic by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askTopic = false },
            title = { Text("Materi baru dari Google AI Studio") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tulis topik yang ingin dipelajari, atau kosongkan agar AI memilih materi lanjutan berikutnya.")
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        placeholder = { Text("mis. REST API, animasi, database") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { askTopic = false; vm.generate(topic) }) { Text("Buat Materi", color = YellowLight) }
            },
            dismissButton = { TextButton(onClick = { askTopic = false }) { Text("Batal") } },
        )
    }
}

@Composable
fun LibraryCard(library: LibrarySnapshot) {
    SharxCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (library.updatedAt > 0) {
                Text(
                    "Versi terbaru: ${library.latestVersion}" + if (library.grounded) " • data Google Search" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = YellowLight,
                )
                if (library.releaseNote.isNotBlank()) Text(library.releaseNote, style = MaterialTheme.typography.bodySmall)
            }
            library.libraries.forEach { lib ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lib.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (lib.version.isNotBlank()) Pill(lib.version, BlueLight)
                    }
                    if (lib.description.isNotBlank()) {
                        Text(lib.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (lib.install.isNotBlank()) {
                        Text(lib.install, style = com.sharx.code.ui.theme.MonoStyle.copy(color = YellowLight))
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonRow(number: Int, lesson: Lesson, done: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)?) {
    SharxCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "%02d".format(number),
                style = MaterialTheme.typography.titleMedium,
                color = if (done) YellowLight else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(lesson.title, style = MaterialTheme.typography.titleSmall)
                if (lesson.summary.isNotBlank()) {
                    Text(lesson.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Hapus materi AI", tint = RedLight) }
            }
            if (done) Icon(Icons.Filled.CheckCircle, "Selesai", tint = YellowLight)
        }
    }
}
