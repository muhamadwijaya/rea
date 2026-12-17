package com.filatune.k2.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.data.Guides
import com.filatune.k2.ui.components.Bullet
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.SectionTitle
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

const val DRYING_ID = "drying"

@Composable
fun GuidesScreen(padding: PaddingValues, onGuide: (String) -> Unit) {
    val entries = listOf(
        Triple(INFILL_ID, "Galeri Pola Infill", "Animasi ${com.filatune.k2.backend.model.InfillPattern.entries.size} pola infill & kepadatan"),
        Triple(DRYING_ID, "Tabel Pengeringan Filamen", "Suhu & durasi untuk setiap material"),
    ) +
        Guides.all.map { Triple(it.id, it.title, it.subtitle) } +
        Triple(DIAGNOSTICS_ID, "Laporan masalah", "Catatan macet, ANR, crash & halaman web berhenti · bagikan ke pengembang")
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Panduan", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
            Text("Kalibrasi, troubleshooting, dan praktik terbaik ${com.filatune.k2.backend.model.K2Pro.NAME}", color = TextMid, style = MaterialTheme.typography.bodyMedium)
        }
        items(entries, key = { it.first }) { (id, title, subtitle) ->
            Surface(
                Modifier.fillMaxWidth().clickable { onGuide(id) },
                shape = RoundedCornerShape(14.dp),
                color = Navy800,
                border = BorderStroke(1.dp, Navy700),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = TextHigh, fontWeight = FontWeight.SemiBold)
                        Text(subtitle, color = TextMid, fontSize = 12.sp)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SharxGreen)
                }
            }
        }
        printerReferenceItems()
    }
}

@Composable
internal fun DetailHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali") }
        Text(title, style = MaterialTheme.typography.titleLarge, color = TextHigh, maxLines = 1)
    }
}

@Composable
fun GuideDetailScreen(padding: PaddingValues, id: String, onBack: () -> Unit) {
    if (id == DRYING_ID) return DryingScreen(padding, onBack)
    if (id == INFILL_ID) return InfillGalleryScreen(padding, onBack)
    if (id == DIAGNOSTICS_ID) return DiagnosticsScreen(padding, onBack)
    val guide = Guides.byId(id) ?: return
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        DetailHeader(guide.title, onBack)
        LazyColumn(
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text(guide.subtitle, color = TextMid, style = MaterialTheme.typography.bodyMedium) }
            items(guide.sections) { section ->
                Panel {
                    Text(section.heading, color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    section.items.forEachIndexed { i, item -> Bullet(item, if (section.numbered) i + 1 else null) }
                    if (section.note.isNotEmpty()) Text(section.note, color = TextLow, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun DryingScreen(padding: PaddingValues, onBack: () -> Unit) {
    // Satu baris per polimer (filamen dengan polimer & pengeringan yang sama digabung).
    val rows = FilamentCatalog.all.filter { it.printable }
        .groupBy { it.traits.polymer to it.traits.drying }
        .map { (key, list) -> Triple(key.first, key.second, list.map { it.name }) }
        .sortedWith(compareBy({ !it.second.mandatory }, { it.second.tempMin }))
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        DetailHeader("Tabel Pengeringan", onBack)
        LazyColumn(
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Panel(accent = Amber) {
                    Text("Prinsip dasar: makin kering filamen, makin baik hasilnya.", color = TextHigh, fontWeight = FontWeight.SemiBold)
                    Bullet("Filamen lembap menghasilkan gelembung, stringing, lubang, permukaan kasar, beda warna, dan part lebih lemah.", color = Amber)
                    Bullet("Material \"disarankan\": keringkan bila kelembapan ruangan > 50%. Material \"WAJIB\": selalu keringkan dan jaga kering selama mencetak.", color = Amber)
                    Bullet("Jangan melebihi ketahanan panas spool: spool bisa melengkung atau meleleh.", color = Amber)
                    Bullet("Selama mencetak: dry box biasa, pengering berpemanas, atau CFS.", color = Amber)
                }
            }
            items(rows) { (polymer, d, names) ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(polymer, color = TextHigh, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Pill(if (d.mandatory) "WAJIB" else "Disarankan", if (d.mandatory) Amber else Mint, filled = d.mandatory)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row {
                        Text(d.tempLabel, color = SharxGreen, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Spacer(Modifier.width(16.dp))
                        Text(d.hoursLabel, color = SharxGreen, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    if (d.note.isNotEmpty()) Text(d.note, color = TextMid, fontSize = 12.sp)
                    Text(names.joinToString(), color = TextLow, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item { SectionTitle("Sumber", "Tabel pengeringan Creality Wiki; material lain dari rentang umum produsen.") }
        }
    }
}
