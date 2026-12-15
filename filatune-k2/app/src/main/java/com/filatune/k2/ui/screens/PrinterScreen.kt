package com.filatune.k2.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.BuildConfig
import com.filatune.k2.backend.data.Guides
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.ui.components.Bullet
import com.filatune.k2.ui.components.KeyValue
import com.filatune.k2.ui.components.OriginLegend
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.printer.CameraPanel
import com.filatune.k2.ui.printer.FilamentSourcePanel
import com.filatune.k2.ui.printer.LivePrintPanel
import com.filatune.k2.ui.printer.PrinterLanPanel
import com.filatune.k2.ui.printer.PrinterSafetyNote
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

@Composable
fun PrinterScreen(padding: PaddingValues, printer: PrinterViewModel, filament: Filament? = null) {
    val uri = LocalUriHandler.current
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Printer ${K2Pro.NAME}", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
            Text("Sambungan LAN untuk mengirim & memantau cetakan, plus spesifikasi yang dipakai sebagai batas perhitungan", color = TextMid, style = MaterialTheme.typography.bodyMedium)
        }
        item { PrinterLanPanel(printer) }
        item { LivePrintPanel(printer) }
        item { CameraPanel(printer) }
        item { FilamentSourcePanel(printer, filament) }
        item { PrinterSafetyNote() }
        items(K2Pro.specs.groupBy { it.group }.toList()) { (group, specs) ->
            Panel {
                Text(group, color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                specs.forEach { KeyValue(it.label, it.value) }
            }
        }
        item {
            Panel {
                Text("Cara aplikasi menghitung", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                Bullet("Nilai dasar per filamen (suhu, PA, MVS, flow, kipas, retraksi) berlaku untuk nozzle 0.4 mm profil Standar.")
                Bullet("Opsi hasil mengatur tinggi layer, dinding, atap/alas, infill, kecepatan, akselerasi, suhu, dan kipas.")
                Bullet("Kecepatan setiap fitur dibatasi MVS: kecepatan ≤ MVS ÷ (tinggi layer × lebar garis). Dinding luar & permukaan atas memakai 80% MVS.")
                Bullet("Nozzle 0.2 / 0.6 / 0.8 mm: MVS dan pressure advance diturunkan dari nilai 0.4 mm dan dibatasi laju alir hotend 40 mm³/s.")
                Bullet("Semua hasil dijepit ke batas ${K2Pro.NAME}: nozzle ${K2Pro.MAX_NOZZLE_TEMP} °C, bed ${K2Pro.MAX_BED_TEMP} °C, chamber ${K2Pro.MAX_CHAMBER_TEMP} °C, ${K2Pro.MAX_SPEED} mm/s, 20.000 mm/s².")
                Spacer(Modifier.height(8.dp))
                OriginLegend()
            }
        }
        item {
            Panel(accent = Amber) {
                Text("Penting", color = Amber, style = MaterialTheme.typography.titleSmall)
                Bullet("Tabel resmi Creality diterbitkan untuk K2 Plus (seri K2 dengan sistem ekstrusi & CFS yang sama). Aplikasi menerapkannya pada K2 Pro hanya di dalam batas K2 Pro.", color = Amber)
                Bullet("Merek, warna, dan kelembapan filamen memengaruhi hasil. Gunakan nilai ini sebagai titik awal, lalu kalibrasi.", color = Amber)
                Bullet("Belum diuji di setiap kombinasi printer fisik; laporkan hasil kalibrasi Anda sebagai preset pribadi di Creality Print.", color = Amber)
            }
        }
        item {
            Panel {
                Text("Sumber data", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                Guides.sources.forEach { s ->
                    Text(
                        s.title,
                        color = SharxGreen,
                        textDecoration = TextDecoration.Underline,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 5.dp).clickable { uri.openUri(s.url) },
                    )
                }
            }
        }
        item {
            Column(Modifier.padding(top = 4.dp)) {
                Text("FilaTune K2 v${BuildConfig.VERSION_NAME}", color = TextMid, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text(
                    "Aplikasi independen. Profil, panduan, dan slicer bekerja offline; jaringan hanya dipakai untuk printer di LAN Anda. Tidak berafiliasi dengan, disponsori, atau didukung oleh Creality. Nama produk disebut hanya untuk menunjukkan kompatibilitas.",
                    color = TextLow,
                    fontSize = 11.sp,
                )
            }
        }
    }
}
