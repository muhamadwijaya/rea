package com.sharx.code.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.backend.Services
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.RunnerKind
import com.sharx.code.ui.components.CodeEditor
import com.sharx.code.ui.components.GhostButton
import com.sharx.code.ui.components.LanguageBadge
import com.sharx.code.ui.components.Pill
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.RunPanel
import com.sharx.code.ui.components.SectionTitle
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlaygroundState(
    val languages: List<LanguageInfo> = emptyList(),
    val language: LanguageInfo? = null,
)

class PlaygroundViewModel(private val services: Services) : ViewModel() {
    private val _state = MutableStateFlow(PlaygroundState())
    val state: StateFlow<PlaygroundState> = _state.asStateFlow()
    val code = MutableStateFlow(TextFieldValue(""))
    val session = CodeSession(viewModelScope, services.runner, services.ai)
    val settings = services.settings.state

    init {
        viewModelScope.launch {
            val languages = services.repository.languages()
            _state.value = PlaygroundState(languages, null)
            languages.firstOrNull { it.id == "javascript" }?.let { select(it) }
        }
    }

    fun select(language: LanguageInfo) {
        viewModelScope.launch {
            _state.value = _state.value.copy(language = language)
            session.clear()
            code.value = TextFieldValue(template(language))
        }
    }

    fun resetTemplate() {
        _state.value.language?.let { select(it) }
    }

    fun run() {
        val language = _state.value.language ?: return
        session.run(language, null, code.value.text)
    }

    fun explain() {
        val language = _state.value.language ?: return
        session.explain(language, code.value.text)
    }

    private suspend fun template(language: LanguageInfo): String =
        services.repository.builtinLessons(language.id).firstOrNull()?.code.orEmpty()
}

@Composable
fun PlaygroundScreen(padding: PaddingValues) {
    val vm = sharxViewModel { PlaygroundViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val code by vm.code.collectAsStateWithLifecycle()
    val run by vm.session.run.collectAsStateWithLifecycle()
    val explain by vm.session.explain.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val language = state.language

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Playground", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Tulis kode bebas di bahasa apa pun lalu lihat hasilnya di Visual & Output.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box {
            SharxCard(Modifier.fillMaxWidth(), onClick = { menuOpen = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (language != null) LanguageBadge(language, 40.dp)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(language?.name ?: "Pilih bahasa", style = MaterialTheme.typography.titleMedium)
                        if (language != null) {
                            Text("Kelompok ${language.group.label} • ${language.tag}", style = MaterialTheme.typography.bodySmall, color = language.group.accent())
                        }
                    }
                    Icon(Icons.Filled.ArrowDropDown, "Pilih bahasa")
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                LanguageGroup.entries.forEach { group ->
                    DropdownMenuItem(
                        text = { Text("— ${group.label}: ${group.subtitle} —", fontWeight = FontWeight.Bold, color = group.accent()) },
                        onClick = {},
                        enabled = false,
                    )
                    state.languages.filter { it.group == group }.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.name) },
                            leadingIcon = { LanguageBadge(item, 28.dp) },
                            onClick = { menuOpen = false; vm.select(item) },
                        )
                    }
                }
            }
        }

        if (language == null) return@Column

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (language.runner != RunnerKind.CONSOLE) {
                Pill("Berjalan langsung di perangkat", YellowLight)
            } else if (settings.hasApiKey) {
                Pill("Dijalankan oleh Gemini AI", RedLight)
            } else {
                Pill("Butuh API key Google AI Studio", RedLight)
            }
        }

        SectionTitle("Editor") {
            IconButton(onClick = { copy(context, code.text) }) { Icon(Icons.Filled.Share, "Salin", tint = BlueLight) }
            IconButton(onClick = vm::resetTemplate) { Icon(Icons.Filled.Refresh, "Template awal", tint = RedLight) }
        }
        CodeEditor(code, { vm.code.value = it }, language.id, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Jalankan", vm::run, icon = Icons.Filled.PlayArrow, loading = run.running, modifier = Modifier.weight(1f))
            GhostButton("Jelaskan AI", vm::explain, icon = Icons.Filled.Info, loading = explain.loading, color = RedLight, modifier = Modifier.weight(1f))
        }
        SectionTitle("Hasil")
        RunPanel(language, run, onConsole = vm.session::onConsole, modifier = Modifier.fillMaxWidth())
        AiExplanationCard(explain, onClose = vm.session::dismissExplain)
    }
}
