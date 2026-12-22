package com.filatune.k2.ui.printer

import androidx.compose.foundation.layout.fillMaxHeight
import com.filatune.k2.ui.components.FillPanel
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.R
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.PrinterStore
import com.filatune.k2.backend.printer.SavedPrinter
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.StopButton
import com.filatune.k2.ui.components.StopTextButton
import com.filatune.k2.ui.components.VideoCamIcon
import com.filatune.k2.ui.screens.stateColor
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pesan simpan/hapus printer ditampilkan sekali sebagai toast. */
@Composable
fun PrinterMessages(vm: PrinterViewModel) {
    val context = LocalContext.current
    val msg = vm.message
    LaunchedEffect(msg) {
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            vm.message = null
        }
    }
}

// ---------------------------------------------------------------- Daftar printer

/**
 * Daftar printer sebagai kartu yang bisa digeser ke samping (seperti kartu pola). Ketuk kartu: printer itu
 * dipilih dan muncul pilihan Edit / Hapus. Kartu terakhir menambah printer baru.
 */
@Composable
fun PrinterListPanel(vm: PrinterViewModel, onEdit: (String?) -> Unit) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<PrinterSession?>(null) }
    Panel(Modifier.testTag("printer-list"), accent = SharxGreen) {
        Text("Daftar printer", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Text(
            if (vm.printers.isEmpty()) "Tambahkan printer dengan nama, alamat IP, dan foto (opsional)."
            else "${vm.printers.size} printer · ketuk kartu untuk memilih, mengubah, atau menghapus",
            color = TextMid,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(vm.printers, key = { it.id }) { s ->
                Box {
                    PrinterCard(vm, s, selected = s.id == vm.active?.id) {
                        vm.select(s.id)
                        menuFor = s.id
                    }
                    DropdownMenu(expanded = menuFor == s.id, onDismissRequest = { menuFor = null }) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = { menuFor = null; onEdit(s.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("Hapus", color = Coral) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = Coral) },
                            onClick = { menuFor = null; confirmDelete = s },
                        )
                    }
                }
            }
            item(key = "add") { AddPrinterCard { onEdit(null) } }
        }
    }
    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Hapus ${s.name}?") },
            text = {
                Text(
                    "${s.name} (${s.host}) dihapus dari daftar beserta foto, pengaturan kamera, dan cache live-nya. " +
                        "File dan cetakan di printer tidak terpengaruh.",
                    color = TextHigh,
                )
            },
            confirmButton = { StopButton("Hapus", onClick = { vm.deletePrinter(s.id); confirmDelete = null }, icon = Icons.Filled.Delete) },
            dismissButton = { OutlinedButton(onClick = { confirmDelete = null }) { Text("Batal") } },
        )
    }
}

private val CARD_W = 104.dp

@Composable
private fun PrinterCard(vm: PrinterViewModel, s: PrinterSession, selected: Boolean, onClick: () -> Unit) {
    val status by s.status.collectAsState()
    Column(
        Modifier
            .width(CARD_W)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) SharxGreen.copy(alpha = 0.16f) else Navy800)
            .border(if (selected) 2.dp else 1.dp, if (selected) SharxGreen else Navy600, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.selected = selected
                contentDescription = "Printer ${s.name}"
            }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            PrinterPhoto(vm, s.saved, Modifier.size(CARD_W - 12.dp))
            // Titik status sambungan di pojok foto.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (status.connected) stateColor(status.state) else TextLow),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            s.name,
            color = if (selected) SharxGreen else TextHigh,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(s.host, color = TextLow, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                status.connected -> status.state.label
                s.connecting -> "Menyambung…"
                else -> "Offline"
            },
            color = if (status.connected) stateColor(status.state) else TextLow,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AddPrinterCard(onClick: () -> Unit) {
    Column(
        Modifier
            .width(CARD_W)
            .clip(RoundedCornerShape(12.dp))
            .background(Navy800)
            .border(1.dp, Navy600, RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Tambah printer", onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(CARD_W - 12.dp).clip(RoundedCornerShape(8.dp)).background(Navy950), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = SharxGreen, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text("Tambah printer", color = SharxGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text("nama · IP · foto", color = TextLow, fontSize = 10.sp)
    }
}

/** Foto printer (diperkecil saat disimpan), atau ikon printer bila belum ada foto. */
@Composable
fun PrinterPhoto(vm: PrinterViewModel, p: SavedPrinter, modifier: Modifier) {
    val file = vm.photoFile(p)
    PhotoBox(file, modifier)
}

@Composable
private fun PhotoBox(file: File?, modifier: Modifier, placeholderSize: Dp = 44.dp) {
    val img by produceState<ImageBitmap?>(null, file?.path) {
        value = file?.let { f -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() } }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Navy950), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) {
            Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Image(
                painterResource(R.drawable.ic_printer_k2),
                contentDescription = null,
                colorFilter = ColorFilter.tint(TextMid),
                modifier = Modifier.size(placeholderSize),
            )
        }
    }
}

/** Isian form tambah ([editId] null) atau ubah printer. Validasi & simpan lewat [submit]. */
@Stable
class PrinterEditor(private val vm: PrinterViewModel, val editId: String?) {
    val existing: SavedPrinter? = vm.session(editId)?.saved
    var name by mutableStateOf(
        existing?.name ?: if (vm.printers.isEmpty()) PrinterStore.DEFAULT_NAME else "${PrinterStore.DEFAULT_NAME} ${vm.printers.size + 1}",
    )
    var host by mutableStateOf(existing?.host.orEmpty())
    var protocol by mutableStateOf(existing?.protocol)
    var photo by mutableStateOf<PhotoChange>(PhotoChange.Keep)
    var error by mutableStateOf<String?>(null)
        private set

    val title: String get() = if (existing == null) "Tambah printer" else "Ubah ${existing.name}"

    fun clearError() {
        error = null
    }

    /** true = data valid dan sedang disimpan (form boleh ditutup); false = [error] berisi alasannya. */
    fun submit(): Boolean {
        val e = vm.validate(editId, name, host)
        if (e != null) {
            error = e
            return false
        }
        vm.savePrinter(editId, name, host, protocol, photo) { id -> vm.select(id) }
        return true
    }
}

@Composable
fun rememberPrinterEditor(vm: PrinterViewModel, editId: String?): PrinterEditor = remember(vm, editId) { PrinterEditor(vm, editId) }

/** Tambah ([editId] null) atau ubah printer: nama, alamat IP, mode, dan foto. */
@Composable
fun PrinterEditDialog(vm: PrinterViewModel, editId: String?, onDismiss: () -> Unit) {
    val editor = rememberPrinterEditor(vm, editId)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(editor.title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { PrinterEditFields(vm, editor) } },
        confirmButton = {
            Button(onClick = { if (editor.submit()) onDismiss() }, enabled = !vm.savingPrinter) { Text("Simpan") }
        },
        dismissButton = { StopTextButton("Batal", onClick = onDismiss) },
    )
}

/** Isi form printer (foto, nama, alamat IP, mode). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrinterEditFields(vm: PrinterViewModel, editor: PrinterEditor) {
    val existing = editor.existing
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editor.photo = PhotoChange.New(uri)
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val current = editor.photo
            when {
                current is PhotoChange.New -> UriPhoto(current, Modifier.size(84.dp))
                current == PhotoChange.Remove || existing?.photo == null -> PhotoBox(null, Modifier.size(84.dp), 36.dp)
                else -> PrinterPhoto(vm, existing, Modifier.size(84.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(if (existing?.photo != null || current is PhotoChange.New) "Ganti foto" else "Lampirkan foto")
                }
                if (current is PhotoChange.New || (existing?.photo != null && current != PhotoChange.Remove)) {
                    TextButton(onClick = { editor.photo = PhotoChange.Remove }) { Text("Hapus foto", color = Coral) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = editor.name,
            onValueChange = { editor.name = it; editor.clearError() },
            label = { Text("Nama printer") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("printer-name"),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = editor.host,
            onValueChange = { editor.host = it; editor.clearError() },
            label = { Text("Alamat IP printer") },
            placeholder = { Text("mis. 192.168.1.50") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().testTag("printer-host"),
        )
        Text("Lihat IP di layar printer: Pengaturan → Jaringan/Wi-Fi. Ponsel & printer harus di Wi-Fi yang sama.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text("Mode", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh)
            FilterChip(selected = editor.protocol == null, onClick = { editor.protocol = null }, label = { Text("Otomatis") }, colors = colors)
            PrinterProtocol.entries.forEach { p ->
                FilterChip(selected = editor.protocol == p, onClick = { editor.protocol = p }, label = { Text(p.label) }, colors = colors)
            }
        }
        editor.error?.let { Text(it, color = Coral, fontSize = 12.sp) }
    }
}

@Composable
private fun UriPhoto(p: PhotoChange.New, modifier: Modifier) {
    val context = LocalContext.current
    val img by produceState<ImageBitmap?>(null, p.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(p.uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 256) sample *= 2
                context.contentResolver.openInputStream(p.uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Navy950), contentAlignment = Alignment.Center) {
        img?.let { Image(it, contentDescription = "Foto printer baru", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

// ---------------------------------------------------------------- Grid kamera

/**
 * Kamera beberapa printer sekaligus: 1, 2, 3, atau 4 kotak. Printer tiap kotak dipilih sendiri; tata letak
 * dan pilihan tersimpan. Pengaturan kamera lengkap untuk printer yang dipilih di daftar ada di bawah grid.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraGridPanel(vm: PrinterViewModel, modifier: Modifier = Modifier, fill: Boolean = false) {
    if (fill) {
        CameraGridFill(vm, modifier)
        return
    }
    var settings by remember { mutableStateOf(false) }
    Panel(Modifier.testTag("camera-grid"), accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(VideoCamIcon, contentDescription = null, tint = SharxGreen, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kamera printer", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        if (vm.printers.isEmpty()) {
            Text("Tambahkan printer di daftar di atas untuk melihat kameranya.", color = TextMid, fontSize = 12.sp)
            return@Panel
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tampilan", color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh)
            (1..PrinterStore.MAX_CAMERAS).forEach { n ->
                FilterChip(
                    selected = vm.cameraLayout == n,
                    onClick = { vm.chooseCameraLayout(n) },
                    label = { Text("$n") },
                    colors = colors,
                    modifier = Modifier.padding(end = 6.dp).semantics { contentDescription = "Tampilan $n kamera" },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        val slot: @Composable (Int, Modifier) -> Unit = { i, m -> CameraSlot(vm, i, m, compact = vm.cameraLayout > 1) }
        when (vm.cameraLayout) {
            1 -> slot(0, Modifier.fillMaxWidth())
            2 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                slot(0, Modifier.fillMaxWidth())
                slot(1, Modifier.fillMaxWidth())
            }
            3 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                slot(0, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slot(1, Modifier.weight(1f))
                    slot(2, Modifier.weight(1f))
                }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slot(0, Modifier.weight(1f))
                    slot(1, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slot(2, Modifier.weight(1f))
                    slot(3, Modifier.weight(1f))
                }
            }
        }
        val active = vm.active
        if (active != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { settings = !settings }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (settings) "Tutup pengaturan kamera ${active.name}" else "Pengaturan kamera ${active.name}…", color = SharxGreen, fontSize = 12.sp)
            }
            if (settings) {
                key(active.id) {
                    val status by active.status.collectAsState()
                    CameraControls(
                        cam = active.camera,
                        host = active.link?.host ?: active.host,
                        light = status.light.takeIf { status.connected },
                        onLight = { active.setLight(it) },
                    )
                }
            }
        }
    }
}

/** Kamera versi desktop: kotak kamera 16:9 mengisi sisa tinggi panel; pengaturan kamera ada di kolom kanan. */
@Composable
private fun CameraGridFill(vm: PrinterViewModel, modifier: Modifier) {
    FillPanel(modifier.testTag("camera-grid"), accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(VideoCamIcon, contentDescription = null, tint = SharxGreen, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Kamera printer", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
            if (vm.printers.isNotEmpty()) {
                val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh)
                (1..PrinterStore.MAX_CAMERAS).forEach { n ->
                    FilterChip(
                        selected = vm.cameraLayout == n,
                        onClick = { vm.chooseCameraLayout(n) },
                        label = { Text("$n", fontSize = 12.sp) },
                        colors = colors,
                        modifier = Modifier.padding(start = 4.dp).height(30.dp).semantics { contentDescription = "Tampilan $n kamera" },
                    )
                }
            }
        }
        if (vm.printers.isEmpty()) {
            Text("Tambahkan printer di daftar printer untuk melihat kameranya.", color = TextMid, fontSize = 12.sp)
            return@FillPanel
        }
        Spacer(Modifier.height(4.dp))
        val n = vm.cameraLayout
        val tile: @Composable (Int, Modifier) -> Unit = { i, m -> CameraTile(vm, i, m, compact = n > 1) }
        val grid = Modifier.fillMaxWidth().weight(1f)
        when (n) {
            1 -> tile(0, grid)
            2, 3 -> Row(grid, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(n) { tile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
            else -> Column(grid, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0..1) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tile(2 * r, Modifier.weight(1f).fillMaxHeight())
                    tile(2 * r + 1, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/** Satu kotak kamera desktop: video 16:9 sebesar mungkin di ruangnya, pemilih printer melayang di sudut. */
@Composable
private fun CameraTile(vm: PrinterViewModel, index: Int, modifier: Modifier, compact: Boolean) {
    val s = vm.session(vm.cameraSlots.getOrNull(index))
    var menu by remember { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (s == null) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Navy950), contentAlignment = Alignment.Center) {
                Text("Kotak kosong", color = TextLow, fontSize = 12.sp)
            }
        } else {
            key(s.id) {
                CameraView(s.camera, s.link?.host ?: s.host, Modifier.testTag("camera-slot-$index"), title = s.name, compact = compact)
            }
        }
        Box(Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(8.dp)).background(Navy950.copy(alpha = 0.7f))) {
            TextButton(onClick = { menu = true }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(30.dp)) {
                Text("${index + 1} · ${s?.name ?: "Pilih printer"} ▾", color = if (s != null) TextHigh else TextLow, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                vm.printers.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, onClick = { menu = false; vm.setCameraSlot(index, p.id) })
                }
                DropdownMenuItem(text = { Text("Kosongkan", color = TextMid) }, onClick = { menu = false; vm.setCameraSlot(index, null) })
            }
        }
        if (s != null) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { CameraStatePill(s.camera) }
    }
}

/** Pengaturan kamera printer aktif (kolom kanan tata letak desktop). */
@Composable
fun CameraSettingsPanel(vm: PrinterViewModel) {
    val active = vm.active ?: return
    Panel(Modifier.testTag("camera-settings")) {
        Text("Pengaturan kamera · ${active.name}", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        key(active.id) {
            val status by active.status.collectAsState()
            CameraControls(
                cam = active.camera,
                host = active.link?.host ?: active.host,
                light = status.light.takeIf { status.connected },
                onLight = { active.setLight(it) },
            )
        }
    }
}

@Composable
private fun CameraSlot(vm: PrinterViewModel, index: Int, modifier: Modifier, compact: Boolean) {
    val id = vm.cameraSlots.getOrNull(index)
    val s = vm.session(id)
    var menu by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { menu = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(
                        "${index + 1} · ${s?.name ?: "Pilih printer"} ▾",
                        color = if (s != null) TextHigh else TextLow,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    vm.printers.forEach { p ->
                        DropdownMenuItem(text = { Text(p.name) }, onClick = { menu = false; vm.setCameraSlot(index, p.id) })
                    }
                    DropdownMenuItem(text = { Text("Kosongkan", color = TextMid) }, onClick = { menu = false; vm.setCameraSlot(index, null) })
                }
            }
            if (s != null) CameraStatePill(s.camera)
        }
        if (s == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(12.dp)).background(Navy950), contentAlignment = Alignment.Center) {
                Text("Kotak kosong", color = TextLow, fontSize = 12.sp)
            }
        } else {
            key(s.id) {
                CameraView(s.camera, s.link?.host ?: s.host, Modifier.fillMaxWidth().testTag("camera-slot-$index"), title = s.name, compact = compact)
            }
        }
    }
}

// ---------------------------------------------------------------- Kirim ke beberapa printer

/**
 * Pilih printer tujuan (bisa lebih dari satu), lihat status & sumber filamen tiap printer, lalu unggah & cetak.
 * Pilihan terakhir tersimpan. [checklist] = daftar periksa sebelum mencetak.
 */
@Composable
fun PrintTargetsDialog(
    vm: PrinterViewModel,
    title: String,
    fileName: String,
    filament: Filament?,
    onDismiss: () -> Unit,
    onOpenPrinter: () -> Unit,
    onSend: (ids: Set<String>, print: Boolean) -> Unit,
    allowUploadOnly: Boolean = true,
    /** G-code multi-warna: alat → slot CFS (kosong = satu warna). */
    tools: List<com.filatune.k2.backend.slicer.ToolSpec> = emptyList(),
    /** Warna filamen pilihan untuk cetak satu warna ("#RRGGBB", null = bebas). */
    color: String? = null,
    checklist: @Composable () -> Unit = {},
) {
    var chosen by remember { mutableStateOf(vm.defaultTargets().filter { id -> vm.printers.any { it.id == id } }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (vm.printers.isEmpty()) {
                    Text("Belum ada printer di daftar. Buka tab Printer, tambahkan nama & alamat IP printer, lalu hubungkan.", color = TextHigh)
                    return@Column
                }
                Text(fileName, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Text("Pilih printer (bisa lebih dari satu)", color = TextMid, fontSize = 12.sp)
                vm.printers.forEach { s ->
                    key(s.id) {
                        TargetRow(vm, s, filament, tools, color, checked = s.id in chosen) { on ->
                            chosen = if (on) chosen + s.id else chosen - s.id
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                checklist()
                Text("Isi CFS tiap printer dibaca ulang tepat sebelum mulai; printer tanpa slot yang cocok tidak dimulai.", color = TextLow, fontSize = 11.sp)
            }
        },
        confirmButton = {
            if (vm.printers.isEmpty()) {
                Button(onClick = onOpenPrinter) { Text("Buka tab Printer") }
            } else {
                Button(onClick = { onSend(chosen, true); onDismiss() }, enabled = chosen.isNotEmpty()) {
                    Text(if (chosen.size > 1) "Unggah & cetak (${chosen.size})" else "Unggah & cetak")
                }
            }
        },
        dismissButton = {
            Row {
                if (allowUploadOnly && vm.printers.isNotEmpty()) {
                    TextButton(onClick = { onSend(chosen, false); onDismiss() }, enabled = chosen.isNotEmpty()) { Text("Unggah saja") }
                }
                StopTextButton("Batal", onClick = onDismiss)
            }
        },
    )
}

@Composable
private fun TargetRow(
    vm: PrinterViewModel,
    s: PrinterSession,
    filament: Filament?,
    tools: List<com.filatune.k2.backend.slicer.ToolSpec>,
    color: String?,
    checked: Boolean,
    onCheck: (Boolean) -> Unit,
) {
    val status by s.status.collectAsState()
    @Suppress("UNUSED_VARIABLE") val cfs by s.cfs.collectAsState() // rekomposisi saat isi CFS berubah
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (checked) SharxGreen.copy(alpha = 0.10f) else Navy800)
            .border(BorderStroke(1.dp, if (checked) SharxGreen else Navy700), RoundedCornerShape(10.dp))
            .clickable { onCheck(!checked) }
            .semantics(mergeDescendants = true) { contentDescription = "Cetak di ${s.name}"; selected = checked }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrinterPhoto(vm, s.saved, Modifier.size(44.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (status.connected) "${s.host} · ${status.state.label}" else "${s.host} · akan disambungkan",
                color = if (status.connected) stateColor(status.state) else TextMid,
                fontSize = 11.sp,
            )
            if (status.active) Text("Sedang mencetak: mulai cetak akan ditolak printer.", color = Amber, fontSize = 11.sp)
            if (checked) {
                PlanLine(s.plan(filament, tools, color), filament, pending = tools.size < 2 && !status.connected && s.source == FilamentSource.Auto)
            }
        }
        Checkbox(checked = checked, onCheckedChange = onCheck, colors = CheckboxDefaults.colors(checkedColor = SharxGreen))
    }
}

/** Progres pengiriman ke setiap printer yang sedang/baru dikirimi. */
@Composable
fun TransferSummary(vm: PrinterViewModel) {
    vm.printers.forEach { s ->
        val t = s.transfer
        if (t != Transfer.Idle) {
            key(s.id) {
                Spacer(Modifier.height(6.dp))
                Text(s.name, color = TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                when (t) {
                    is Transfer.Preparing -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Violet, trackColor = Navy700)
                        Text(t.message, color = TextMid, fontSize = 12.sp)
                    }
                    is Transfer.Uploading -> {
                        LinearProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy700)
                        Text("Mengunggah ${t.name}… ${(t.progress * 100).toInt()}%", color = TextMid, fontSize = 12.sp)
                    }
                    is Transfer.Starting -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Amber, trackColor = Navy700)
                        Text("Memulai cetak ${t.name}… menunggu konfirmasi printer", color = TextMid, fontSize = 12.sp)
                    }
                    is Transfer.Finished -> Text(t.message, color = if (t.ok) Mint else Amber, fontSize = 12.sp)
                    Transfer.Idle -> Unit
                }
            }
        }
    }
}

/** Ringkasan printer tujuan untuk teks di bawah tombol kirim. */
@Composable
fun TargetsLine(vm: PrinterViewModel) {
    val ids = vm.defaultTargets()
    val names = vm.printers.filter { it.id in ids }.map { it.name }
    Text(
        when {
            vm.printers.isEmpty() -> "Belum ada printer (tab Printer → Tambah printer)."
            names.isEmpty() -> "Pilih printer saat menekan Kirim."
            else -> "Tujuan terakhir: ${names.joinToString()}"
        },
        color = TextMid,
        fontSize = 12.sp,
    )
}
