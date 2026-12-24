package com.filatune.k2.ui.printer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import com.filatune.k2.ui.components.FillPanel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.live.FilamentLegend
import com.filatune.k2.ui.live.LiveScene
import com.filatune.k2.ui.live.toRgba
import com.filatune.k2.ui.live.toolColorHex
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.viewer.FullscreenViewer
import com.filatune.k2.ui.viewer.LiveView
import com.filatune.k2.ui.viewer.Viewer3D
import com.filatune.k2.ui.viewer.ViewerFrame
import com.filatune.k2.ui.viewer.ViewerPlaceholder
import java.util.Locale
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextOverflow

/**
 * Cetak live 3D: jalur yang sudah dicetak, layer aktif, sisa model samar, dan printhead yang
 * bergerak mengikuti posisi nozzle printer. Digambar terus-menerus mengikuti refresh rate layar.
 */
@Composable
fun LivePrintPanel(fleet: PrinterViewModel, modifier: Modifier = Modifier, fill: Boolean = false) {
    val session = fleet.liveSession
    if (session == null) {
        val body: @Composable ColumnScope.() -> Unit = {
            Text("Live print 3D", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
            Text("Tambahkan printer di daftar printer. Saat printer mencetak, jalurnya tampil di sini secara realtime.", color = TextMid, fontSize = 12.sp)
        }
        if (fill) FillPanel(modifier.testTag("live-print"), content = body) else Panel(modifier.testTag("live-print"), content = body)
        return
    }
    LivePrintPanel(session.name, session.live, session.status, remote = false, modifier = modifier, fill = fill) {
        if (fleet.printers.size > 1) LiveSelector(fleet)
    }
}

/** Pilih printer yang ditampilkan live (satu tampilan); printer yang sedang mencetak ditandai. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveSelector(fleet: PrinterViewModel) {
    Text("Tampilkan printer", color = TextMid, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh)
        fleet.printers.forEach { s ->
            key(s.id) {
                val st by s.status.collectAsState()
                val running = st.state == PrintState.PRINTING || st.state == PrintState.PAUSED
                FilterChip(
                    selected = s.id == fleet.liveSession?.id,
                    onClick = { fleet.selectLive(s.id) },
                    label = { Text(if (running) "● ${s.name}" else s.name, maxLines = 1) },
                    colors = colors,
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
fun LivePrintPanel(vm: PrinterSession, selector: @Composable () -> Unit = {}) =
    LivePrintPanel(vm.name, vm.live, vm.status, remote = false, selector = selector)

/**
 * Panel live print 3D untuk [live]. [remote] = siaran dari HP lain lewat akun (printer tidak tersambung ke HP ini,
 * G-code diambil dari riwayat yang tersinkron).
 */
@Composable
fun LivePrintPanel(
    name: String,
    live: LivePrintController,
    statusFlow: kotlinx.coroutines.flow.StateFlow<com.filatune.k2.backend.printer.PrinterStatus>,
    remote: Boolean,
    modifier: Modifier = Modifier,
    /** Tata letak desktop: mengisi tinggi [modifier] tanpa gulir (viewer memakai sisa ruang). */
    fill: Boolean = false,
    selector: @Composable () -> Unit = {},
) {
    val status by statusFlow.collectAsState()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) live.loadUri(context.contentResolver, uri)
    }
    val pick = { picker.launch(arrayOf("*/*")) }
    val printing = status.state == PrintState.PRINTING
    if (fill) {
        LiveFillPanel(name, live, status, remote, modifier, pick, selector)
        return
    }
    Panel(modifier.testTag("live-print"), accent = if (printing) SharxGreen else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (remote) "Live dari akun · $name" else "Live print 3D · $name", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (status.state) {
                PrintState.PRINTING -> Pill("● LIVE", SharxGreen, filled = true)
                PrintState.PAUSED -> Pill("Dijeda", Amber)
                PrintState.FINISHED -> Pill("Selesai", SharxGreen)
                else -> Unit
            }
        }
        Text(
            "Jalur yang sudah dicetak, layer aktif, dan printhead bergerak mengikuti printer secara realtime. Putar 360° seperti pratinjau.",
            color = TextMid,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        selector()
        when (val src = live.source) {
            LiveSource.Idle -> {
                Notice(
                    if (remote) "Printer ini sedang tidak mencetak."
                    else if (!status.connected) "Sambungkan printer di atas. Saat printer mencetak, jalurnya tampil di sini."
                    else "Belum ada cetakan berjalan. Kirim G-code dari tab Slicer, atau muat file G-code untuk dipantau.",
                )
                OutlinedButton(onClick = pick, modifier = Modifier.fillMaxWidth()) { Text("Muat file G-code…") }
            }
            is LiveSource.Loading -> {
                Text("${src.stage} ${(src.progress * 100).toInt()}%", color = TextHigh, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { src.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = SharxGreen,
                    trackColor = Navy900,
                )
                Text(src.name, color = TextLow, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
            is LiveSource.Missing -> {
                Notice(
                    if (remote) "Printer sedang mencetak ${src.name}, tetapi file itu tidak ada di riwayat akun " +
                        "(tidak dikirim dari FilaTune atau belum tersinkron). Muat file yang sama dari penyimpanan HP ini."
                    else "Printer sedang mencetak ${src.name}, tetapi file itu tidak dikirim dari aplikasi ini. " +
                        "Firmware bawaan K2 tidak menyediakan unduhan G-code, jadi muat file yang sama dari penyimpanan HP.",
                    Amber,
                )
                Button(onClick = pick, modifier = Modifier.fillMaxWidth()) { Text("Muat file G-code…") }
            }
            is LiveSource.Failed -> {
                Notice("${src.name}: ${src.message}", Amber)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { live.retry() }, modifier = Modifier.weight(1f)) { Text("Coba lagi") }
                    Button(onClick = pick, modifier = Modifier.weight(1f)) { Text("Muat file…") }
                }
            }
            is LiveSource.Ready -> {
                LiveViewer(live, src.scene, printing)
                TextButton(onClick = pick) { Text("Ganti file G-code…", fontSize = 12.sp) }
            }
        }
    }
}

/** Live print versi desktop: judul + tombol ringkas di satu baris, viewer mengisi sisa tinggi panel. */
@Composable
private fun LiveFillPanel(
    name: String,
    live: LivePrintController,
    status: com.filatune.k2.backend.printer.PrinterStatus,
    remote: Boolean,
    modifier: Modifier,
    pick: () -> Unit,
    selector: @Composable () -> Unit,
) {
    val printing = status.state == PrintState.PRINTING
    FillPanel(modifier.testTag("live-print"), accent = if (printing) SharxGreen else null) {
        val src = live.source
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (remote) "Live dari akun · $name" else "Live print 3D · $name", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (status.state) {
                PrintState.PRINTING -> Pill("● LIVE", SharxGreen, filled = true)
                PrintState.PAUSED -> Pill("Dijeda", Amber)
                PrintState.FINISHED -> Pill("Selesai", SharxGreen)
                else -> Unit
            }
            if (src is LiveSource.Ready) {
                MiniToggle("Sisa model", live.ghost) { live.ghost = it }
                MiniToggle("Ikuti layer", live.followLayer) { live.followLayer = it }
                TextButton(onClick = pick, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Ganti file", fontSize = 12.sp) }
            }
        }
        selector()
        when (src) {
            LiveSource.Idle -> FillCenter {
                Notice(
                    if (remote) "Printer ini sedang tidak mencetak."
                    else if (!status.connected) "Sambungkan printer di kolom kanan. Saat printer mencetak, jalurnya tampil di sini."
                    else "Belum ada cetakan berjalan. Kirim G-code dari tab Slicer, atau muat file G-code untuk dipantau.",
                )
                OutlinedButton(onClick = pick) { Text("Muat file G-code…") }
            }
            is LiveSource.Loading -> FillCenter {
                Text("${src.stage} ${(src.progress * 100).toInt()}%", color = TextHigh, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { src.progress }, modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy900)
                Text(src.name, color = TextLow, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
            is LiveSource.Missing -> FillCenter {
                Notice("Printer sedang mencetak ${src.name}, tetapi file itu tidak ada di HP ini. Muat file yang sama dari penyimpanan HP.", Amber)
                Button(onClick = pick) { Text("Muat file G-code…") }
            }
            is LiveSource.Failed -> FillCenter {
                Notice("${src.name}: ${src.message}", Amber)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { live.retry() }) { Text("Coba lagi") }
                    Button(onClick = pick) { Text("Muat file…") }
                }
            }
            is LiveSource.Ready -> {
                Spacer(Modifier.height(4.dp))
                LiveViewer(live, src.scene, printing, box = Modifier.fillMaxWidth().weight(1f), fill = true)
            }
        }
    }
}

@Composable
private fun ColumnScope.FillCenter(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

@Composable
private fun MiniToggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = on,
        onClick = { onChange(!on) },
        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextMid),
        modifier = Modifier.padding(start = 4.dp).height(28.dp),
    )
}

@Composable
private fun LiveViewer(
    live: LivePrintController,
    scene: LiveScene,
    printing: Boolean,
    box: Modifier = Modifier.fillMaxWidth().height(340.dp),
    fill: Boolean = false,
) {
    val viewer = live.viewer
    val colors = remember(scene) { scene.timeline.toolColorHex(null) }
    val rgba = remember(colors) { colors?.toRgba() }
    val frame = {
        // Membaca readout: status berubah (mis. selesai/jeda) → gambar ulang walau tidak beranimasi.
        live.readout
        ViewerFrame(
            camera = viewer.camera,
            interacting = viewer.interacting,
            live = LiveView(
                scene.geometry, scene.playhead, ghost = live.ghost, followLayer = live.followLayer, animate = printing,
                toolColors = rgba?.takeIf { live.byTool },
            ),
        )
    }
    val description = "Cetak live 3D ${scene.name}: jalur tercetak dan printhead mengikuti printer, bisa diputar 360 derajat"
    if (viewer.fullscreen) {
        ViewerPlaceholder(box) { viewer.fullscreen = false }
        FullscreenViewer(viewer, "Live · ${scene.name}", frame, description) { LiveControls(live, scene, colors, compact = true) }
    } else {
        Viewer3D(viewer, frame, box, description, onFullscreen = { viewer.fullscreen = true })
    }
    if (fill) {
        // Desktop: satu baris status di bawah viewer (sakelar ada di baris judul).
        live.readout?.let { r ->
            val parts = buildList {
                if (r.layer != null) add("Layer ${r.layer}${r.totalLayers?.let { " / $it" } ?: ""}")
                r.progress?.let { add("$it%") }
                add(r.state.label)
                if (r.x != null && r.y != null) add("X ${f1(r.x)} Y ${f1(r.y)} Z ${r.z?.let { f2(it) } ?: "–"}")
            }
            Text(parts.joinToString(" · "), color = TextHigh, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        LiveFilaments(live, scene, colors, Modifier.padding(top = 2.dp))
        return
    }
    Spacer(Modifier.height(6.dp))
    LiveControls(live, scene, colors, compact = false)
}

/** Filamen yang sedang dicetak (warna dari header G-code) + pilihan warna jalur. */
@Composable
private fun LiveFilaments(live: LivePrintController, scene: LiveScene, colors: List<String>?, modifier: Modifier = Modifier) {
    colors ?: return
    // readout berubah ±1×/detik: cukup untuk memperbarui filamen aktif.
    live.readout
    val tl = scene.timeline
    val active = tl.toolOf(tl.moveAt(scene.playhead.sample(System.nanoTime())))
    FilamentLegend(tl, colors, active, live.byTool, { live.byTool = it }, modifier)
}

@Composable
private fun LiveControls(live: LivePrintController, scene: LiveScene, colors: List<String>?, compact: Boolean) {
    val r = live.readout
    if (r != null) {
        val parts = buildList {
            if (r.layer != null) add("Layer ${r.layer}${r.totalLayers?.let { " / $it" } ?: ""}")
            r.progress?.let { add("$it%") }
            add(r.state.label)
        }
        Text(parts.joinToString(" · "), color = TextHigh, fontSize = 13.sp)
        if (r.x != null && r.y != null) {
            val pos = "X ${f1(r.x)}  Y ${f1(r.y)}  Z ${r.z?.let { f2(it) } ?: "–"}" + (r.speed?.let { " · ${it.toInt()} mm/s" } ?: "")
            Text(pos, color = TextMid, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        val sync = when {
            r.matchMm != null -> "Sinkron ke posisi nozzle (selisih ${f1(r.matchMm)} mm) · laju ${f2(r.rate)}×"
            r.state == PrintState.PRINTING -> "Posisi diperkirakan dari layer/persen printer · laju ${f2(r.rate)}×"
            else -> null
        }
        if (sync != null) Text(sync, color = TextLow, fontSize = 11.sp)
    }
    LiveFilaments(live, scene, colors, Modifier.padding(top = 4.dp))
    if (!compact) Spacer(Modifier.height(4.dp))
    SwitchRow("Sisa model", "Bagian yang belum dicetak tampil samar", live.ghost) { live.ghost = it }
    SwitchRow("Ikuti layer", "Kamera naik mengikuti layer yang sedang dicetak", live.followLayer) { live.followLayer = it }
}

@Composable
private fun Notice(text: String, color: androidx.compose.ui.graphics.Color = TextMid) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Navy900)
            .padding(12.dp),
    ) {
        Text(text, color = color, fontSize = 12.sp)
    }
}

private fun f1(v: Double) = "%.1f".format(Locale.US, v)
private fun f2(v: Double) = "%.2f".format(Locale.US, v)
