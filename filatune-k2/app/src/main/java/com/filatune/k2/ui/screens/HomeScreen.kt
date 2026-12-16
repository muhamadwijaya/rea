package com.filatune.k2.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.fmt
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.ui.components.SharxLogo
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.SectionTitle
import com.filatune.k2.ui.visual.SettingVisual
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.ui.components.StatTile
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.theme.categoryColor

@Composable
fun HomeScreen(
    padding: PaddingValues,
    onFilament: (String) -> Unit,
    onCategory: (FilamentCategory) -> Unit,
    onGuide: (String) -> Unit,
) {
    val printable = FilamentCatalog.all.count { it.printable }
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { com.filatune.k2.ui.account.AccountCard() }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SharxLogo(Modifier.fillMaxWidth(0.86f).testTag("sharx-logo"))
                Spacer(Modifier.height(10.dp))
                Text("FilaTune K2", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
                Text("Setting filamen profesional untuk ${K2Pro.NAME}", style = MaterialTheme.typography.bodyMedium, color = TextMid)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("$printable", "filamen siap cetak", Mint, Modifier.weight(1f))
                StatTile("${ResultOption.entries.size}", "opsi hasil", SharxGreen, Modifier.weight(1f))
                StatTile("${K2Pro.nozzles.size}", "ukuran nozzle", Amber, Modifier.weight(1f))
            }
        }
        item { SectionTitle("Akses cepat", "Filamen yang paling sering dipakai") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(FilamentCatalog.quickPicks.mapNotNull { FilamentCatalog.byId(it) }) { f ->
                    val b = f.base!!
                    val color = categoryColor(f.category)
                    Surface(
                        Modifier.width(150.dp).clickable { onFilament(f.id) },
                        shape = RoundedCornerShape(14.dp),
                        color = Navy800,
                        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(f.category.short, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(f.name, color = TextHigh, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Spacer(Modifier.height(6.dp))
                            Text("${b.nozzleTemp} °C · bed ${b.bedTemp} °C", color = TextMid, fontSize = 12.sp)
                            Text("MVS ${fmt(b.maxVolumetricSpeed)} mm³/s", color = TextMid, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Kategori material", "Ketuk untuk melihat daftar filamen") }
        val categories = FilamentCategory.entries.map { c -> c to FilamentCatalog.all.count { it.category == c } }
        items(categories.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (c, count) ->
                    val color = categoryColor(c)
                    Surface(
                        Modifier.weight(1f).clickable { onCategory(c) },
                        shape = RoundedCornerShape(14.dp),
                        color = Navy800,
                        border = BorderStroke(1.dp, Navy700),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.short, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("$count filamen", color = TextLow, fontSize = 11.sp)
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item { SectionTitle("Opsi hasil cetak", "Tersedia untuk setiap filamen & nozzle") }
        items(ResultOption.entries) { o ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.label, color = TextHigh, style = MaterialTheme.typography.titleSmall)
                        Text(o.tagline, color = TextMid, fontSize = 12.sp)
                    }
                    Text("${fmt(o.layerByNozzle.getValue(0.4))} mm", color = SharxGreen, fontWeight = FontWeight.Bold)
                }
            }
        }
        item { SectionTitle("Pola infill", "Animasi semua pola infill seperti di Creality Print") }
        item {
            Panel(accent = SharxGreen, modifier = Modifier.clickable { onGuide(INFILL_ID) }) {
                SettingVisual(Visual.Infill(InfillPattern.GYROID, 20), "Animasi pola infill Gyroid", height = 140.dp)
                Spacer(Modifier.height(8.dp))
                Text("Buka Galeri Pola Infill →", color = SharxGreen, fontWeight = FontWeight.SemiBold)
            }
        }
        item { SectionTitle("Batas mesin ${K2Pro.NAME}", "Semua profil dijepit ke batas ini") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${K2Pro.MAX_NOZZLE_TEMP}°", "nozzle °C", Coral, Modifier.weight(1f))
                StatTile("${K2Pro.MAX_BED_TEMP}°", "bed °C", Amber, Modifier.weight(1f))
                StatTile("${K2Pro.MAX_CHAMBER_TEMP}°", "chamber °C", Violet, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${K2Pro.MAX_SPEED}", "mm/s maks", SharxGreen, Modifier.weight(1f))
                StatTile("20k", "mm/s² akselerasi", Mint, Modifier.weight(1f))
                StatTile("${fmt(K2Pro.HOTEND_MAX_FLOW)}", "mm³/s hotend", Amber, Modifier.weight(1f))
            }
        }
        item {
            Panel(accent = Amber) {
                Text("Mulai dari sini", color = Amber, fontWeight = FontWeight.Bold)
                Text(
                    "Filamen baru? Ikuti Alur Kalibrasi sebelum mencetak part penting. Nilai di aplikasi adalah titik awal terbaik, bukan pengganti kalibrasi.",
                    color = TextHigh,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text("Buka Alur Kalibrasi →", color = SharxGreen, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onGuide("calibration") })
            }
        }
        item {
            Text(
                "Aplikasi independen, tidak berafiliasi dengan Creality. \"K2 Pro\", \"CFS\", \"Hyper\", dan \"Creality Print\" disebut hanya untuk menunjukkan kompatibilitas.",
                color = TextLow,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
