package id.studio3d.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.agents.ClaudeBrain
import id.studio3d.app.core.AppState
import id.studio3d.app.core.CompanySettings
import id.studio3d.app.core.Platform
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.Samples
import id.studio3d.app.render.accent
import kotlinx.coroutines.launch
import java.io.File

@SuppressLint("BatteryLife")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompanySettingsPage(app: StudioApp, state: AppState, secrets: Map<String, String>, onBack: () -> Unit) {
    val c = state.company
    fun edit(f: (CompanySettings) -> CompanySettings) = app.store.update { it.copy(company = f(it.company)) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
            Text("Pengaturan perusahaan", style = MaterialTheme.typography.titleLarge)
        }
        Section("Otak agen") {
            Panel {
                Field("Kunci API Claude", secrets[SecretKeys.CLAUDE].orEmpty(), "Dari platform.claude.com. Disimpan terenkripsi hanya di ponsel ini.", secret = true) { app.secrets.put(SecretKeys.CLAUDE to it.trim()) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((id, price) in ClaudeBrain.PRICES) FilterChip(c.model == id, { edit { it.copy(model = id) } }, { Text(id.removePrefix("claude-") + " (\$${price.second.toString().removeSuffix(".0")} per juta token keluar)") })
                }
                Body("Pagu biaya \$%.0f per hari".format(c.dailyBudgetUsd))
                Slider(c.dailyBudgetUsd.toFloat(), { v -> edit { it.copy(dailyBudgetUsd = v.toInt().toDouble()) } }, valueRange = 1f..30f, steps = 28)
                Note("Total terpakai \$%.2f (perkiraan dari jumlah token). Tim berhenti sampai besok saat pagu tercapai.".format(state.spend.totalUsd))
            }
        }
        Section("Pasar dan bahasa") {
            Panel {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((code, lang, name) in markets) FilterChip(c.country == code, { edit { it.copy(country = code, language = lang) } }, { Text(name) })
                }
                Note("Menentukan sumber tren, jam tayang, bahasa naskah, dan suara narator.")
            }
        }
        Section("Mesin 3D") {
            Panel {
                Toggle("Render Full HD", "1080x1920. Matikan bila ponsel cepat panas (jadi 720x1280)", c.fullHd) { v -> edit { it.copy(fullHd = v) } }
                var percent by remember { mutableStateOf<Int?>(null) }
                var result by remember { mutableStateOf<String?>(null) }
                val file = File(app.filesDir, "video/contoh.mp4")
                Button({
                    scope.launch {
                        percent = 0; result = null
                        try {
                            file.parentFile?.mkdirs()
                            app.video.render(Samples.demo, Platform.YOUTUBE.accent(), 1.15f, if (c.fullHd) RenderSpec.FULL_HD else RenderSpec.HD, file) { percent = it }
                            result = "Contoh selesai"
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { result = "Render gagal: ${e.message}" } finally { percent = null }
                    }
                }, enabled = percent == null) { Text(percent?.let { "Merender $it%" } ?: "Buat video contoh") }
                percent?.let { p -> LinearProgressIndicator({ p / 100f }) }
                result?.let { Body(it); if (file.exists()) OutlinedButton({ openVideo(context, file) }) { Text("Putar contoh") } }
                Note("Tidak memakai API, jadi bisa dicoba sebelum mengisi kunci apa pun.")
            }
        }
        Section("Kerja di latar belakang") {
            Panel {
                val exempt = app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName)
                Body(if (exempt) "Tim boleh bekerja kapan saja saat layar mati." else "Android bisa menunda kerja tim saat layar mati, sehingga video telat tayang.")
                if (!exempt) Button({
                    app.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Izinkan kerja tanpa henti") }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

private val markets = listOf(
    Triple("ID", "Bahasa Indonesia", "Indonesia"), Triple("MY", "Bahasa Melayu", "Malaysia"),
    Triple("US", "Bahasa Inggris", "Amerika Serikat"),
)
