package com.filatune.k2.ui.screens

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import com.filatune.k2.ui.printer.CameraSettingsPanel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.filatune.k2.ui.components.AdaptiveList
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.printer.CameraGridPanel
import com.filatune.k2.ui.printer.FilamentSourcePanel
import com.filatune.k2.ui.printer.LivePrintPanel
import com.filatune.k2.ui.printer.PrinterEditDialog
import com.filatune.k2.ui.printer.PrinterLanPanel
import com.filatune.k2.ui.printer.PrinterListPanel
import com.filatune.k2.ui.printer.PrinterMessages
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

@Composable
fun PrinterScreen(
    padding: PaddingValues,
    printer: PrinterViewModel,
    filament: Filament? = null,
    calibration: String? = null,
    onOpenCalibration: () -> Unit = {},
) {
    PrinterMessages(printer)
    // null = dialog tertutup; "" = tambah printer; id = ubah printer itu.
    var editing by remember { mutableStateOf<String?>(null) }
    val wide = com.filatune.k2.ui.components.LocalWide.current
    val settings: com.filatune.k2.ui.components.AdaptiveListScope.() -> Unit = {
        item {
            Text("Printer", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
            Text("Daftar printer di LAN, status & kontrol, live print 3D, kamera, dan sumber filamen", color = TextMid, style = MaterialTheme.typography.bodyMedium)
        }
        item { PrinterListPanel(printer, onEdit = { editing = it ?: "" }) }
        printer.active?.let { s ->
            item(key = "lan-${s.id}") { PrinterLanPanel(s, onEdit = { editing = s.id }) }
        }
        if (!wide) {
            item { LivePrintPanel(printer) }
            item { com.filatune.k2.ui.account.CloudLivePanel() }
            item { CameraGridPanel(printer) }
        } else {
            item { com.filatune.k2.ui.account.CloudLivePanel() }
            item { CameraSettingsPanel(printer) }
        }
        printer.active?.let { s ->
            item(key = "source-${s.id}") { FilamentSourcePanel(s, filament) }
        }
        item { CalibrationPanel(calibration, onOpenCalibration) }
        item {
            Text(
                "Keamanan koneksi, spesifikasi ${K2Pro.NAME}, dan sumber data ada di tab Panduan.",
                color = TextLow,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    val top = padding.calculateTopPadding() + 12.dp
    val bottom = padding.calculateBottomPadding()
    if (!wide) {
        AdaptiveList(Modifier, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top, bottom = bottom + 24.dp), spacing = 10.dp, content = settings)
    } else {
        // Desktop (HP miring): kiri satu bingkai tanpa gulir (live print 3D di atas, kamera di bawah),
        // kanan daftar printer & pengaturan yang digulir.
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(0.58f).fillMaxHeight().padding(start = 16.dp, end = 6.dp, top = top, bottom = bottom + 12.dp).testTag("printer-stage"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LivePrintPanel(printer, Modifier.weight(0.58f), fill = true)
                CameraGridPanel(printer, Modifier.weight(0.42f), fill = true)
            }
            AdaptiveList(
                Modifier.weight(0.42f),
                contentPadding = PaddingValues(start = 6.dp, end = 16.dp, top = top, bottom = bottom + 24.dp),
                spacing = 10.dp,
                content = settings,
            )
        }
    }
    editing?.let { id ->
        PrinterEditDialog(printer, editId = id.ifEmpty { null }, onDismiss = { editing = null })
    }
}

/** Kalibrasi opsional ala Creality Print (dibuka hanya bila ingin mengkalibrasi). */
@Composable
private fun CalibrationPanel(summary: String?, onOpen: () -> Unit) {
    Panel(Modifier.testTag("calibration-entry"), accent = Amber) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Build, contentDescription = null, tint = Amber, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kalibrasi (opsional)", color = Amber, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            "Temperature tower, flow rate, pressure advance, retraksi, dan kecepatan volumetrik maksimum seperti di Creality Print. " +
                "Hasilnya dipakai slicer untuk filamen yang sama.",
            color = TextMid,
            fontSize = 12.sp,
        )
        if (summary != null) Text("Hasil kalibrasi dipakai: $summary", color = Mint, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Build, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Buka kalibrasi")
        }
    }
}
