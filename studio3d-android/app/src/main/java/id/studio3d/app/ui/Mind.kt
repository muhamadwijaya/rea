package id.studio3d.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Employee
import id.studio3d.app.core.FreeAi
import id.studio3d.app.core.Repo
import id.studio3d.app.core.Role
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Shop
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

private val providers = listOf("" to "Otomatis", "Claude" to "Claude", "ChatGPT" to "ChatGPT", "OpenRouter" to "OpenRouter gratis", "OpenCode" to "OpenCode (DeepSeek)", "Gemini" to "Gemini", "Antigravity" to "Antigravity")
/** Model Claude dan ChatGPT di akun langganan, dengan sebutannya; dipakai juga di Bengkel. */
internal val claudeModels = listOf("haiku" to "Haiku, hemat jatah", "sonnet" to "Sonnet, seimbang", "opus" to "Opus, paling teliti")
internal val gptModels = listOf("gpt-6-luna" to "Luna, paling hemat", "gpt-6.2-sol" to "6.2 Sol, seimbang", "gpt-6.3-astra" to "6.3 Astra, paling teliti")
/** Model yang bisa dipilih untuk satu AI. Yang pertama tanpa nama model: mengikuti setelan atau berganti sendiri. */
private fun models(name: String, free: FreeAi): List<Pair<String, String>> = when (name) {
    "Claude" -> listOf("" to "Ikut setelan Bengkel") + claudeModels
    "ChatGPT" -> listOf("" to "Ikut setelan Bengkel") + gptModels
    "OpenRouter" -> free.models.take(16).let { m -> if (m.isEmpty()) m.map { it to it } else listOf("" to "Berganti sendiri") + m.map { it to it } }
    "OpenCode" -> free.openCode.take(16).let { m -> if (m.isEmpty()) m.map { it to it } else listOf("" to "Berganti sendiri") + m.map { it to it } }
    else -> emptyList()
}
private fun brainName(ai: String): String {
    val name = ai.substringBefore(':'); val model = ai.substringAfter(':', "")
    return (providers.firstOrNull { it.first == name }?.second ?: name).let { if (model.isEmpty()) it else if (name == "Claude" || name == "ChatGPT") "$name ${(claudeModels + gptModels).firstOrNull { m -> m.first == model }?.second?.substringBefore(',') ?: model}" else model }
}

/** AI lebih dulu, lalu modelnya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrainPicker(app: StudioApp, now: String, pick: (String) -> Unit) {
    val state by app.core.state.collectAsStateWithLifecycle(); val shop by app.core.shop.collectAsStateWithLifecycle(); val secrets by app.secrets.values.collectAsStateWithLifecycle()
    val name = now.substringBefore(':')
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((id, label) in providers) FilterChip(name == id, { if (name != id) pick(id) }, { Text(label) }) }
    val all = models(name, state.ai)
    if (all.isNotEmpty()) {
        Body("Model ${providers.first { it.first == name }.second}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((id, label) in all) { val ai = if (id.isEmpty()) name else "$name:$id"; FilterChip(now == ai, { pick(ai) }, { Text(label) }) } }
    } else if (name == "OpenRouter" || name == "OpenCode") {
        val scope = rememberCoroutineScope(); var said by remember(name) { mutableStateOf<String?>(null) }
        OutlinedButton({ scope.launch { said = "Mengambil daftarnya"; said = try { app.core.call("models"); "Daftarnya sudah diperbarui. Bila AI ini belum muncul, pasang dulu di Bengkel 3D." } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } } }, enabled = said != "Mengambil daftarnya") { Text("Tampilkan pilihan modelnya") }
        said?.let { Note(it) }
    }
    missing(now, shop, state.ai, secrets)?.let { Body(it, color = Danger) }
    when (name) {
        "" -> Note("AI yang sedang longgar dipilihkan untuk tiap tugas.")
        "Claude" -> Note("Memakai login langganan Claude di Bengkel, bukan API. Opus paling pintar tetapi paling cepat menghabiskan jatah langgananmu; Haiku paling hemat.")
        "ChatGPT" -> Note("Memakai login langganan ChatGPT di Bengkel, bukan API.")
        else -> Note("Memakai jatah gratisnya.")
    }
}

/** Satu otak untuk semua orang di semua tim, dari halaman Pengaturan. */
@Composable
fun EveryMind(app: StudioApp) {
    val state by app.core.state.collectAsStateWithLifecycle()
    val team = state.staff.filter { it.role != Role.RENDER && it.role != Role.PUBLISHER }; val same = team.map { it.brain }.distinct().singleOrNull()
    var ai by remember { mutableStateOf(same.orEmpty()) }; var only by remember { mutableStateOf(team.isNotEmpty() && team.all { it.brainOnly }) }; var done by remember { mutableStateOf(false) }
    Body(if (same == null) "Sekarang tiap orang memakai otak yang berbeda-beda." else "Sekarang semua memakai ${brainName(same)}.")
    BrainPicker(app, ai) { ai = it; done = false }
    if (ai.isNotEmpty()) Toggle("Jangan digantikan AI lain", "Bila jatahnya habis, tugasnya menunggu dan video bisa terlambat", only) { only = it; done = false }
    Button({ applyAll(app, ai, only); done = true }) { Text("Terapkan ke semua tim") }
    if (done) Note("Sudah dipakai ${team.size} orang di semua channel.")
}
private fun applyAll(app: StudioApp, ai: String, only: Boolean) = app.core.send("brains", args("ai" to ai, "only" to only)) { s ->
    s.copy(staff = s.staff.map { if (it.role == Role.RENDER || it.role == Role.PUBLISHER) it else it.copy(brain = ai, brainOnly = only && ai.isNotEmpty()) })
}

/** Yang masih harus dilakukan pemilik supaya otak itu bisa bekerja, null bila tidak ada yang diketahui kurang. */
private fun missing(ai: String, shop: Shop, free: FreeAi, secrets: Map<String, String>): String? {
    val name = ai.substringBefore(':'); val rest = free.crew[name]?.takeIf { it.restUntil > System.currentTimeMillis() }
    return when {
        ai.isEmpty() -> null
        name == "Claude" && !shop.installed -> "Pasang Bengkel 3D dulu di Pengaturan, lalu masuk ke Claude."
        name == "Claude" && shop.loggedIn == false -> "Masuk ke Claude dulu di Bengkel 3D."
        name == "ChatGPT" && !shop.codex -> "Pasang ChatGPT dulu di Bengkel 3D."
        name == "ChatGPT" && shop.gptIn == false -> "Masuk ke ChatGPT dulu di Bengkel 3D."
        name == "OpenCode" && !shop.openCode || name == "Antigravity" && !shop.antigravity -> "Belum dipasang. Buka Bengkel 3D di Pengaturan."
        name == "Antigravity" && shop.googleIn == false -> "Masuk ke Google dulu di Bengkel 3D."
        name == "OpenRouter" && secrets[SecretKeys.OPENROUTER].isNullOrEmpty() -> "Hubungkan OpenRouter dulu di Pengaturan."
        name == "Gemini" && secrets[SecretKeys.GEMINI].isNullOrEmpty() -> "Isi kunci Google AI Studio dulu di Pengaturan."
        name == "OpenRouter" && free.blockedUntil > System.currentTimeMillis() -> "${free.note} (sampai ${free.blockedUntil.at("d MMM HH.mm")})"
        rest != null -> "Sedang istirahat sampai ${rest.restUntil.at("HH.mm")}: ${rest.note}"
        else -> null
    }
}

/** Otak dan keahlian seorang karyawan dalam satu-dua baris. */
@Composable
fun MindLine(app: StudioApp, e: Employee) {
    val state by app.core.state.collectAsStateWithLifecycle()
    val desk = state.desks[e.id]
    val by = desk?.by.orEmpty()
    if (e.brain.isNotEmpty() || by.isNotEmpty()) Note((if (e.brain.isEmpty()) "Otak otomatis" else "Otak: ${brainName(e.brain)}") + if (by.isEmpty()) "" else ", tugas terakhir oleh $by")
    if (desk != null && desk.note.isNotEmpty()) Note(desk.note, color = Danger)
    if (e.skills.isNotEmpty()) Note("Belajar dari ${e.skills.joinToString { id -> state.skills.firstOrNull { it.id == id }?.title ?: id }}")
}

/** Memilih otak karyawan dan bahan belajarnya. */
@Composable
fun Mind(app: StudioApp, e: Employee) {
    val context = LocalContext.current
    val state by app.core.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val peers = state.staff.count { it.title == e.title }
    var all by remember(e.id) { mutableStateOf(false) }
    if (peers > 1) Toggle("Berlaku untuk semua ${e.title}", "Pilihan otak dan skill di bawah dipakai $peers orang di semua channel", all) { all = it }

    fun choose(ai: String, only: Boolean) = app.core.send("brain", args("id" to e.id, "ai" to ai, "only" to only, "all" to all)) { s ->
        s.copy(staff = s.staff.map { if (it.id == e.id || all && it.title == e.title) it.copy(brain = ai, brainOnly = only && ai.isNotEmpty()) else it })
    }
    Text("Otak", style = MaterialTheme.typography.titleMedium)
    BrainPicker(app, e.brain) { choose(it, e.brainOnly) }
    if (e.role == Role.MODELER && e.brain.isNotEmpty() && !e.brain.startsWith("Claude") && !e.brain.startsWith("ChatGPT")) Note("Hanya Claude dan ChatGPT yang bisa mengoperasikan Blender dan SolidCraft. Dengan otak ini, benda disusun dari bentuk dasar.", color = Danger)
    if (e.brain.isNotEmpty()) Toggle("Jangan digantikan AI lain", "Bila jatahnya habis, tugasnya menunggu dan video bisa terlambat. Bila dimatikan, AI lain menggantikan sementara", e.brainOnly) { choose(e.brain, it) }

    var spread by remember(e.id, e.brain) { mutableStateOf(false) }
    OutlinedButton({ applyAll(app, e.brain, e.brainOnly); spread = true }) { Text("Terapkan ke semua tim") }
    if (spread) Note("Semua orang di semua channel sekarang memakai ${brainName(e.brain)}.")

    Text("Skill", style = MaterialTheme.typography.titleMedium)
    for (id in e.skills) {
        val k = state.skills.firstOrNull { it.id == id } ?: continue
        val note = k.notes[e.title]
        var open by remember(e.id, id) { mutableStateOf(false) }
        Text(k.title, style = MaterialTheme.typography.titleMedium)
        Note(
            when {
                !note?.text.isNullOrEmpty() -> "${note!!.text.lines().count { it.isNotBlank() }} teknik sudah dipelajari dan dipakai"
                note != null && note.tries >= 3 -> "Tidak bisa dipelajari: ${note.error}"
                note != null && note.error.isNotEmpty() -> "Dicoba lagi: ${note.error}"
                else -> "Menunggu dipelajari"
            } + (if (k.auto) ". Ditemukan sendiri oleh tim" else "") + ". Lisensi: ${k.license.ifEmpty { "tidak disebutkan" }}",
        )
        if (k.used > 0) Note("Dipakai mengerjakan ${k.used} tugas, terakhir ${k.usedAt.at("d MMM HH.mm")}")
        if (open) Body(note?.text.orEmpty(), color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!note?.text.isNullOrEmpty()) TextButton({ open = !open }) { Text(if (open) "Tutup" else "Lihat") }
            TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(k.url))) } }) { Text("Buka repo") }
            TextButton({ app.core.send("dropSkill", args("id" to e.id, "skill" to id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Lepas") }
        }
    }
    var want by remember(e.id) { mutableStateOf("") }
    var link by remember(e.id) { mutableStateOf("") }
    var busy by remember(e.id) { mutableStateOf(false) }
    var message by remember(e.id) { mutableStateOf<String?>(null) }
    var found by remember(e.id) { mutableStateOf<List<Repo>>(emptyList()) }
    fun ask(cmd: String, arg: JsonElement, done: (JsonElement) -> Unit) = scope.launch {
        busy = true; message = null
        try { done(app.core.call(cmd, arg)) } catch (x: CancellationException) { throw x } catch (x: Exception) { message = x.message } finally { busy = false }
    }
    fun learn(from: String) = ask("learnSkill", args("id" to e.id, "link" to from, "want" to want, "all" to all)) { message = it.jsonPrimitive.content; CompanyWorker.runNow(app) }
    val tips = state.tips[e.role.name].orEmpty().filter { t -> e.skills.none { it == t.id || it.startsWith(t.id + "/") } }
    if (tips.isNotEmpty()) { Text("Disarankan untuk ${e.title}", style = MaterialTheme.typography.titleMedium); Note("Diperbarui tiap hari dari GitHub, hanya yang bintangnya tinggi dan lisensinya bebas.") }
    for (t in tips) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(t.id, style = MaterialTheme.typography.titleMedium); Note("${t.stars.toLong().compact()} bintang, lisensi ${t.license}. ${t.about}" + if (t.sure) "" else " Baru ditemukan, belum diperiksa.") }
        OutlinedButton({ want = t.want; learn("https://github.com/${t.id}") }, enabled = !busy) { Text("Pasang") }
    }
    Field("Cari skill", "", "Kata bahasa Inggris paling banyak hasilnya, misalnya: blender animation") { want = it }
    Button({ ask("findSkills", args("query" to want)) { found = AppJson.decodeFromJsonElement(it); if (found.isEmpty()) message = "Tidak ada yang cocok. Coba kata lain." } }, enabled = !busy && want.isNotBlank()) { Text(if (busy) "Tunggu" else "Cari") }
    for (r in found) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(r.id, style = MaterialTheme.typography.titleMedium)
            Note(if (r.installs > 0) "${r.installs.toLong().compact()} kali dipasang menurut skills.sh" else "${r.stars.toLong().compact()} bintang, lisensi ${r.license.ifEmpty { "tidak disebutkan" }}. ${r.about}")
        }
        val home = r.id.split('/').take(2).joinToString("/")
        if (e.skills.any { it == r.id || r.installs > 0 && it.startsWith("$home/") && it.endsWith("/" + r.id.substringAfterLast('/')) }) Note("Terpasang") else OutlinedButton({ learn(r.url) }, enabled = !busy) { Text("Pasang") }
    }
    Field("Atau tempel tautan repo", "", "https://github.com/pemilik/nama, atau langsung ke satu foldernya") { link = it }
    OutlinedButton({ learn(link) }, enabled = !busy && link.isNotBlank()) { Text("Tambahkan repo") }
    message?.let { Body(it) }
    Note("Yang diambil hanya panduan tertulisnya, lalu diringkas menjadi teknik kerja. Program di dalam repo tidak pernah dijalankan.")
}
