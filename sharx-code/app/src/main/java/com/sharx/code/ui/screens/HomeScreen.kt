package com.sharx.code.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.backend.Services
import com.sharx.code.backend.local.Progress
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.UpdateState
import com.sharx.code.ui.components.GroupSelector
import com.sharx.code.ui.components.LanguageBadge
import com.sharx.code.ui.components.Pill
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.components.SharxLogo
import com.sharx.code.ui.components.SharxProgress
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.Navy600
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeState(
    val languages: List<LanguageInfo> = emptyList(),
    val progress: Progress = Progress(),
    val updates: UpdateState = UpdateState(),
) {
    fun total(language: LanguageInfo) = language.lessonCount + updates.aiLessons[language.id].orEmpty().size
    val totalLessons: Int get() = languages.sumOf { total(it) }
}

class HomeViewModel(services: Services) : ViewModel() {
    private val languages = MutableStateFlow<List<LanguageInfo>>(emptyList())
    val state: StateFlow<HomeState> = combine(
        languages,
        services.progress.state,
        services.repository.updateState,
    ) { langs, progress, updates -> HomeState(langs, progress, updates) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    init {
        viewModelScope.launch { languages.value = services.repository.languages() }
    }
}

@Composable
fun HomeScreen(
    padding: PaddingValues,
    onOpenLanguage: (String) -> Unit,
    onOpenLesson: (String, String) -> Unit,
) {
    val vm = sharxViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    var group by rememberSaveable { mutableStateOf(LanguageGroup.UI) }
    var query by rememberSaveable { mutableStateOf("") }

    val filtered = state.languages.filter { lang ->
        if (query.isBlank()) lang.group == group
        else listOf(lang.name, lang.tag, lang.description).any { it.contains(query.trim(), ignoreCase = true) }
    }
    val counts = state.languages.groupingBy { it.group }.eachCount()

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        fullWidth {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SharxLogo(Modifier.height(64.dp))
                Text(
                    "Belajar coding semua bahasa — dari dasar sampai proyek akhir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        fullWidth { StatsRow(state) }
        fullWidth { ContinueCard(state, onOpenLesson, onOpenLanguage) }
        fullWidth {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari bahasa (mis. Python, Flutter, SQL)…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Hapus") }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = YellowLight,
                    unfocusedBorderColor = Navy600,
                    cursorColor = YellowLight,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isBlank()) {
            fullWidth { GroupSelector(group, counts) { group = it } }
        } else {
            fullWidth { Text("Hasil pencarian: ${filtered.size} bahasa", style = MaterialTheme.typography.titleSmall) }
        }
        items(filtered, key = { it.id }) { language ->
            LanguageCard(language, state.progress.doneCount(language.id), state.total(language)) {
                onOpenLanguage(language.id)
            }
        }
    }
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun StatsRow(state: HomeState) {
    val done = state.progress.completed.size
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Stat("${state.languages.size}", "Bahasa", YellowLight, Modifier.weight(1f))
        Stat("${state.totalLessons}", "Materi", BlueLight, Modifier.weight(1f))
        Stat("$done", "Selesai", RedLight, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(value: String, label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    SharxCard(modifier) {
        Column {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = color)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ContinueCard(
    state: HomeState,
    onOpenLesson: (String, String) -> Unit,
    onOpenLanguage: (String) -> Unit,
) {
    val last = state.languages.firstOrNull { it.id == state.progress.lastLanguage }
    SharxCard(Modifier.fillMaxWidth(), borderColor = YellowLight.copy(alpha = 0.5f)) {
        if (last != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(last, 44.dp)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Lanjutkan belajar", style = MaterialTheme.typography.labelMedium, color = YellowLight)
                    Text(last.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${state.progress.doneCount(last.id)}/${state.total(last)} materi selesai",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PrimaryButton("Lanjut", { onOpenLesson(last.id, state.progress.lastLesson) }, icon = Icons.Filled.PlayArrow)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mulai perjalanan coding kamu 🚀", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Pilih kelompok UI (tampilan) atau Backend (logika & server), lalu pilih bahasa. " +
                        "Setiap materi punya contoh kode, hasil visual, dan latihan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton("Mulai dari HTML", { onOpenLanguage("html") }, icon = Icons.Filled.PlayArrow)
            }
        }
    }
}

@Composable
private fun LanguageCard(language: LanguageInfo, done: Int, total: Int, onClick: () -> Unit) {
    val accent = language.group.accent()
    SharxCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(language, 42.dp)
                Spacer(Modifier.weight(1f))
                Pill(language.group.label, accent)
            }
            Text(language.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                language.tag,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SharxProgress(if (total == 0) 0f else done.toFloat() / total, accent)
            Text("$done/$total materi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
