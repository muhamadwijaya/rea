package com.filatune.k2.ui.history

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.history.HistoryEntry
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.nozzleLabel
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.ui.components.Bullet
import com.filatune.k2.ui.components.KeyValue
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.StatTile
import com.filatune.k2.ui.components.StopButton
import com.filatune.k2.ui.components.StopTextButton
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.printer.Transfer
import com.filatune.k2.ui.printer.busy
import com.filatune.k2.ui.screens.durationText
import com.filatune.k2.ui.slicer.LoadedModel
import com.filatune.k2.ui.slicer.SlicerViewModel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.MeshPlacement
import com.filatune.k2.ui.viewer.Viewer3D
import com.filatune.k2.ui.viewer.ViewerController
import com.filatune.k2.ui.viewer.ViewerFrame
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val dateFormat get() = SimpleDateFormat("d MMM yyyy · HH:mm", Locale("id", "ID"))

/** Pesan simpan/hapus dari [HistoryViewModel] ditampilkan sekali sebagai toast (di layar mana pun yang aktif). */
@Composable
internal fun HistoryMessages(history: HistoryViewModel) {
    val context = LocalContext.current
    val msg = history.message
    LaunchedEffect(msg) {
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            history.message = null
        }
    }
}

// ---------------------------------------------------------------- Daftar

@Composable
fun HistoryScreen(padding: PaddingValues, history: HistoryViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    HistoryMessages(history)
    var confirm by remember { mutableStateOf<HistoryEntry?>(null) }
    val entries = history.entries
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali") }
                Column(Modifier.weight(1f)) {
                    Text("Riwayat cetak", style = MaterialTheme.typography.titleLarge, color = TextHigh)
                    Text(
                        if (entries.isEmpty()) "Belum ada model tersimpan" else "${entries.size} model · ketuk untuk melihat & menerapkan ulang",
                        color = TextMid,
                        fontSize = 12.sp,
                    )
                }
                IconButton(onClick = { history.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang riwayat") }
            }
        }
        if (!history.loaded) {
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SharxGreen) }
            }
        } else if (entries.isEmpty()) {
            item {
                Panel(accent = SharxGreen) {
                    Text("Riwayat masih kosong", color = TextHigh, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Setiap model yang dicetak lewat Slicer → Kirim ke K2 Pro otomatis tersimpan di sini beserta semua parameternya " +
                            "(filamen, nozzle, mode, suhu, infill, permukaan, support, skala, orientasi). Anda juga bisa menekan " +
                            "\"Simpan model & parameter ke riwayat\" setelah slicing tanpa mencetak.",
                        color = TextMid,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        items(entries, key = { it.id }) { e ->
            HistoryRow(e, onOpen = { onOpen(e.id) }, onDelete = { confirm = e })
        }
    }
    confirm?.let { e ->
        DeleteDialog(e, onDismiss = { confirm = null }) {
            history.delete(e.id)
            confirm = null
        }
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, onOpen: () -> Unit, onDelete: () -> Unit) {
    val s = e.summary
    Panel(Modifier.clickable(onClick = onOpen).semantics { contentDescription = "Riwayat ${e.modelName}" }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(e, Modifier.size(96.dp, 72.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.modelName, color = TextHigh, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dateFormat.format(Date(e.createdAt)), color = TextLow, fontSize = 11.sp)
                Text("${s.filamentName} · ${s.quality}", color = TextMid, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${durationText(s.printSeconds)} · ${"%.0f".format(Locale.US, s.grams)} g · ${s.layers} layer · ${s.infill}",
                    color = TextMid,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Pill(if (e.printed) "Dicetak" else "Disimpan", if (e.printed) SharxGreen else Violet)
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Hapus ${e.modelName}", tint = Coral) }
        }
    }
}

@Composable
private fun Thumbnail(e: HistoryEntry, modifier: Modifier) {
    val img by produceState<ImageBitmap?>(null, e.id) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(e.thumbFile.path)?.asImageBitmap() }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Navy900), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text("3D", color = TextLow, fontSize = 12.sp)
    }
}

@Composable
private fun DeleteDialog(e: HistoryEntry, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hapus dari riwayat?") },
        text = {
            Text(
                "${e.modelName} (${dateFormat.format(Date(e.createdAt))}) beserta model 3D, parameter, gambar, dan G-code tersimpannya " +
                    "akan dihapus dari ponsel. File yang sudah ada di printer tidak ikut terhapus.",
                color = TextHigh,
            )
        },
        confirmButton = { StopButton("Hapus", onClick = onConfirm, icon = Icons.Filled.Delete) },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Batal") } },
    )
}

// ---------------------------------------------------------------- Detail

private sealed interface MeshLoad {
    data object Loading : MeshLoad
    class Ready(val model: LoadedModel) : MeshLoad
    class Failed(val message: String) : MeshLoad
}

@Composable
fun HistoryDetailScreen(
    padding: PaddingValues,
    id: String,
    history: HistoryViewModel,
    slicer: SlicerViewModel,
    printer: PrinterViewModel,
    onBack: () -> Unit,
    onApplied: () -> Unit,
    onPrinting: () -> Unit = {},
) {
    HistoryMessages(history)
    val e = history.entry(id)
    if (e == null) {
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding() + 8.dp, start = 16.dp, end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali") }
                Text("Riwayat cetak", style = MaterialTheme.typography.titleLarge, color = TextHigh)
            }
            if (history.loaded) Text("Entri riwayat ini sudah dihapus.", color = TextMid)
            else CircularProgressIndicator(color = SharxGreen)
        }
        return
    }
    val load by produceState<MeshLoad>(MeshLoad.Loading, e.id) {
        value = try {
            val mesh = history.loadMesh(e)
            MeshLoad.Ready(withContext(Dispatchers.Default) { LoadedModel(mesh, e.modelName, Geometry.mesh(mesh)) })
        } catch (c: CancellationException) {
            throw c
        } catch (x: Exception) {
            MeshLoad.Failed("Model tersimpan tidak bisa dibaca: ${x.message ?: x.javaClass.simpleName}")
        } catch (x: OutOfMemoryError) {
            MeshLoad.Failed("Memori ponsel tidak cukup untuk membuka model ini.")
        }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmPrint by remember { mutableStateOf(false) }
    val p = e.params
    val s = e.summary
    val transfer = printer.transfer

    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali") }
                Column(Modifier.weight(1f)) {
                    Text(e.modelName, style = MaterialTheme.typography.titleLarge, color = TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dateFormat.format(Date(e.createdAt)) + if (e.printed) " · dicetak" else " · disimpan", color = TextMid, fontSize = 12.sp)
                }
            }
        }
        item {
            when (val l = load) {
                MeshLoad.Loading -> Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)).background(Navy900), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SharxGreen)
                }
                is MeshLoad.Failed -> Panel(accent = Amber) { Text(l.message, color = Amber) }
                is MeshLoad.Ready -> HistoryViewer(l.model, p)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(durationText(s.printSeconds), "Waktu cetak", SharxGreen, Modifier.weight(1f))
                StatTile("${"%.0f".format(Locale.US, s.grams)} g", "Filamen", Amber, Modifier.weight(1f))
                StatTile("${s.layers}", "Layer", Violet, Modifier.weight(1f))
            }
        }
        item { ParamsPanel(p, s.layerHeight, s.infill, e) }
        item {
            Panel(accent = SharxGreen) {
                Text("Gunakan lagi", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                val ready = load as? MeshLoad.Ready
                Button(
                    onClick = {
                        val m = ready?.model ?: return@Button
                        slicer.applyHistory(m.mesh, m.source, p)
                        onApplied()
                    },
                    enabled = ready != null,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("Terapkan parameter & buka di Slicer", fontWeight = FontWeight.Bold) }
                Text(
                    "Model dimuat ke Slicer dengan semua parameter di atas (termasuk suhu kustom, skala, dan orientasi). " +
                        "Anda bisa mengubah lalu slice ulang.",
                    color = TextLow,
                    fontSize = 11.sp,
                )
                if (e.gcodeFile.isFile) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { confirmPrint = true }, enabled = !transfer.busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Cetak ulang G-code tersimpan")
                    }
                    Text("G-code ${e.gcodeName} · ${e.gcodeFile.length() / 1024} KB", color = TextLow, fontSize = 11.sp)
                }
                TransferLine(transfer)
                Spacer(Modifier.height(8.dp))
                StopButton("Hapus dari riwayat", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Filled.Delete)
            }
        }
    }
    if (confirmDelete) {
        DeleteDialog(e, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            history.delete(e.id)
            onBack()
        }
    }
    if (confirmPrint) {
        ReprintDialog(e, printer, onDismiss = { confirmPrint = false }) {
            confirmPrint = false
            printer.send(e.gcodeFile, e.gcodeName, print = true, filament = FilamentCatalog.byId(p.filamentId), onStarted = { history.markPrinted(e.id); onPrinting() })
        }
    }
}

@Composable
private fun HistoryViewer(m: LoadedModel, p: SliceParams) {
    val viewer = remember(m) { ViewerController() }
    val b = remember(m, p.orientation) { m.mesh.orientedBounds(p.orientation) }
    val scale = p.scalePercent / 100
    val placement = remember(m, p) { MeshPlacement.of(m.mesh.bounds, b, p.orientation, scale) }
    LaunchedEffect(m) {
        val cx = K2Pro.BUILD_X / 2f; val cy = K2Pro.BUILD_Y / 2f
        val hx = (b.sizeX * scale / 2).toFloat(); val hy = (b.sizeY * scale / 2).toFloat()
        viewer.frame(m, cx - hx, cy - hy, 0f, cx + hx, cy + hy, (b.sizeZ * scale).toFloat())
    }
    val frame = { ViewerFrame(camera = viewer.camera, mesh = m.geometry, placement = placement, showOverhang = false, interacting = viewer.interacting) }
    Viewer3D(viewer, frame, Modifier.fillMaxWidth().height(260.dp), "Model tersimpan di plat K2 Pro, bisa diputar 360 derajat")
}

@Composable
private fun ParamsPanel(p: SliceParams, layerHeight: Double, infill: String, e: HistoryEntry) {
    val s = e.summary
    Panel {
        Text("Parameter tersimpan", color = TextHigh, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        KeyValue("Filament", s.filamentName)
        KeyValue("Nozzle", "${nozzleLabel(p.nozzle)} mm")
        KeyValue("Quality mode", p.option.label)
        KeyValue("Layer height", "${"%.2f".format(Locale.US, layerHeight)} mm")
        KeyValue("Sparse infill", infill)
        KeyValue("Top / bottom surface", "${p.surface.top.label} / ${p.surface.bottom.label}")
        KeyValue("Internal solid infill", p.surface.internal.label)
        KeyValue("Ironing", p.surface.ironing?.let { "${it.label} · ${p.surface.ironingPattern.label}" } ?: "Profil")
        KeyValue("Wall loops", p.tune.walls?.toString() ?: "Profil")
        KeyValue("Top / bottom shell", "${p.tune.topLayers ?: "Profil"} / ${p.tune.bottomLayers ?: "Profil"}")
        KeyValue("Print speed", "${p.tune.speedPercent}%")
        KeyValue("Support", if (p.support.type == SupportType.OFF) p.support.type.label else "${p.support.type.label} · ${p.support.style.label} · ${p.support.thresholdAngle}°")
        KeyValue("Brim", p.brim.label)
        val t = p.temps
        KeyValue(
            "Suhu kustom",
            if (t.isEmpty) "Preset filamen"
            else listOfNotNull(t.nozzle?.let { "nozzle $it°C" }, t.bed?.let { "bed $it°C" }, t.chamber?.let { "chamber $it°C" }).joinToString(" · ").ifEmpty { "Layer pertama saja" },
        )
        KeyValue("Scale", "${"%.0f".format(Locale.US, p.scalePercent)}%")
        KeyValue(
            "Orientation",
            if (p.orientation.isNone) "Asli" else "X ${p.orientation.x.toInt()}° · Y ${p.orientation.y.toInt()}° · Z ${p.orientation.z.toInt()}°",
        )
        KeyValue("Ukuran", "${"%.1f".format(Locale.US, s.sizeX)} × ${"%.1f".format(Locale.US, s.sizeY)} × ${"%.1f".format(Locale.US, s.sizeZ)} mm")
    }
}

@Composable
private fun TransferLine(transfer: Transfer) {
    when (transfer) {
        is Transfer.Preparing -> {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Violet, trackColor = Navy700)
            Text(transfer.message, color = TextMid, fontSize = 12.sp)
        }
        is Transfer.Uploading -> {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { transfer.progress }, modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy700)
            Text("Mengunggah ${transfer.name}…", color = TextMid, fontSize = 12.sp)
        }
        is Transfer.Starting -> {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Amber, trackColor = Navy700)
            Text("Memulai cetak ${transfer.name}…", color = TextMid, fontSize = 12.sp)
        }
        is Transfer.Finished -> {
            Spacer(Modifier.height(6.dp))
            Text(transfer.message, color = if (transfer.ok) Mint else Amber, fontSize = 12.sp)
        }
        Transfer.Idle -> Unit
    }
}

@Composable
private fun ReprintDialog(e: HistoryEntry, printer: PrinterViewModel, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val status by printer.status.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cetak ulang?") },
        text = {
            Column {
                if (!printer.hostValid) {
                    Text("Alamat IP printer belum diisi. Buka tab Printer dan hubungkan dulu.", color = TextHigh)
                    return@Column
                }
                Text(
                    if (status.connected) "Printer ${printer.link?.host} · ${status.state.label}" else "Printer ${printer.host} (akan disambungkan)",
                    color = if (status.connected) Mint else TextMid,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(e.gcodeName, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Bullet("Plat bersih dan tidak ada sisa cetakan.")
                Bullet("Filamen ${e.summary.filamentName} dimuat di CFS atau spool holder.")
                Bullet("Nozzle terpasang ${nozzleLabel(e.params.nozzle)} mm.")
                Text("G-code yang sama persis dengan cetakan sebelumnya dikirim ulang; isi CFS dibaca ulang sebelum mulai.", color = TextLow, fontSize = 11.sp)
            }
        },
        confirmButton = { if (printer.hostValid) Button(onClick = onConfirm) { Text("Unggah & cetak") } },
        dismissButton = { StopTextButton("Batal", onClick = onDismiss) },
    )
}
