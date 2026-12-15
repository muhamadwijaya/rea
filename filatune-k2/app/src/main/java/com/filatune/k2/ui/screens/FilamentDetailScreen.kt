package com.filatune.k2.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.engine.ProfileSheet
import com.filatune.k2.backend.engine.SheetRow
import com.filatune.k2.backend.engine.SheetTab
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.backend.engine.fmt
import com.filatune.k2.backend.model.Abrasive
import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.SupportStatus
import com.filatune.k2.backend.model.nozzleLabel
import com.filatune.k2.ui.components.AdviceBox
import com.filatune.k2.ui.components.Bullet
import com.filatune.k2.ui.components.KeyValue
import com.filatune.k2.ui.components.OriginLegend
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.SettingRow
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.Rating
import com.filatune.k2.ui.components.SectionTitle
import com.filatune.k2.ui.components.StatTile
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Graphite700
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.theme.categoryColor
import com.filatune.k2.ui.settings.TemperaturePanel
import com.filatune.k2.ui.settings.UserTemps

@Composable
fun FilamentDetailScreen(
    padding: PaddingValues,
    id: String,
    onBack: () -> Unit,
    onInfillGallery: () -> Unit = {},
    onSlice: (String, Double, ResultOption) -> Unit = { _, _, _ -> },
) {
    val filament = FilamentCatalog.byId(id) ?: return
    var nozzle by rememberSaveable { mutableStateOf(K2Pro.DEFAULT_NOZZLE) }
    var option by rememberSaveable { mutableStateOf(ResultOption.STANDARD) }
    val temps = UserTemps.of(id)
    val result = remember(filament, nozzle, option, temps) { ProfileEngine.compute(filament, nozzle, option, temps) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali") }
            Text(filament.name, style = MaterialTheme.typography.titleLarge, color = TextHigh, modifier = Modifier.weight(1f), maxLines = 1)
            if (filament.printable) {
                IconButton(onClick = { share(context, ProfileSheet.shareText(result)) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Bagikan setting")
                }
            }
        }
        LazyColumn(
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { OverviewPanel(filament) }
            if (!filament.printable) {
                item { NotSupportedPanel(filament) }
                item { MaterialPanel(filament) }
            } else {
                item {
                    ConfiguratorPanel(
                        filament = filament,
                        nozzle = nozzle,
                        option = option,
                        onNozzle = { nozzle = it },
                        onOption = { option = it },
                    )
                }
                when (val r = result) {
                    is ProfileResult.Blocked -> item { BlockedPanel(r) }
                    is ProfileResult.Ready -> {
                        item { SummaryPanel(r) }
                        item { TemperaturePanel(r.values) }
                        item {
                            Button(
                                onClick = { onSlice(filament.id, nozzle, option) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color(0xFF2A1D00)),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Slice model dengan profil ini", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (r.advice.isNotEmpty()) {
                            item { SectionTitle("Catatan & peringatan", "${r.advice.size} hal untuk kombinasi ini") }
                            items(r.advice) { AdviceBox(it) }
                        }
                        val sheet = ProfileSheet.build(r.values)
                        val tab = sheet[tabIndex.coerceIn(0, sheet.lastIndex)]
                        val needle = query.trim()
                        item(key = "sheet-head") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionTitle(
                                    "Setting lengkap Creality Print",
                                    "Nama setting & nilai dalam bahasa Inggris seperti di slicer. Ketuk setting untuk animasi & penjelasan.",
                                )
                                OriginLegend()
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    placeholder = { Text("Cari setting, mis. seam, retraction…") },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (query.isNotEmpty()) {
                                            IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Hapus pencarian") }
                                        }
                                    },
                                )
                            }
                        }
                        if (needle.isEmpty()) {
                            item(key = "sheet-tabs") {
                                SettingTabs(sheet, tabIndex) { tabIndex = it; expanded = null }
                            }
                            if (tab.note.isNotEmpty()) {
                                item(key = "sheet-note") { Text(tab.note, color = TextMid, style = MaterialTheme.typography.bodySmall) }
                            }
                            items(tab.groups, key = { "g/${tab.title}/${it.title}" }) { group ->
                                SettingGroupPanel(
                                    title = group.title,
                                    note = group.note,
                                    rows = group.rows,
                                    keyPrefix = "${tab.title}/${group.title}",
                                    expanded = expanded,
                                    onToggle = { k -> expanded = if (expanded == k) null else k },
                                    onInfillGallery = onInfillGallery,
                                )
                            }
                        } else {
                            val hits = sheet.flatMap { t ->
                                t.groups.mapNotNull { g ->
                                    val whole = g.title.contains(needle, ignoreCase = true)
                                    val rows = if (whole) g.rows else g.rows.filter { it.matches(needle) }
                                    if (rows.isEmpty()) null else Triple(t, g, rows)
                                }
                            }
                            item(key = "sheet-hits") {
                                Text(
                                    if (hits.isEmpty()) "Tidak ada setting yang cocok dengan \"$needle\"."
                                    else "${hits.sumOf { it.third.size }} setting cocok dengan \"$needle\"",
                                    color = TextMid,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            items(hits, key = { "h/${it.first.title}/${it.second.title}" }) { (t, g, rows) ->
                                SettingGroupPanel(
                                    title = "${t.title} › ${g.title}",
                                    note = "",
                                    rows = rows,
                                    keyPrefix = "${t.title}/${g.title}",
                                    expanded = expanded,
                                    onToggle = { k -> expanded = if (expanded == k) null else k },
                                    onInfillGallery = onInfillGallery,
                                )
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { copy(context, ProfileSheet.shareText(r)) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Done, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Salin setting")
                                }
                                OutlinedButton(onClick = { share(context, ProfileSheet.shareText(r)) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Share, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Bagikan")
                                }
                            }
                        }
                    }
                }
                item { CompareTable(filament, nozzle, option) }
                item { MaterialPanel(filament) }
            }
            if (filament.tips.isNotEmpty()) {
                item {
                    Panel {
                        Text("Tips material", color = Amber, style = MaterialTheme.typography.titleSmall)
                        filament.tips.forEach { Bullet(it, color = Amber) }
                    }
                }
            }
            item {
                Text(
                    filament.source.detail + " Tidak berafiliasi dengan Creality.",
                    color = TextLow,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewPanel(f: Filament) {
    val color = categoryColor(f.category)
    Panel(accent = color) {
        Text(f.category.label.uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(f.traits.polymer, color = TextHigh, style = MaterialTheme.typography.titleMedium)
        Text("Merek: ${f.brand}", color = TextMid, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(f.source.label, if (f.source == DataSource.OFFICIAL) Mint else Amber)
            Pill(
                f.status.label,
                when (f.status) {
                    SupportStatus.SUPPORTED -> Mint
                    SupportStatus.LIMITED -> Amber
                    SupportStatus.NOT_SUPPORTED -> Coral
                },
                filled = f.status != SupportStatus.SUPPORTED,
            )
            Pill(f.cfs.label, Cyan)
            if (f.traits.abrasive != Abrasive.NONE) Pill(f.traits.abrasive.label, if (f.traits.abrasive == Abrasive.HIGH) Coral else Amber)
            if (f.traits.flexible) Pill("Fleksibel", Violet)
        }
        if (f.status == SupportStatus.LIMITED) {
            Spacer(Modifier.height(8.dp))
            Text(f.statusNote, color = Amber, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NotSupportedPanel(f: Filament) {
    val t = f.traits
    Panel(accent = Coral) {
        Text("Mengapa tidak didukung", color = Coral, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(f.statusNote, color = TextHigh, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Text("Kebutuhan material vs batas ${K2Pro.NAME}", color = TextMid, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        KeyValue("Nozzle", "${t.nozzleRange.first}–${t.nozzleRange.last} °C  vs  maks ${K2Pro.MAX_NOZZLE_TEMP} °C",
            if (t.nozzleRange.first > K2Pro.MAX_NOZZLE_TEMP || t.nozzleRange.last > K2Pro.MAX_NOZZLE_TEMP) Coral else TextHigh)
        KeyValue("Bed", "${t.bedRange.first}–${t.bedRange.last} °C  vs  maks ${K2Pro.MAX_BED_TEMP} °C",
            if (t.bedRange.last > K2Pro.MAX_BED_TEMP) Coral else TextHigh)
        KeyValue("Chamber", "${t.chamberRange.first}–${t.chamberRange.last} °C  vs  maks ${K2Pro.MAX_CHAMBER_TEMP} °C",
            if (t.chamberRange.last > K2Pro.MAX_CHAMBER_TEMP) Coral else TextHigh)
        f.base?.let { b ->
            Spacer(Modifier.height(8.dp))
            Text("Nilai resmi Creality (referensi, untuk printer hotend 350 °C)", color = TextMid, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            KeyValue("Hotend / bed / chamber", "${b.nozzleTemp} / ${b.bedTemp} / ${b.chamberTemp} °C")
            KeyValue("PA / MVS / flow", "${fmt(b.pressureAdvance)} / ${fmt(b.maxVolumetricSpeed)} mm³/s / ${fmt(b.flowRatio)}")
        }
    }
}

@Composable
private fun MaterialPanel(f: Filament) {
    val t = f.traits
    val d = t.drying
    Panel {
        Text("Profil material", color = Cyan, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Rating("Kekuatan", t.strength, Mint)
        Rating("Tahan panas", t.heatResistance, Coral)
        Rating("Kemudahan cetak", t.easeOfPrint, Cyan)
        Spacer(Modifier.height(6.dp))
        KeyValue("Ketahanan", t.heatNote)
        KeyValue("Kegunaan", t.uses)
        // Material yang tidak didukung ditampilkan dengan kebutuhan aslinya; yang didukung dijepit ke batas K2 Pro.
        fun range(r: IntRange, limit: Int) =
            if (!f.printable || r.first > limit) "${r.first}–${r.last} °C" else "${r.first}–${minOf(r.last, limit)} °C"
        KeyValue("Rentang nozzle", range(t.nozzleRange, K2Pro.MAX_NOZZLE_TEMP))
        KeyValue("Rentang bed", range(t.bedRange, K2Pro.MAX_BED_TEMP))
        KeyValue("Chamber", range(t.chamberRange, K2Pro.MAX_CHAMBER_TEMP))
        KeyValue("Pengeringan", "${d.tempLabel}, ${d.hoursLabel} · ${if (d.mandatory) "WAJIB" else "disarankan"}", if (d.mandatory) Amber else TextHigh)
        if (d.note.isNotEmpty()) Text(d.note, color = TextLow, fontSize = 12.sp, modifier = Modifier.padding(start = 120.dp))
        KeyValue("Nozzle minimum", "${nozzleLabel(t.minNozzle)} mm" + (t.preferredNozzle?.let { " (disarankan ${nozzleLabel(it)} mm)" } ?: ""))
        KeyValue("Plat & adhesi", t.plate)
        KeyValue("Enklosur", t.enclosure)
        KeyValue("Support", t.supportPairing)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfiguratorPanel(
    filament: Filament,
    nozzle: Double,
    option: ResultOption,
    onNozzle: (Double) -> Unit,
    onOption: (ResultOption) -> Unit,
) {
    Panel(accent = Cyan) {
        Text("Pilih nozzle (mm)", color = TextHigh, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            K2Pro.nozzles.forEach { n ->
                val ok = n + 1e-9 >= filament.traits.minNozzle
                FilterChip(
                    selected = n == nozzle,
                    onClick = { onNozzle(n) },
                    label = { Text(nozzleLabel(n) + if (ok) "" else " ✕", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Cyan.copy(alpha = 0.22f),
                        selectedLabelColor = Cyan,
                        labelColor = if (ok) TextHigh else TextLow,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Pilih hasil cetak", color = TextHigh, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultOption.entries.forEach { o ->
                FilterChip(
                    selected = o == option,
                    onClick = { onOption(o) },
                    label = { Text(o.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Amber.copy(alpha = 0.22f), selectedLabelColor = Amber),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(option.whenToUse, color = TextMid, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BlockedPanel(r: ProfileResult.Blocked) {
    Panel(accent = Coral) {
        Text("Kombinasi tidak disarankan", color = Coral, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(r.reason, color = TextHigh, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(r.alternative, color = Amber, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SummaryPanel(r: ProfileResult.Ready) {
    val v = r.values
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("${v.option.label} · nozzle ${nozzleLabel(v.nozzle)} mm", "Ringkasan setting utama")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("${v.nozzleTemp}°", "nozzle °C", Coral, Modifier.weight(1f))
            StatTile("${v.bedTemp}°", "bed °C", Amber, Modifier.weight(1f))
            StatTile("${v.chamberTemp}°", "chamber °C", Violet, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(fmt(v.layerHeight), "layer mm", Cyan, Modifier.weight(1f))
            StatTile("${v.speeds.outerWall}", "dinding luar mm/s", Mint, Modifier.weight(1f))
            StatTile(fmt(v.maxVolumetricSpeed), "MVS mm³/s", Amber, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(if (v.spiralVase) "Vas" else "${v.walls} / ${v.infillPercent}%", "dinding / infill", Cyan, Modifier.weight(1f))
            StatTile(fmt(v.pressureAdvance), "pressure adv.", Mint, Modifier.weight(1f))
            StatTile("${fmt(v.retractLength)}", "retraksi mm", Coral, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CompareTable(filament: Filament, nozzle: Double, selected: ResultOption) {
    Panel {
        Text("Bandingkan semua opsi · nozzle ${nozzleLabel(nozzle)} mm", color = Cyan, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        val header = listOf("Opsi", "Layer", "°C", "Luar", "Dind.", "Infill", "Waktu")
        CompareRow(header, TextLow, bold = true)
        ResultOption.entries.forEach { o ->
            val cells = when (val r = ProfileEngine.compute(filament, nozzle, o, UserTemps.of(filament.id))) {
                is ProfileResult.Blocked -> listOf(o.label, "—", "—", "—", "—", "—", "—")
                is ProfileResult.Ready -> r.values.let { v ->
                    listOf(
                        o.label, fmt(v.layerHeight), "${v.nozzleTemp}", "${v.speeds.outerWall}", "${v.walls}", "${v.infillPercent}%",
                        "${ProfileEngine.estimateCubeMinutes(v).roundToInt()}m",
                    )
                }
            }
            CompareRow(cells, if (o == selected) Amber else TextHigh, highlight = o == selected)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Luar = kecepatan dinding luar (mm/s) · Dind. = jumlah dinding · Waktu = perkiraan kasar mencetak kubus uji 40 mm " +
                "(memperhitungkan MVS, akselerasi, dan waktu layer minimum) untuk membandingkan opsi, bukan estimasi slicer.",
            color = TextLow,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun CompareRow(cells: List<String>, color: androidx.compose.ui.graphics.Color, bold: Boolean = false, highlight: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) Amber.copy(alpha = 0.10f) else Graphite700.copy(alpha = 0f))
            .padding(vertical = 6.dp, horizontal = 4.dp),
    ) {
        cells.forEachIndexed { i, c ->
            Text(
                c,
                color = color,
                fontSize = 11.sp,
                fontWeight = if (bold || i == 0) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                modifier = Modifier.weight(if (i == 0) 1.9f else 1f),
                maxLines = 2,
                lineHeight = 13.sp,
            )
        }
    }
}

private fun SheetRow.matches(q: String): Boolean =
    name.contains(q, ignoreCase = true) || value.contains(q, ignoreCase = true) ||
        note.contains(q, ignoreCase = true) || desc.contains(q, ignoreCase = true)

@Composable
private fun SettingTabs(sheet: List<SheetTab>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sheet.forEachIndexed { i, t ->
            FilterChip(
                selected = i == selected,
                onClick = { onSelect(i) },
                label = { Text("${t.title} · ${t.rowCount}") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Cyan.copy(alpha = 0.2f),
                    selectedLabelColor = Cyan,
                ),
            )
        }
    }
}

@Composable
private fun SettingGroupPanel(
    title: String,
    note: String,
    rows: List<SheetRow>,
    keyPrefix: String,
    expanded: String?,
    onToggle: (String) -> Unit,
    onInfillGallery: () -> Unit,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Cyan, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("${rows.size}", color = TextLow, fontSize = 11.sp)
        }
        if (note.isNotEmpty()) Text(note, color = TextMid, fontSize = 11.sp, lineHeight = 14.sp)
        Spacer(Modifier.height(2.dp))
        rows.forEachIndexed { i, row ->
            val key = "$keyPrefix/${row.name}"
            SettingRow(
                row = row,
                expanded = expanded == key,
                last = i == rows.lastIndex,
                onToggle = { onToggle(key) },
                extra = if (row.visual is Visual.Infill) {
                    {
                        TextButton(onClick = onInfillGallery) { Text("Buka galeri semua pola infill →", color = Cyan) }
                    }
                } else null,
            )
        }
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Bagikan setting"))
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Setting K2 Pro", text))
    Toast.makeText(context, "Setting disalin", Toast.LENGTH_SHORT).show()
}
