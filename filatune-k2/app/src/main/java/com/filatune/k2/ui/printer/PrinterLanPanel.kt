package com.filatune.k2.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.ui.components.KeyValue
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.WifiIcon
import com.filatune.k2.ui.screens.durationText
import com.filatune.k2.ui.screens.stateColor
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Graphite700
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrinterLanPanel(vm: PrinterViewModel) {
    val status by vm.status.collectAsState()
    Panel(accent = Cyan) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WifiIcon, contentDescription = null, tint = Cyan, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Koneksi LAN", color = Cyan, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Pill(status.state.label, stateColor(status.state))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.host,
            onValueChange = { vm.host = it },
            label = { Text("Alamat IP printer") },
            placeholder = { Text("mis. 192.168.1.50") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.connect() }),
            enabled = !status.connected && !vm.connecting,
        )
        Text("Lihat IP di layar sentuh printer: menu Pengaturan → Jaringan/Wi-Fi. Ponsel & printer harus di Wi-Fi yang sama.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text("Mode", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan.copy(alpha = 0.22f), selectedLabelColor = Cyan, labelColor = TextHigh)
            FilterChip(selected = vm.protocolChoice == null, onClick = { vm.chooseProtocol(null) }, label = { Text("Otomatis") }, colors = colors)
            PrinterProtocol.entries.forEach { p ->
                FilterChip(selected = vm.protocolChoice == p, onClick = { vm.chooseProtocol(p) }, label = { Text(p.label) }, colors = colors)
            }
        }
        Text(vm.protocolChoice?.detail ?: "Mencoba mode Creality bawaan dulu, lalu Moonraker.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        if (status.connected) {
            OutlinedButton(onClick = { vm.disconnect() }, modifier = Modifier.fillMaxWidth()) { Text("Putuskan") }
        } else {
            Button(onClick = { vm.connect() }, enabled = !vm.connecting && vm.host.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                if (vm.connecting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = TextHigh)
                    Spacer(Modifier.width(8.dp))
                    Text("Menghubungkan…")
                } else {
                    Text("Hubungkan")
                }
            }
        }
        vm.error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Coral, style = MaterialTheme.typography.bodySmall)
        }
        status.message?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = TextMid, fontSize = 12.sp)
        }
        if (status.connected) {
            Spacer(Modifier.height(10.dp))
            StatusBlock(status, vm)
        }
    }
}

@Composable
private fun StatusBlock(s: PrinterStatus, vm: PrinterViewModel) {
    var confirmStop by remember { mutableStateOf(false) }
    Column {
        s.model?.let { KeyValue("Printer", it) }
        KeyValue("Nozzle", temp(s.nozzle, s.nozzleTarget))
        KeyValue("Bed", temp(s.bed, s.bedTarget))
        if (s.fileName != null) KeyValue("File", s.fileName)
        if (s.active || s.state == PrintState.FINISHED) {
            val p = (s.progress ?: 0) / 100f
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = stateColor(s.state), trackColor = Graphite700)
            Spacer(Modifier.height(4.dp))
            val parts = buildList {
                s.progress?.let { add("$it%") }
                if (s.layer != null) add("layer ${s.layer}" + (s.totalLayers?.let { " / $it" } ?: ""))
                s.elapsedSec?.let { add("berjalan ${durationText(it.toDouble())}") }
                s.remainingSec?.let { add("sisa ${durationText(it.toDouble())}") }
            }
            Text(parts.joinToString(" · "), color = TextMid, fontSize = 12.sp)
        }
        if (s.active) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.state == PrintState.PAUSED) {
                    Button(onClick = { vm.resume() }, modifier = Modifier.weight(1f)) { Text("Lanjutkan") }
                } else {
                    OutlinedButton(onClick = { vm.pause() }, modifier = Modifier.weight(1f)) { Text("Jeda") }
                }
                Button(
                    onClick = { confirmStop = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Color(0xFF2A0505)),
                ) { Text("Hentikan") }
            }
            Text("Perintah dikirim tanpa balasan langsung; status di atas akan berubah bila printer menjalankannya.", color = TextLow, fontSize = 11.sp)
        }
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Hentikan cetak?") },
            text = { Text("Cetakan ${s.fileName ?: ""} akan dibatalkan dan tidak bisa dilanjutkan.") },
            confirmButton = {
                TextButton(onClick = { vm.stop(); confirmStop = false }) { Text("Hentikan", color = Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Batal") } },
        )
    }
}

private fun temp(now: Double?, target: Double?): String {
    if (now == null) return "—"
    val t = if (target != null && target > 0) " → ${target.toInt()} °C" else ""
    return "${"%.1f".format(java.util.Locale.US, now)} °C$t"
}

@Composable
fun PrinterSafetyNote() {
    Panel(accent = Amber) {
        Text("Keamanan koneksi", color = Amber, style = MaterialTheme.typography.titleSmall)
        Text(
            "Port LAN printer (80 / 9999 / 4408 / 7125) tidak memakai sandi atau enkripsi. Hubungkan hanya di Wi-Fi rumah/kantor yang tepercaya, " +
                "jangan buka port printer ke internet, dan selalu awasi printer saat mulai mencetak dari jarak jauh.",
            color = TextHigh,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Protokol mengikuti dokumentasi komunitas untuk firmware Creality berbasis Klipper; belum diuji pada setiap versi firmware K2 Pro.",
            color = TextMid,
            fontSize = 11.sp,
        )
    }
}
