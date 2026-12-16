package com.filatune.k2.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.diag.Diagnostics
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.StopRed
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

const val DIAGNOSTICS_ID = "diagnostics"

/** Daftar laporan masalah (macet, ANR, crash, halaman web berhenti) yang bisa dibagikan ke pengembang. */
@Composable
fun DiagnosticsScreen(padding: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val reports = remember(version) { Diagnostics.reports() }
    var open by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        DetailHeader("Laporan masalah", onBack)
        LazyColumn(
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "Catatan saat aplikasi macet, tidak menanggapi (ANR), crash, atau halaman web berhenti. Tersimpan hanya di ponsel ini " +
                        "(maks. 12 laporan terbaru) dan tidak dikirim ke mana pun kecuali Anda membagikannya.",
                    color = TextMid,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { share(context, Diagnostics.shareText(reports)) },
                        enabled = reports.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = SharxGreen, contentColor = Navy900),
                        modifier = Modifier.testTag("diag-share"),
                    ) { Text("Bagikan semua") }
                    OutlinedButton(
                        onClick = { Diagnostics.clear(); version++ },
                        enabled = reports.isNotEmpty(),
                        modifier = Modifier.testTag("diag-clear"),
                    ) { Text("Hapus semua", color = if (reports.isNotEmpty()) StopRed else TextLow) }
                }
            }
            if (reports.isEmpty()) {
                item { Panel { Text("Belum ada laporan. Bagus!", color = TextMid) } }
            }
            items(reports, key = { it.file.name }) { r ->
                val expanded = open == r.file.name
                Panel(Modifier.clickable { open = if (expanded) null else r.file.name }.testTag("diag-${r.kind.name.lowercase()}")) {
                    Text(r.kind.label, color = if (r.kind == Diagnostics.Kind.STALL) Amber else StopRed, fontWeight = FontWeight.SemiBold)
                    Text(Diagnostics.stamp(r.time), color = TextLow, fontSize = 12.sp)
                    if (expanded) {
                        Text(
                            r.text(),
                            color = TextHigh,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            modifier = Modifier.padding(top = 6.dp).heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                        )
                        TextButton(onClick = { share(context, Diagnostics.shareText(listOf(r))) }) { Text("Bagikan laporan ini", color = SharxGreen) }
                    } else {
                        Text("Ketuk untuk melihat detail", color = TextMid, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Pemberitahuan sekali setelah aplikasi sebelumnya berhenti tidak normal (ANR / crash / ditutup sistem). */
@Composable
fun ProblemNotice(onOpenReports: () -> Unit) {
    val report by Diagnostics.unseen.collectAsState()
    val r = report ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { Diagnostics.markSeen() },
        title = { Text("Aplikasi sempat berhenti") },
        text = {
            Text(
                "${r.kind.label} pada ${Diagnostics.stamp(r.time)}. Detailnya tersimpan di Panduan → Laporan masalah. " +
                    "Bagikan laporan ini agar penyebabnya bisa diperbaiki.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                Diagnostics.markSeen()
                share(context, Diagnostics.shareText(listOf(r)))
            }) { Text("Bagikan", color = SharxGreen) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { Diagnostics.markSeen(); onOpenReports() }) { Text("Lihat") }
                TextButton(onClick = { Diagnostics.markSeen() }) { Text("Tutup") }
            }
        },
    )
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Laporan masalah FilaTune K2")
        .putExtra(Intent.EXTRA_TEXT, text)
    try {
        context.startActivity(Intent.createChooser(send, "Bagikan laporan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Tidak ada aplikasi untuk berbagi teks", Toast.LENGTH_LONG).show()
    }
}
