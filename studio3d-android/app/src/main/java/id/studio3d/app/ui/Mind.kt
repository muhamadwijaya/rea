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

private val brains = listOf(
    "" to "Otomatis", "Claude:opus" to "Claude Opus", "Claude:sonnet" to "Claude Sonnet", "Claude:haiku" to "Claude Haiku",
    "OpenCode" to "DeepSeek (OpenCode)", "Antigravity" to "Antigravity", "Gemini" to "Gemini", "OpenRouter" to "OpenRouter gratis",
)
private fun brainName(ai: String) = brains.firstOrNull { it.first == ai }?.second ?: ai.substringAfter(':')

/** Yang masih harus dilakukan pemilik supaya otak itu bisa bekerja, null bila tidak ada yang diketahui kurang. */
private fun missing(ai: String, shop: Shop, free: FreeAi, secrets: Map<String, String>): String? {
    val name = ai.substringBefore(':'); val rest = free.crew[name]?.takeIf { it.restUntil > System.currentTimeMillis() }
    return when {
        ai.isEmpty() -> null
        name == "Claude" && !shop.installed -> "Pasang Bengkel 3D dulu di Pengaturan, lalu masuk ke Claude."
        name == "Claude" && shop.loggedIn == false -> "Masuk ke Claude dulu di Bengkel 3D."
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Mind(app: StudioApp, e: Employee) {
    val context = LocalContext.current
    val state by app.core.state.collectAsStateWithLifecycle()
    val shop by app.core.shop.collectAsStateWithLifecycle()
    val secrets by app.secrets.values.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val peers = state.staff.count { it.title == e.title }
    var all by remember(e.id) { mutableStateOf(false) }
    if (peers > 1) Toggle("Berlaku untuk semua ${e.title}", "Pilihan otak dan skill di bawah dipakai $peers orang di semua channel", all) { all = it }

    fun choose(ai: String, only: Boolean) = app.core.send("brain", args("id" to e.id, "ai" to ai, "only" to only, "all" to all)) { s ->
        s.copy(staff = s.staff.map { if (it.id == e.id || all && it.title == e.title) it.copy(brain = ai, brainOnly = only && ai.isNotEmpty()) else it })
    }
    Text("Otak", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, name) in brains) FilterChip(e.brain == id || id == "OpenRouter" && e.brain.startsWith("OpenRouter:"), { choose(id, e.brainOnly) }, { Text(name) })
    }
    if (e.brain.startsWith("OpenRouter") && state.ai.models.isNotEmpty()) {
        Note("Pilih satu model gratis, atau biarkan berganti sendiri. Daftarnya mengikuti OpenRouter.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in state.ai.models.take(12)) FilterChip(e.brain == "OpenRouter:$m", { choose(if (e.brain == "OpenRouter:$m") "OpenRouter" else "OpenRouter:$m", e.brainOnly) }, { Text(m) })
        }
    }
    missing(e.brain, shop, state.ai, secrets)?.let { Body(it, color = Danger) }
    when {
        e.brain.isEmpty() -> Note("AI yang sedang longgar dipilihkan untuk tiap tugas.")
        e.brain.startsWith("Claude") -> Note("Memakai login langganan Claude di Bengkel, bukan API. Opus paling pintar tetapi paling cepat menghabiskan jatah langgananmu; Haiku paling hemat.")
        else -> Note("Memakai jatah gratisnya.")
    }
    if (e.role == Role.MODELER && e.brain.isNotEmpty() && !e.brain.startsWith("Claude")) Note("Hanya Claude yang bisa mengoperasikan Blender dan SolidCraft. Dengan otak ini, benda disusun dari bentuk dasar.", color = Danger)
    if (e.brain.isNotEmpty()) Toggle("Jangan digantikan AI lain", "Bila jatahnya habis, tugasnya menunggu dan video bisa terlambat. Bila dimatikan, AI lain menggantikan sementara", e.brainOnly) { choose(e.brain, it) }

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
    val picks = PICKS.filter { e.role in it.roles && e.skills.none { s -> s == it.id || s.startsWith(it.id + "/") } }
    if (picks.isNotEmpty()) Text("Skill dari video referensi", style = MaterialTheme.typography.titleMedium)
    for (p in picks) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(p.id, style = MaterialTheme.typography.titleMedium); Note(p.about) }
        OutlinedButton({ want = p.want; learn("https://github.com/${p.id}") }, enabled = !busy) { Text("Pasang") }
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

/** Skill video yang cocok untuk satu jabatan. [want] mengarahkan panduan mana yang dipelajari lebih dulu. */
private class Pick(val id: String, val about: String, val want: String, val roles: Set<Role>)
private val PICKS = listOf(
    Pick("iart-ai/motion-skills", "Teknik motion graphics: tulisan bergerak, penjelasan visual, dan pergantian adegan", "explainer kinetic typography", setOf(Role.DIRECTOR, Role.WRITER)),
    Pick("CloudAI-X/threejs-skills", "Teknik animasi, cahaya, dan bahan benda 3D", "animation lighting", setOf(Role.DIRECTOR, Role.MODELER, Role.RENDER)),
    Pick("heygen-com/hyperframes", "Teknik menyusun adegan, teks, dan transisi video", "transitions captions", setOf(Role.DIRECTOR, Role.QC)),
    Pick("AgriciDaniel/claude-shorts", "Cara menilai dan memilih momen terkuat untuk video pendek", "hook scoring", setOf(Role.CLIPPER, Role.WRITER, Role.QC)),
    Pick("kurbaitaev/ghost-editor", "Gaya potongan, teks, dan adegan gerak untuk video vertikal", "motion captions", setOf(Role.CLIPPER, Role.QC)),
    Pick("kajisho5/ffmpeg-skill", "Teknik memotong dan mengemas video", "short vertical", setOf(Role.CLIPPER)),
)
