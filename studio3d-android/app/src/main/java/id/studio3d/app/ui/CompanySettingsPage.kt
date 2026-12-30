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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.args
import kotlinx.serialization.json.jsonPrimitive
import id.studio3d.app.core.CompanySettings
import id.studio3d.app.core.Role
import id.studio3d.app.core.SecretKeys
import kotlinx.coroutines.launch
import java.io.File

@SuppressLint("BatteryLife")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompanySettingsPage(app: StudioApp, state: AppState, secrets: Map<String, String>, onBack: () -> Unit, onWorkshop: () -> Unit) {
    val c = state.company
    fun edit(f: (CompanySettings) -> CompanySettings) = app.core.company(f)
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
            Text("Pengaturan perusahaan", style = MaterialTheme.typography.titleLarge)
        }
        Section("Otak karyawan") {
            Panel {
                val linked = secrets[SecretKeys.OPENROUTER].orEmpty().isNotEmpty()
                var entering by remember { mutableStateOf<String?>(null) }
                val waiting = entering == "Menunggu persetujuan di peramban"
                Body(if (linked) "OpenRouter sudah terhubung." else "Hubungkan OpenRouter cukup dengan masuk lewat peramban, tanpa menyalin kunci.")
                Button({
                    scope.launch {
                        entering = "Menunggu persetujuan di peramban"
                        entering = try { "Terhubung, ${app.core.call("openrouterLogin", stop = "stopLogin").jsonPrimitive.content} model gratis siap" } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.message }
                    }
                }, enabled = !waiting) { Text(if (linked) "Masuk ulang ke OpenRouter" else "Masuk dengan OpenRouter") }
                if (waiting) OutlinedButton({ app.core.send("stopLogin") }) { Text("Batal") }
                entering?.let { Note(it) }
                Field("Kunci OpenRouter", secrets[SecretKeys.OPENROUTER].orEmpty(), "Terisi sendiri setelah masuk, atau tempel dari openrouter.ai/keys. Disimpan terenkripsi hanya di ponsel ini.", secret = true) { app.secrets.put(SecretKeys.OPENROUTER to it.trim().ifEmpty { null }) }
                Body(
                    if (state.ai.models.isEmpty()) "Daftar model gratis diambil otomatis saat tim mulai bekerja."
                    else "${state.ai.models.size} model gratis tersedia, diperbarui ${state.ai.refreshedAt.at("d MMM HH.mm")}. Bila satu gagal, tim langsung pindah ke berikutnya.",
                )
                if (state.ai.lastModel.isNotEmpty()) Note("Terakhir dipakai: ${state.ai.lastModel}. Hari ini ${state.ai.calls} panggilan, ${state.ai.switches} kali pindah model.")
                if (state.ai.blockedUntil > System.currentTimeMillis()) Body("${state.ai.note} (${state.ai.blockedUntil.at("d MMM HH.mm")})", color = Danger)
                Toggle("Hemat token", "Saran tim digabung ke satu permintaan, dan riset yang belum perlu ditunda", c.saver) { v -> edit { it.copy(saver = v) } }
                Toggle("Claude atau ChatGPT mengambil alih saat jatah habis", "Memakai akun yang masuk di Bengkel, bukan API. Jatah langgananmu ikut terpakai", c.claudeBackup) { v -> edit { it.copy(claudeBackup = v) } }
                if (state.ai.claudeCalls > 0) Note("Hari ini Claude mengerjakan ${state.ai.claudeCalls} tugas, sekitar ${(state.ai.claudeTokens / 1000).coerceAtLeast(1)} ribu token.")
                if (state.ai.gptCalls > 0) Note("Hari ini ChatGPT mengerjakan ${state.ai.gptCalls} tugas, sekitar ${(state.ai.gptTokens / 1000).coerceAtLeast(1)} ribu token.")
                for ((name, m) in state.ai.crew.toSortedMap()) {
                    val resting = m.restUntil > System.currentTimeMillis()
                    Body("$name: ${m.calls} tugas hari ini" + (if (m.model.isEmpty()) "" else ", ${m.model}") + if (resting) ". Istirahat sampai ${m.restUntil.at("HH.mm")}" else "", color = if (resting) Danger else Muted)
                }
                if (state.ai.crew.values.any { it.restUntil > System.currentTimeMillis() }) OutlinedButton({ app.core.send("wakeAi") }) { Text("Coba lagi yang sedang istirahat") }
                Note("Semua AI yang terhubung bekerja bersamaan: OpenRouter, DeepSeek dan Antigravity dari Bengkel 3D, serta Gemini. Yang gagal langsung digantikan yang lain. Isi tugas pada jatah gratis Google boleh dipakai Google untuk menyempurnakan produknya.")
                OutlinedButton(onWorkshop) { Text("Tambah AI di Bengkel") }
                var refreshing by remember { mutableStateOf<String?>(null) }
                OutlinedButton({
                    scope.launch {
                        refreshing = "Memperbarui"
                        refreshing = try { "${app.core.call("models").jsonPrimitive.content} model gratis ditemukan" } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.message }
                    }
                }, enabled = refreshing != "Memperbarui") { Text("Perbarui daftar model") }
                refreshing?.let { Note(it) }
                Note("Batas OpenRouter untuk akun gratis: 50 panggilan per hari, atau 1.000 bila pernah membeli kredit \$10. Satu video memakai sekitar 6-9 panggilan.")
            }
        }
        Section("Otak semua tim") { Panel { EveryMind(app) } }
        Section("Suara AI") {
            Panel {
                Field("Kunci Google AI Studio", secrets[SecretKeys.GEMINI].orEmpty(), "Gratis dari aistudio.google.com/apikey. Dipakai untuk suara narator, transkrip klip, serta memilih benda 3D dan mencocokkan gambar dengan naskah.", secret = true) { app.secrets.put(SecretKeys.GEMINI to it.trim().ifEmpty { null }) }
                Note("Coba dan pilih suaranya per channel di tab Atur, termasuk apa yang dilakukan saat jatah gratisnya habis.")
            }
        }
        Section("Bengkel 3D") {
            Panel {
                val shop by app.core.shop.collectAsStateWithLifecycle()
                Body(when {
                    !shop.supported -> "Ponsel 32-bit ini tidak bisa menjalankan bengkel. Video memakai properti bawaan."
                    !shop.installed -> "Claude Code, Blender, dan SolidCraft belum dipasang."
                    shop.loggedIn == true && shop.gptIn == true -> "Claude dan ChatGPT sudah masuk ke akunmu dan siap bekerja."
                    shop.loggedIn == true || shop.gptIn == true -> "${if (shop.loggedIn == true) "Claude" else "ChatGPT"} sudah masuk ke akunmu dan siap bekerja."
                    else -> "Terpasang, tinggal masuk ke akun Claude atau ChatGPT."
                })
                if (shop.supported) Button(onWorkshop) { Text("Buka bengkel") }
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
        Section("Karakter di dalam video") {
            Panel {
                Body("Mengganti robot pemandu di video semua channel. Tiap channel bisa punya karakter sendiri di tab Atur.")
                ModelPicker(app, "pemandu", "", state.mascots[""].orEmpty(), state.figures[state.mascots[""]], "mascot", args("platform" to null), false, 0x5B6CFF) { s -> guides(s, null) }
                Text("Pemain tambahan untuk semua channel", style = MaterialTheme.typography.titleMedium)
                Actors(app, state, null)
            }
        }
        Section("Mesin 3D") {
            Panel {
                Toggle("Layar kantor memuat web asli", "TV dan monitor membuka YouTube, Google Trends, dan Wikipedia selama kantor dilihat. Memakai kuota internet", c.liveScreens) { v -> edit { it.copy(liveScreens = v) } }
                Toggle("Render Full HD", "1080x1920. Matikan bila ponsel cepat panas (jadi 720x1280)", c.fullHd) { v -> edit { it.copy(fullHd = v) } }
                val percent by app.phone.progress.collectAsStateWithLifecycle()
                var busy by remember { mutableStateOf(false) }
                var result by remember { mutableStateOf<String?>(null) }
                val file = File(app.filesDir, "video/contoh.mp4")
                Button({
                    scope.launch {
                        busy = true; result = null
                        result = try {
                            file.parentFile?.mkdirs()
                            app.core.call("sample", args("out" to file.path)); "Contoh selesai"
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { "Render gagal: ${e.message}" } finally { busy = false }
                    }
                }, enabled = !busy) { Text(if (busy) "Merender $percent%" else "Buat video contoh") }
                if (busy) LinearProgressIndicator({ percent / 100f })
                result?.let { Body(it); if (file.exists()) OutlinedButton({ openVideo(context, file) }) { Text("Putar contoh") } }
                Note("Bisa dicoba sebelum mengisi kunci apa pun; dengan kunci Google AI Studio, contohnya langsung bersuara AI.")
            }
        }
        Section("Pelajaran tim") {
            Panel {
                Toggle("Tim mencari keahlian sendiri", "Jabatan yang belum punya skill dipasangkan satu dari daftar saran, dan tautan contoh darimu dicarikan panduannya di GitHub. Hanya yang lisensinya bebas dipakai", c.selfTaught) { v -> edit { it.copy(selfTaught = v) } }
                Body(if (state.lessons.isEmpty()) "Belum ada pelajaran. Semua aktivitas disimpan di ponsel ini dan diringkas sekali sehari." else "${state.lessons.size} pelajaran dibaca tim sebelum bekerja" + if (state.trainedAt > 0) ", diringkas ${state.trainedAt.at("d MMM HH.mm")}." else ".")
                for (l in state.lessons.take(6)) Body(l.text, color = Muted)
                var training by remember { mutableStateOf<String?>(null) }
                OutlinedButton({
                    scope.launch {
                        training = "Melatih"
                        training = try { app.core.call("train"); "Selesai" } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.message }
                    }
                }, enabled = training != "Melatih") { Text("Latih sekarang") }
                training?.let { Note(it) }
            }
        }
        Section("Kantor pusat") { Note("Direktur utama memimpin keempat direktur channel.") }
        for (e in state.staff) if (e.platform == null && e.role != Role.SPECIALIST) EmployeeCard(app, e, null, state.figures[e.character])
        Section("Spesialis untuk semua channel") {
            Note("Spesialis yang direkrut di sini memberi masukan bergiliran untuk video di keempat platform, paling banyak tiga orang per video.")
        }
        for (e in state.staff) if (e.platform == null && e.role == Role.SPECIALIST) EmployeeCard(app, e, null, state.figures[e.character])
        Recruit(app, state, null)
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
