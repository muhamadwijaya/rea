package id.studio3d.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.LinkState
import id.studio3d.app.core.Product
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

/** Google Sheet berisi tautan afiliasi, dan seberapa sering tautannya dipakai. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SheetBox(app: StudioApp, state: AppState) {
    val scope = rememberCoroutineScope()
    val bound = state.company.sheet
    var link by rememberSaveable(bound) { mutableStateOf(bound) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun bind(to: String) = scope.launch {
        busy = true; message = null
        try { val n = app.core.call("bindSheet", args("link" to to)).jsonPrimitive.content; message = if (to.isEmpty()) null else "$n tautan terbaca"; if (to.isNotEmpty()) CompanyWorker.runNow(app) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { message = e.message } finally { busy = false }
    }
    Section("Google Sheet afiliasi") {
        Panel {
            Body("Isi satu tautan afiliasi per baris. Tim mengenali barangnya, membuat videonya, dan menaruh tautannya di caption.")
            Field("Tautan Google Sheet", link, "Di Google Sheet: Bagikan, lalu \"Siapa saja yang memiliki link\" sebagai Pelihat") { link = it.trim() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ bind(link) }, enabled = !busy && link.isNotEmpty() && link != bound) { Text(if (busy) "Membaca sheet" else if (bound.isEmpty()) "Hubungkan" else "Ganti sheet") }
                if (bound.isNotEmpty()) TextButton({ bind("") }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Lepas") }
            }
            message?.let { Body(it) }
            if (bound.isNotEmpty()) {
                val s = state.sheet
                if (s.error.isNotEmpty()) Body(s.error, color = Danger)
                else if (s.at > 0) Note("${s.rows} tautan, dicek ${s.at.at("HH.mm")}. Baris baru terbaca sendiri dalam 20 detik selama aplikasi terbuka, dan paling lama sekitar 15 menit saat aplikasi ditutup.")
                if (state.channels.none { it.settings.enabled }) Note("Semua kantor sedang mati, jadi sheet tidak dibaca.")
                Body(if (state.company.linksPerDay == 0) "Tautan baru tidak dijadwalkan" else "${state.company.linksPerDay} tautan per hari di tiap channel")
                Slider(state.company.linksPerDay.toFloat(), { v -> app.core.company { it.copy(linksPerDay = v.toInt()) } }, valueRange = 0f..5f, steps = 4)
                Body("Channel yang memuat tautan")
                val chosen = state.company.sheetPlatforms
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(chosen.isEmpty(), { app.core.company { it.copy(sheetPlatforms = emptyList()) } }, { Text("Semua") })
                    for (p in state.platforms) FilterChip(p in chosen, { app.core.company { it.copy(sheetPlatforms = if (p in chosen) chosen - p else chosen + p) } }, { Text(state.called(p)) })
                }
                Note("Channel anak selalu dilewati. Kolom yang dipahami: Link, Nama, Harga, Keterangan, dan Terjual. Toko tidak memberi angka penjualan ke aplikasi, jadi isi kolom Terjual supaya tim tahu mana yang laku.")
            }
        }
    }
}

/** Tautan dari sheet menurut keadaannya; yang butuh perhatian lebih dulu. */
fun LazyListScope.links(app: StudioApp, state: AppState) {
    val all = state.products.filter { it.sheet }; if (all.isEmpty()) return
    val groups = listOf(LinkState.TAK_DIKENAL, LinkState.LEMAH, LinkState.DIREKONSTRUKSI, LinkState.DIBACA, LinkState.BARU, LinkState.DIJADWALKAN, LinkState.TAYANG, LinkState.ISTIRAHAT)
    for (g in groups) {
        val some = all.filter { it.state == g }; if (some.isEmpty()) continue
        item(key = "kelompok-$g") { Section("${g.label} (${some.size})") {} }
        items(some, key = { it.id }) { LinkCard(app, state, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinkCard(app: StudioApp, state: AppState, p: Product) = Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
    val mine = state.jobs.filter { it.productId == p.id }
    Text(p.name.ifEmpty { p.link }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
    Note(listOfNotNull(p.store.label, p.price.ifEmpty { null }, "${mine.size} video", "${mine.sumOf { it.metrics.views }.compact()} tayangan", if (p.sold >= 0) "${p.sold.compact()} terjual" else null).joinToString(", "))
    if (p.why.isNotEmpty()) Body(p.why)
    if (p.target.isNotEmpty()) Note("Sasaran baru: ${p.target}. Percobaan ke-${p.rounds}.")
    if (p.state == LinkState.TAK_DIKENAL || p.state == LinkState.ISTIRAHAT) FlowRow { OutlinedButton({ app.core.send("retryLink", args("id" to p.id)); CompanyWorker.runNow(app) }) { Text("Coba lagi") } }
}
