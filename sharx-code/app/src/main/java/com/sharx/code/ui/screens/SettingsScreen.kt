package com.sharx.code.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sharx.code.BuildConfig
import com.sharx.code.backend.Services
import com.sharx.code.backend.local.AppSettings
import com.sharx.code.backend.remote.GeminiClient
import com.sharx.code.backend.sync.UpdateScheduler
import com.sharx.code.ui.components.AccentButton
import com.sharx.code.ui.components.GhostButton
import com.sharx.code.ui.components.PrimaryButton
import com.sharx.code.ui.components.SharxCard
import com.sharx.code.ui.components.SharxLogo
import com.sharx.code.ui.theme.Navy600
import com.sharx.code.ui.theme.Navy900
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ConnectionState(
    val testing: Boolean = false,
    val message: String = "",
    val ok: Boolean = false,
    val models: List<String> = emptyList(),
)

class SettingsViewModel(private val services: Services, private val appContext: android.content.Context) : ViewModel() {
    val settings: StateFlow<AppSettings> = services.settings.state
    private val _connection = MutableStateFlow(ConnectionState())
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    fun saveKey(key: String) {
        services.settings.update { it.copy(apiKey = key.trim(), resolvedModel = "", resolvedAt = 0) }
        reschedule()
        if (key.isNotBlank()) test()
    }

    fun setModel(model: String) {
        services.settings.update { it.copy(model = model.ifBlank { AppSettings.AUTO_MODEL }) }
    }

    fun setAutoUpdate(enabled: Boolean) {
        services.settings.update { it.copy(autoUpdate = enabled) }
        reschedule()
    }

    fun test() {
        _connection.value = ConnectionState(testing = true)
        viewModelScope.launch {
            _connection.value = runCatching {
                val models = services.gemini.listModels()
                val best = GeminiClient.pickBestModel(models)
                if (best != null) {
                    services.settings.update { it.copy(resolvedModel = best, resolvedAt = System.currentTimeMillis()) }
                }
                val names = models.filter { "generateContent" in it.methods && it.name.startsWith("gemini") }.map { it.name }
                ConnectionState(
                    ok = true,
                    message = "Terhubung ✓ ${names.size} model Gemini tersedia. Model otomatis: ${best ?: AppSettings.FALLBACK_MODEL}",
                    models = names.take(12),
                )
            }.getOrElse { ConnectionState(message = it.message ?: "Gagal terhubung.") }
        }
    }

    fun resetProgress() = services.progress.reset()

    fun clearAi() {
        viewModelScope.launch { services.repository.clearAiData() }
    }

    private fun reschedule() {
        val s = services.settings.current
        UpdateScheduler.apply(appContext, s.autoUpdate && s.hasApiKey)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(padding: PaddingValues) {
    val context = LocalContext.current
    val vm = sharxViewModel { SettingsViewModel(it, context.applicationContext) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    var key by rememberSaveable { mutableStateOf(settings.apiKey) }
    var model by rememberSaveable { mutableStateOf(if (settings.model == AppSettings.AUTO_MODEL) "" else settings.model) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.apiKey) { if (key.isBlank()) key = settings.apiKey }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = YellowLight,
        unfocusedBorderColor = Navy600,
        cursorColor = YellowLight,
        focusedLabelColor = YellowLight,
    )

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Pengaturan", style = MaterialTheme.typography.headlineSmall)

        SharxCard(Modifier.fillMaxWidth(), borderColor = YellowLight.copy(alpha = 0.4f)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Google AI Studio (Gemini API)", style = MaterialTheme.typography.titleMedium, color = YellowLight)
                Text(
                    "API key dipakai untuk: update library otomatis, materi baru, menjalankan kode yang diubah, " +
                        "penjelasan AI, dan cek latihan. Key hanya disimpan di perangkat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API key") },
                    placeholder = { Text("AIza…") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) { Icon(Icons.Filled.Lock, if (showKey) "Sembunyikan" else "Tampilkan") }
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Simpan", { vm.saveKey(key) }, icon = Icons.Filled.Check, modifier = Modifier.weight(1f))
                    GhostButton("Tes Koneksi", vm::test, icon = Icons.Filled.Refresh, loading = connection.testing, enabled = settings.hasApiKey, modifier = Modifier.weight(1f))
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                }) { Text("Dapatkan API key gratis di aistudio.google.com/apikey →", color = YellowLight) }
                if (connection.message.isNotBlank()) {
                    Text(connection.message, color = if (connection.ok) YellowLight else RedLight, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        SharxCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Model AI", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Kosongkan untuk mode otomatis: aplikasi memilih Gemini Flash terbaru sendiri. Aktif sekarang: ${settings.activeModel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Nama model (opsional)") },
                    placeholder = { Text("otomatis") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (connection.models.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        connection.models.forEach { name ->
                            FilterChip(
                                selected = model == name,
                                onClick = { model = name },
                                label = { Text(name) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = YellowLight, selectedLabelColor = Navy900),
                            )
                        }
                    }
                }
                GhostButton("Terapkan Model", { vm.setModel(model) }, modifier = Modifier.fillMaxWidth())
            }
        }

        SharxCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Update library otomatis", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Setiap hari (saat online): versi & library terbaru untuk kelompok UI dan Backend + 1 materi baru bergiliran.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.autoUpdate,
                    onCheckedChange = vm::setAutoUpdate,
                    colors = SwitchDefaults.colors(checkedThumbColor = Navy900, checkedTrackColor = YellowLight),
                )
            }
        }

        SharxCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Data", style = MaterialTheme.typography.titleMedium)
                AccentButton("Reset progres belajar", { confirm = "progress" }, icon = Icons.Filled.Delete, modifier = Modifier.fillMaxWidth())
                GhostButton("Hapus data AI (library & materi AI)", { confirm = "ai" }, color = RedLight, modifier = Modifier.fillMaxWidth())
            }
        }

        SharxCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                SharxLogo(Modifier.height(72.dp))
                Text("Versi ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium)
                Text(
                    "Aplikasi belajar coding: materi dasar sampai proyek akhir untuk kelompok UI & Backend, " +
                        "hasil kode tampil di panel Visual.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "progress") "Reset progres?" else "Hapus data AI?") },
            text = { Text("Tindakan ini tidak bisa dibatalkan.") },
            confirmButton = {
                TextButton(onClick = {
                    if (what == "progress") vm.resetProgress() else vm.clearAi()
                    confirm = null
                }) { Text("Ya, hapus", color = RedLight) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Batal") } },
        )
    }
}
