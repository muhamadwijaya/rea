package id.studio3d.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Period
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.WishStage
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

fun rupiah(v: Long): String = (if (v < 0) "-Rp" else "Rp") + kotlin.math.abs(v).toString().reversed().chunked(3).joinToString(".").reversed()

/** Kolom nominal: hanya angka yang diterima, titik ribuannya tampil di bawahnya. */
@Composable
private fun Amount(label: String, text: String, change: (String) -> Unit) = OutlinedTextField(
    text, { t -> change(t.filter(Char::isDigit).take(13)) }, Modifier.fillMaxWidth(), label = { Text(label) }, supportingText = { Text(rupiah(text.toLongOrNull() ?: 0)) },
    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(12.dp),
)

/** Target uang pemilik, kemajuannya, dan rencana direktur utama untuk mengejarnya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GodTarget(app: StudioApp?, state: AppState) = Section("Target GOD") {
    val c = state.company
    var editing by remember(c.godAmount, c.godPeriod) { mutableStateOf(c.godAmount == 0L) }
    Panel {
        if (editing) {
            var amount by rememberSaveable { mutableStateOf(c.godAmount.takeIf { it > 0 }?.toString().orEmpty()) }
            var period by rememberSaveable { mutableStateOf(c.godPeriod) }
            Body("Tulis uang yang harus dihasilkan tim. Direktur utama membaginya ke tiap channel dan memimpin tim mengejarnya.", color = Muted)
            Amount("Nominal target", amount) { amount = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (p in Period.entries) FilterChip(period == p, { period = p }, { Text("Per ${p.label}") }) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    app?.core?.send("god", args("amount" to (amount.toLongOrNull() ?: 0), "period" to period)); editing = false
                    app?.let { CompanyWorker.runNow(it) }
                }, enabled = amount.isNotEmpty()) { Text("Tetapkan target") }
                if (c.godAmount > 0) TextButton({ editing = false }) { Text("Batal") }
            }
            return@Panel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(rupiah(c.godAmount), style = MaterialTheme.typography.run { if (LocalNarrow.current) titleLarge else headlineLarge }); Note("per ${c.godPeriod.label}, sudah masuk ${rupiah(state.earnedAll)}") }
            TextButton({ editing = true }) { Text("Ubah") }
        }
        LinearProgressIndicator({ (state.earnedAll.toFloat() / c.godAmount).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), color = Earned, trackColor = Line)
        val plan = state.strategy
        val boss = state.employee(null, Role.DIRECTOR_GENERAL)?.name ?: "Direktur utama"
        if (plan == null) Body("$boss sedang menyusun strateginya. Hasilnya muncul di sini.", color = Muted)
        else {
            Body(plan.summary)
            for (o in plan.orders) Column {
                Text("${o.platform.label}: ${rupiah(state.earned[o.platform] ?: 0)} dari ${rupiah(o.goal)}", style = MaterialTheme.typography.titleMedium)
                Body("${state.employee(o.platform, Role.CHANNEL_HEAD)?.name ?: "Direktur"}: ${o.focus}")
            }
            if (plan.reality.isNotEmpty()) Note("Penilaian jujur: ${plan.reality}")
            if (plan.needs.isNotEmpty()) { Text("Perlu kamu lakukan", style = MaterialTheme.typography.titleMedium); plan.needs.forEach { Body(it) } }
            Note("Disusun $boss ${if (plan.byClaude) "memakai Claude" else "memakai AI gratis"}, ${plan.at.at("d MMM HH.mm")}. Target memandu kerja tim, bukan jaminan penghasilan.")
        }
        IncomeEntry(app, state)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IncomeEntry(app: StudioApp?, state: AppState) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) { TextButton({ open = true }) { Text("Catat uang masuk") }; return }
    var amount by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf<Platform?>(null) }
    Note("Platform tidak memberi angka penghasilan ke aplikasi ini, jadi catat saat uangnya masuk supaya tim tahu mana yang menghasilkan.")
    Amount("Uang masuk", amount) { amount = it }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (p in state.platforms) FilterChip(platform == p, { platform = if (platform == p) null else p }, { Text(state.called(p)) }) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ app?.core?.send("income", args("amount" to amount.toLong(), "platform" to platform)); amount = "" }, enabled = (amount.toLongOrNull() ?: 0) > 0) { Text("Catat") }
        TextButton({ open = false }) { Text("Tutup") }
    }
    if (state.incomes.isNotEmpty()) Frame(220.dp) {
        for (i in state.incomes) Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Body(rupiah(i.amount)); Note("${i.platform?.label ?: "Umum"}, ${i.at.at("d MMM HH.mm")}") }
            TextButton({ app?.core?.send("removeIncome", args("id" to i.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
        }
    }
}

/** Pemilik menempel tautan contoh; tim mempelajarinya lalu langsung membuat videonya. [only] untuk halaman satu channel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WishBox(app: StudioApp?, state: AppState, only: Platform? = null) = Section("Minta konten dari tautan") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var fresh by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable(only) { mutableStateOf(listOfNotNull(only ?: state.channels.firstOrNull { it.settings.enabled }?.platform ?: Platform.YOUTUBE)) }
    var message by remember { mutableStateOf<String?>(null) }
    Panel {
        Body("Tempel tautan video atau artikel. Direktur utama mempelajarinya, lalu tim langsung membuat versi kita sendiri.", color = Muted)
        key(fresh) {
            Field("Tautan video atau artikel", url) { url = it.trim() }
            Field("Kamu mau yang seperti apa?", note, "Boleh dikosongkan", lines = 2) { note = it }
        }
        if (only == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (p in state.platforms) FilterChip(p in chosen, { chosen = if (p in chosen) chosen - p else chosen + p }, { Text(state.called(p)) }) }
        Button({
            scope.launch {
                message = try {
                    app?.core?.call("wish", args("url" to url, "note" to note, "platforms" to JsonArray(chosen.map { JsonPrimitive(it.name) })))
                    url = ""; note = ""; fresh++; CompanyWorker.runNow(context); null
                } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message }
            }
        }, enabled = url.isNotEmpty() && chosen.isNotEmpty()) { Text("Kerjakan sekarang") }
        message?.let { Body(it, color = Danger) }
    }
    val mine = state.wishes.filter { only == null || only in it.platforms }
    if (mine.isNotEmpty()) Frame(300.dp) {
        for (w in mine) Column(Modifier.fillMaxWidth().clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(w.url))) } }.padding(horizontal = 8.dp)) {
            Text(w.title.ifEmpty { w.url.removePrefix("https://").take(60) }, style = MaterialTheme.typography.titleMedium)
            when (w.stage) {
                WishStage.READ -> Note(w.error?.let { "Dicoba lagi: $it" } ?: "Sedang dipelajari tim")
                WishStage.DONE -> { Body("Yang tim pahami: ${w.understood}"); Note("Dikerjakan untuk ${w.platforms.joinToString { it.label }}. Lihat di tab Konten.") }
                WishStage.FAILED -> Body(w.error ?: "Tautan tidak bisa dibaca", color = Danger)
            }
            Row {
                if (w.stage == WishStage.FAILED) TextButton({ app?.core?.send("retryWish", args("id" to w.id)); CompanyWorker.runNow(context) }) { Text("Coba lagi") }
                TextButton({ app?.core?.send("removeWish", args("id" to w.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
            }
        }
    }
}

private val Earned = androidx.compose.ui.graphics.Color(0xFF35D07F)
