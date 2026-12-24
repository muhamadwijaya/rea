package com.sharx.code.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.backend.Services
import com.sharx.code.backend.local.AppSettings
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.UpdateState
import com.sharx.code.ui.components.AccentButton
import com.sharx.code.ui.components.GhostButton
import com.sharx.code.ui.components.LanguageBadge
import com.sharx.code.ui.components.Pill
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.components.versionLabel
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class LibraryViewModel(private val services: Services) : ViewModel() {
    val updates: StateFlow<UpdateState> = services.repository.updateState
    val settings: StateFlow<AppSettings> = services.settings.state
    private val _languages = MutableStateFlow<List<LanguageInfo>>(emptyList())
    val languages: StateFlow<List<LanguageInfo>> = _languages.asStateFlow()
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        viewModelScope.launch { _languages.value = services.repository.languages() }
    }

    fun library(language: LanguageInfo, state: UpdateState) = services.repository.library(language, state)

    fun sync(group: LanguageGroup?) = launchBusy(group?.label ?: "all") {
        val count = services.repository.syncLibraries(group)
        "Berhasil memperbarui $count bahasa."
    }

    fun autoUpdateNow() = launchBusy("auto") {
        val report = services.repository.autoUpdate()
        buildString {
            append("Library: ${report.librariesUpdated} bahasa diperbarui.")
            report.newLesson?.let { (lang, lesson) -> append("\nMateri baru ${lang.name}: ${lesson.title}") }
            if (report.errors.isNotEmpty()) append("\n" + report.errors.joinToString("\n"))
        }
    }

    private fun launchBusy(tag: String, block: suspend () -> String) {
        if (_busy.value != null) return
        _busy.value = tag
        _message.value = null
        viewModelScope.launch {
            _message.value = runCatching { block() }.getOrElse { error ->
                val text = error.message ?: "Gagal memperbarui."
                services.repository.recordError(text)
                text
            }
            _busy.value = null
        }
    }
}

@Composable
fun LibraryScreen(padding: PaddingValues, onOpenSettings: () -> Unit) {
    val vm = sharxViewModel { LibraryViewModel(it) }
    val updates by vm.updates.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val languages by vm.languages.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Library & Update AI", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Versi bahasa, library populer, dan materi baru diperbarui otomatis setiap hari lewat Google AI Studio (Gemini).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SharxCard(Modifier.fillMaxWidth(), borderColor = YellowLight.copy(alpha = 0.4f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusLine("API key", if (settings.hasApiKey) "Terpasang" else "Belum diisi", if (settings.hasApiKey) YellowLight else RedLight)
                    StatusLine("Model", settings.activeModel, BlueLight)
                    StatusLine(
                        "Update otomatis",
                        when {
                            !settings.autoUpdate -> "Nonaktif"
                            settings.hasApiKey -> "Aktif (harian)"
                            else -> "Menunggu API key"
                        },
                        if (settings.autoUpdate && settings.hasApiKey) YellowLight else RedLight,
                    )
                    StatusLine(
                        "Terakhir sinkron",
                        if (updates.lastSync == 0L) "Belum pernah" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(updates.lastSync)),
                        BlueLight,
                    )
                    StatusLine("Materi AI", "${updates.aiLessons.values.sumOf { it.size }} materi", RedLight)
                    updates.lastError?.let { Text("Error terakhir: $it", color = RedLight, style = MaterialTheme.typography.bodySmall) }
                    if (!settings.hasApiKey) {
                        PrimaryButton("Isi API Key di Pengaturan", onOpenSettings, modifier = Modifier.fillMaxWidth())
                    } else {
                        PrimaryButton("Update Sekarang (Library + Materi)", { vm.autoUpdateNow() }, icon = Icons.Filled.Refresh, loading = busy == "auto", enabled = busy == null, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Update UI", { vm.sync(LanguageGroup.UI) }, loading = busy == "UI", enabled = busy == null, modifier = Modifier.weight(1f))
                            AccentButton("Update Backend", { vm.sync(LanguageGroup.BACKEND) }, loading = busy == "Backend", enabled = busy == null, modifier = Modifier.weight(1f))
                        }
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = YellowLight) }
                }
            }
        }
        LanguageGroup.entries.forEach { group ->
            item(key = "group-${group.name}") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill("Kelompok ${group.label}", group.accent(), filled = true)
                    Spacer(Modifier.size(8.dp))
                    Text(group.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(languages.filter { it.group == group }, key = { "lib-${it.id}" }) { language ->
                LibraryLanguageItem(language, vm.library(language, updates))
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun LibraryLanguageItem(language: LanguageInfo, library: com.sharx.code.backend.model.LibrarySnapshot) {
    var open by rememberSaveable(language.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SharxCard(Modifier.fillMaxWidth(), onClick = { open = !open }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(language, 40.dp)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(language.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${versionLabel(library.latestVersion.ifBlank { language.version })} • ${library.libraries.size} library" +
                            if (library.updatedAt > 0) " • diperbarui AI" else " • bawaan",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (library.updatedAt > 0) YellowLight else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (library.updatedAt > 0) Icon(Icons.Filled.Star, null, tint = YellowLight, modifier = Modifier.size(18.dp))
                Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
            }
        }
        AnimatedVisibility(open) { LibraryCard(library) }
    }
}
