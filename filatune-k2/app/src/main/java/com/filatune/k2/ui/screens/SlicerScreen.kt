package com.filatune.k2.ui.screens

import com.filatune.k2.backend.printer.FilamentColors
import com.filatune.k2.ui.components.LocalMotionPaused
import androidx.compose.runtime.CompositionLocalProvider
import com.filatune.k2.ui.components.loopPhase
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.fmt
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.nozzleLabel
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.slicer.Axis
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.ui.components.Bullet
import com.filatune.k2.ui.components.KeyValue
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.StopTextButton
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.SectionTitle
import com.filatune.k2.ui.components.StatTile
import com.filatune.k2.ui.history.HistoryMessages
import com.filatune.k2.ui.history.HistoryViewModel
import com.filatune.k2.ui.printer.FilamentSourcePicker
import com.filatune.k2.ui.printer.PlanLine
import com.filatune.k2.ui.printer.PrintTargetsDialog
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.printer.TargetsLine
import com.filatune.k2.ui.printer.TransferSummary
import com.filatune.k2.ui.history.HistoryStrip
import com.filatune.k2.ui.slicer.FilamentColorPicker
import com.filatune.k2.ui.slicer.LayerView2D
import com.filatune.k2.ui.components.PauseIcon
import com.filatune.k2.ui.components.PlayIcon
import com.filatune.k2.ui.live.FilamentLegend
import com.filatune.k2.ui.live.toRgba
import com.filatune.k2.ui.live.toolColorHex
import com.filatune.k2.ui.live.LiveScene
import com.filatune.k2.ui.live.PrintSimulation
import com.filatune.k2.ui.slicer.PreviewMode
import com.filatune.k2.ui.viewer.LiveView
import com.filatune.k2.ui.slicer.LoadedModel
import com.filatune.k2.ui.slicer.ModelLoadProgress
import com.filatune.k2.ui.slicer.ModelLoadStage
import com.filatune.k2.ui.slicer.SliceJob
import com.filatune.k2.ui.slicer.SliceProgressCard
import com.filatune.k2.ui.slicer.SupportPanel
import com.filatune.k2.ui.slicer.BrimSection
import com.filatune.k2.ui.slicer.ColorMappingSection
import com.filatune.k2.ui.slicer.InfillSection
import com.filatune.k2.ui.slicer.SurfaceSection
import com.filatune.k2.ui.slicer.SpeedSection
import com.filatune.k2.ui.slicer.TuneSection
import com.filatune.k2.ui.slicer.PlateSection
import com.filatune.k2.ui.slicer.PaintSection
import com.filatune.k2.ui.slicer.SupportEditSection
import com.filatune.k2.ui.slicer.FlexiSection
import com.filatune.k2.ui.slicer.EditStatus
import com.filatune.k2.ui.viewer.Picking
import com.filatune.k2.ui.slicer.SlicerViewModel
import com.filatune.k2.ui.slicer.featureColor
import com.filatune.k2.ui.viewer.FullscreenViewer
import com.filatune.k2.ui.viewer.Viewer3D
import com.filatune.k2.ui.viewer.ViewerColors
import com.filatune.k2.ui.viewer.ViewerFrame
import com.filatune.k2.ui.viewer.ViewerPlaceholder
import com.filatune.k2.ui.settings.TemperatureEditor
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.theme.categoryColor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@Composable
fun SlicerScreen(
    padding: PaddingValues,
    vm: SlicerViewModel,
    printer: PrinterViewModel,
    history: HistoryViewModel,
    onOpenPrinter: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenHistoryEntry: (String) -> Unit = {},
    onEditDesign: ((String, java.io.File) -> Unit)? = null,
) {
    val context = LocalContext.current
    val onEdit: (() -> Unit)? = onEditDesign?.let { go -> { vm.exportForDesign(go) } }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.loadFile(uri) }
    val combineFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.loadFile(uri, combine = true) }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveTo(uri) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    var pickFilament by remember { mutableStateOf(false) }
    var sendDialog by remember { mutableStateOf(false) }
    val profile = vm.profile
    val job = vm.job

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm, vm.model) { vm.onScreenShown() }
    // Isi CFS printer aktif → saran slot warna model & warna alat di G-code.
    val activePrinter = printer.active
    LaunchedEffect(activePrinter) {
        if (activePrinter == null) vm.updateCfs(null) else activePrinter.cfs.collect { vm.updateCfs(it) }
    }
    HistoryMessages(history)
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp && config.screenWidthDp >= 560
    // Selama slicing animasi hiasan dihentikan agar UI & build 3D tetap mulus.
    CompositionLocalProvider(LocalMotionPaused provides (job is SliceJob.Running)) {
    if (wide) {
        SlicerWide(
            padding, vm, printer, history, profile,
            onOpen = { openFile.launch(arrayOf("*/*")) },
            onCombine = { combineFile.launch(arrayOf("*/*")) },
            onPickFilament = { pickFilament = true },
            onSave = { r -> saveFile.launch(r.fileName) },
            onSend = { sendDialog = true },
            onOpenHistory = onOpenHistory,
            onOpenHistoryEntry = onOpenHistoryEntry,
            onEdit = onEdit,
        )
    } else
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Slicer K2 Pro", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
            Text(
                "Ubah model 3D menjadi G-code langsung di ponsel, memakai profil filamen, nozzle, dan mode kualitas dari aplikasi ini.",
                color = TextMid,
                style = MaterialTheme.typography.bodyMedium,
            )
            val cal = vm.calibration
            if (!cal.isEmpty) {
                Text("Hasil kalibrasi dipakai: ${cal.summary} (kalibrasi ada di tab Printer)", color = Mint, fontSize = 12.sp)
            }
        }
        item { ModelPanel(vm, onOpen = { openFile.launch(arrayOf("*/*")) }, onCombine = { combineFile.launch(arrayOf("*/*")) }, onEdit = onEdit) }
        item { ProfilePanel(vm, profile, onPickFilament = { pickFilament = true }) }
        item { OptionsPanel(vm, profile) }
        (profile as? ProfileResult.Ready)?.values?.let { tuned ->
            item(key = "opt-infill") { InfillSection(vm, tuned) }
            item(key = "opt-surface") { SurfaceSection(vm, tuned) }
            item(key = "opt-tune") {
                val base = (vm.baseProfile as? ProfileResult.Ready)?.values ?: tuned
                TuneSection(vm, base, tuned)
            }
            item(key = "opt-speed") {
                val base = (vm.baseProfile as? ProfileResult.Ready)?.values ?: tuned
                SpeedSection(vm, base, tuned)
            }
        }
        item { SliceControls(vm, profile) }
        val done = job as? SliceJob.Done
        if (done != null) {
            val stale = done.key != vm.key
            item(key = "result") {
                ResultPanel(done.result, stale) {
                    vm.startPrintPreview()
                    // Gulir ke panel pratinjau (setelah hasil & catatan slicing).
                    val warnings = done.result.warnings.size
                    scope.launch { listState.animateScrollToItem(previewIndex(profile is ProfileResult.Ready, warnings)) }
                }
            }
            if (done.result.warnings.isNotEmpty()) {
                item { SectionTitle("Catatan slicing", "${done.result.warnings.size} hal") }
                items(done.result.warnings) { w -> WarningRow(w) }
            }
            item(key = "preview") { PreviewPanel(vm, done) }
            if (vm.flexi.enabled) item(key = "flexi-motion") { com.filatune.k2.ui.slicer.FlexiMotionCard(vm) }
            item(key = "actions") {
                ActionsFor(done, vm, printer, history, onSave = { saveFile.launch(done.result.fileName) }, onSend = { sendDialog = true }, onOpenHistory = onOpenHistory)
            }
        }
        // Riwayat cetak di bawah hasil slice: kartu geser ke samping dengan gambar 3D model.
        item(key = "history") { HistoryStrip(history, onOpen = onOpenHistoryEntry, onAll = onOpenHistory) }
        item { LimitsPanel() }
    }
    }

    vm.archiveChoices?.let { choices ->
        AlertDialog(
            onDismissRequest = { vm.chooseArchiveEntry(null) },
            title = { Text("Pilih model dari arsip") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(choices.size) { i ->
                        val c = choices[i]
                        TextButton(onClick = { vm.chooseArchiveEntry(c) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (c.size >= 0) "${c.name}  ·  ${fileSize(c.size)}" else c.name, color = TextHigh, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { vm.chooseArchiveEntry(null) }) { Text("Batal") } },
        )
    }
    if (pickFilament) {
        FilamentPicker(current = vm.filamentId, onDismiss = { pickFilament = false }) {
            vm.filamentId = it
            pickFilament = false
        }
    }
    val done = job as? SliceJob.Done
    if (sendDialog && done != null) {
        PrintTargetsDialog(
            vm = printer,
            title = "Kirim ke printer",
            fileName = done.result.fileName,
            filament = vm.filament,
            tools = done.result.tools,
            color = vm.filamentColor,
            onDismiss = { sendDialog = false },
            onOpenPrinter = { sendDialog = false; onOpenPrinter() },
            onSend = { ids, print ->
                // Data riwayat diambil saat tombol ditekan; disimpan sekali begitu printer pertama mulai mencetak,
                // lalu pindah ke tab Printer (live print).
                val draft = if (print) vm.historyDraft(done) else null
                val once = java.util.concurrent.atomic.AtomicBoolean(false)
                printer.sendTo(ids, done.result.gcode, done.result.fileName, print, vm.filament, done.result.tools, vm.filamentColor, onStarted = if (!print) null else { _ ->
                    if (once.compareAndSet(false, true)) {
                        draft?.let { history.save(it, printed = true) }
                        onOpenPrinter()
                    }
                })
            },
            checklist = {
                Text("Sebelum mencetak, pastikan:", color = TextHigh, fontSize = 13.sp)
                Bullet("Plat bersih, terpasang rata, dan tidak ada sisa cetakan.")
                val tools = done.result.tools
                if (tools.size > 1) {
                    Bullet("Filamen untuk ${tools.joinToString { "${it.slot} (${it.color})" }} sudah dimuat di CFS dan tidak kusut.")
                    Bullet("Prime tower di plat tidak terhalang; cetak multi-warna hanya lewat CFS, bukan spool holder.")
                } else {
                    val color = vm.filamentColor?.let { " warna ${FilamentColors.name(it)}" } ?: ""
                    Bullet("Filamen ${vm.filament.name}$color sudah dimuat di CFS atau spool holder dan tidak kusut.")
                }
                Bullet("Nozzle terpasang ${nozzleLabel(vm.nozzle)} mm sesuai profil.")
                Bullet("Area printer aman dan Anda bisa memantau layer pertama.")
            },
        )
    }
}

/** Indeks item "preview" di daftar slicer (harus mengikuti urutan item di [SlicerScreen]). */
private fun previewIndex(sections: Boolean, warnings: Int): Int {
    // judul, model, profil, opsi, [infill, permukaan, kustom], tombol slice, hasil, [catatan + n].
    var i = 4 + (if (sections) 3 else 0) + 1 + 1
    if (warnings > 0) i += 1 + warnings
    return i
}

@Composable
private fun ActionsFor(
    done: SliceJob.Done,
    vm: SlicerViewModel,
    printer: PrinterViewModel,
    history: HistoryViewModel,
    onSave: () -> Unit,
    onSend: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val savedId = history.savedIdFor(done.result.gcode)
    ActionsPanel(
        result = done.result,
        printer = printer,
        filament = vm.filament,
        onSave = onSave,
        onSend = onSend,
        savedToHistory = savedId != null,
        savingHistory = history.saving,
        onHistory = {
            if (savedId != null) onOpenHistory()
            else vm.historyDraft(done)?.let { d -> history.save(d, printed = false) }
        },
    )
}

// ---------------------------------------------------------------- Landscape

/**
 * Tata letak landscape seperti slicer desktop: satu layar tanpa gulir di kiri (tampilan 3D model / hasil slice,
 * tombol slice & kirim) dan semua pengaturan di panel kanan yang bisa digulir.
 */
@Composable
private fun SlicerWide(
    padding: PaddingValues,
    vm: SlicerViewModel,
    printer: PrinterViewModel,
    history: HistoryViewModel,
    profile: ProfileResult,
    onOpen: () -> Unit,
    onCombine: () -> Unit,
    onPickFilament: () -> Unit,
    onSave: (SliceResult) -> Unit,
    onSend: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenHistoryEntry: (String) -> Unit,
    onEdit: (() -> Unit)?,
) {
    val job = vm.job
    val done = job as? SliceJob.Done
    var showModel by rememberSaveable { mutableStateOf(done == null) }
    // Hasil baru → tampilkan jalur; model baru (belum di-slice) → tampilkan model.
    LaunchedEffect(done?.result) { if (done != null) showModel = false }
    LaunchedEffect(vm.model) { if (done == null || done.key.model != vm.model) showModel = true }
    Row(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()).testTag("wide"),
    ) {
        Column(
            Modifier.weight(0.56f).fillMaxHeight().padding(start = 10.dp, end = 5.dp, top = 6.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Slicer", style = MaterialTheme.typography.titleMedium, color = TextHigh)
                Spacer(Modifier.width(10.dp))
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = showModel || done == null, onClick = { showModel = true }, label = { Text("Model 3D") }, colors = chipColors(SharxGreen))
                    if (done != null) {
                        PreviewMode.entries.forEach { m ->
                            FilterChip(
                                selected = !showModel && vm.previewMode == m,
                                onClick = {
                                    if (vm.previewMode == PreviewMode.SIMULATION && m != PreviewMode.SIMULATION) vm.sim.pause()
                                    vm.previewMode = m
                                    showModel = false
                                },
                                label = { Text(m.label) },
                                colors = chipColors(SharxGreen),
                            )
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    job is SliceJob.Running -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        SliceProgressCard(job.progress, vm.buildView, onCancel = { vm.cancelSlice() })
                    }
                    showModel || done == null -> {
                        val m = vm.model
                        if (m == null) {
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Navy900),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (vm.loadingModel) "Membaca model…" else "Belum ada model", color = TextMid)
                                    Spacer(Modifier.height(8.dp))
                                    Button(onClick = onOpen, enabled = !vm.loadingModel) {
                                        Icon(Icons.Filled.Add, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Buka file STL / 3MF / OBJ")
                                    }
                                    Text("Model contoh ada di panel kanan.", color = TextLow, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                                }
                            }
                        } else {
                            val size = vm.placedSize()!!
                            val fits = vm.scalePercent <= vm.maxScale() + 1e-6
                            ModelViewer(vm, m, size, fits, Modifier.fillMaxWidth().weight(1f))
                            Text(
                                "${m.mesh.name} · ${fmt1(size.first)} × ${fmt1(size.second)} × ${fmt1(size.third)} mm" + if (fits) "" else " · tidak muat di plat",
                                color = if (fits) TextMid else Coral,
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    else -> PreviewStage(vm, done, Modifier.fillMaxWidth().weight(1f), compact = true)
                }
            }
            WideBar(vm, profile, done, onSend)
        }
        // Panel pengaturan di dalam bingkai tetap: tepinya selalu utuh, isinya digulir di dalam.
        com.filatune.k2.ui.components.WideFrame(Modifier.weight(0.44f).fillMaxHeight().padding(start = 5.dp, end = 10.dp, top = 6.dp, bottom = 8.dp)) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("list"),
            contentPadding = com.filatune.k2.ui.components.WideFrameInner,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { ModelPanel(vm, onOpen = onOpen, onCombine = onCombine, showViewer = false, onEdit = onEdit) }
            item { ProfilePanel(vm, profile, onPickFilament = onPickFilament) }
            item { OptionsPanel(vm, profile) }
            (profile as? ProfileResult.Ready)?.values?.let { tuned ->
                item(key = "opt-infill") { InfillSection(vm, tuned) }
                item(key = "opt-surface") { SurfaceSection(vm, tuned) }
                item(key = "opt-tune") {
                    val base = (vm.baseProfile as? ProfileResult.Ready)?.values ?: tuned
                    TuneSection(vm, base, tuned)
                }
                item(key = "opt-speed") {
                    val base = (vm.baseProfile as? ProfileResult.Ready)?.values ?: tuned
                    SpeedSection(vm, base, tuned)
                }
            }
            if (done != null) {
                item(key = "result") {
                    ResultPanel(done.result, done.key != vm.key) {
                        vm.startPrintPreview()
                        showModel = false
                    }
                }
                if (vm.flexi.enabled) item(key = "flexi-motion") { com.filatune.k2.ui.slicer.FlexiMotionCard(vm, height = 220.dp) }
                item(key = "legend") {
                    Panel {
                        Text("Jenis jalur", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                        if (done.result.tools.size > 1 || vm.filamentColor != null) ToolColorChips(vm)
                        FeatureLegend(vm, done.result, compact = false)
                    }
                }
                if (done.result.warnings.isNotEmpty()) {
                    item { SectionTitle("Catatan slicing", "${done.result.warnings.size} hal") }
                    items(done.result.warnings) { w -> WarningRow(w) }
                }
                item(key = "actions") { ActionsFor(done, vm, printer, history, onSave = { onSave(done.result) }, onSend = onSend, onOpenHistory = onOpenHistory) }
            }
            item(key = "history") { HistoryStrip(history, onOpen = onOpenHistoryEntry, onAll = onOpenHistory) }
            item { LimitsPanel() }
        }
        }
    }
}

/** Bilah bawah panel kiri landscape: slice, ringkasan hasil, dan kirim ke printer. */
@Composable
private fun WideBar(vm: SlicerViewModel, profile: ProfileResult, done: SliceJob.Done?, onSend: () -> Unit) {
    val job = vm.job
    val ready = profile is ProfileResult.Ready && vm.model != null && vm.scalePercent <= vm.maxScale() + 1e-6 && job !is SliceJob.Running
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { vm.slice() }, enabled = ready, modifier = Modifier.height(44.dp)) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(if (done != null) "Slice ulang" else "Slice", fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            when {
                job is SliceJob.Failed -> Text(job.message, color = Coral, fontSize = 11.sp, maxLines = 2)
                done != null -> {
                    val st = done.result.stats
                    Text("${durationText(st.printSeconds)} · ${fmt1(st.filamentGrams)} g · ${st.layers} layer", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (done.key != vm.key) Text("Setting berubah: slice ulang", color = Amber, fontSize = 11.sp, maxLines = 1)
                    else Text(done.result.fileName, color = TextLow, fontSize = 11.sp, maxLines = 1)
                }
                vm.model == null -> Text("Pilih model dulu.", color = TextLow, fontSize = 12.sp)
                else -> Text("Atur di panel kanan, lalu slice.", color = TextLow, fontSize = 12.sp)
            }
        }
        if (done != null) {
            Button(onClick = onSend, modifier = Modifier.height(44.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Kirim", fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------- Model

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPanel(vm: SlicerViewModel, onOpen: () -> Unit, onCombine: () -> Unit, showViewer: Boolean = true, onEdit: (() -> Unit)? = null) {
    Panel(accent = SharxGreen) {
        Text("1 · Model", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), enabled = !vm.loadingModel) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Buka file STL / 3MF / OBJ")
        }
        Spacer(Modifier.height(6.dp))
        Text("Atau coba model contoh:", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SampleModels.all.forEach { s ->
                FilterChip(
                    selected = vm.model?.source == "Contoh: ${s.label}",
                    onClick = { vm.loadSample(s.id) },
                    label = { Text(s.label) },
                    colors = chipColors(SharxGreen),
                )
            }
        }
        val loading = vm.loadProgress
        if (loading != null) {
            ModelLoadRow(loading)
        } else if (vm.loadingModel) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), color = SharxGreen, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Membaca model…", color = TextMid)
            }
        }
        vm.modelError?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Coral, style = MaterialTheme.typography.bodySmall)
        }
        val m = vm.model ?: return@Panel
        val size = vm.placedSize()!!
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.mesh.name, color = TextHigh, fontWeight = FontWeight.SemiBold)
                Text(
                    "${fmt1(size.first)} × ${fmt1(size.second)} × ${fmt1(size.third)} mm · ${count(m.mesh.triangleCount.toLong())} segitiga · ${m.source}",
                    color = TextMid,
                    fontSize = 12.sp,
                )
            }
            if (onEdit != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onEdit, enabled = !vm.exportingDesign, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    if (vm.exportingDesign) CircularProgressIndicator(Modifier.size(16.dp), color = SharxGreen, strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit 3D")
                }
            }
        }
        m.deviation?.let { dev ->
            Spacer(Modifier.height(4.dp))
            val mean = m.meanError?.let { "rata-rata ${fmtMm(it)} mm, " } ?: ""
            Text(
                "Model asli ${count(m.sourceTriangles)} segitiga, terlalu detail untuk memori ponsel, jadi disederhanakan otomatis " +
                    "menjadi ${count(m.mesh.triangleCount.toLong())} segitiga. Permukaan bergeser ${mean}paling jauh ${fmtMm(dev)} mm " +
                    "(skala 100%); detail atau dinding yang lebih tipis dari batas itu bisa hilang.",
                color = Amber,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        val maxScale = vm.maxScale()
        val fits = vm.scalePercent <= maxScale + 1e-6
        if (showViewer) ModelViewer(vm, m, size, fits)
        if (m.geometry.decimated) {
            Text(
                "Tampilan memakai ${count(m.geometry.shownTriangles.toLong())} segitiga agar tetap mulus; slicing memakai ${count(m.mesh.triangleCount.toLong())} segitiga.",
                color = TextLow,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
        ModelControls(vm, maxScale, fits)
        PlateSection(vm, onCombine)
        PaintSection(vm)
        SupportEditSection(vm)
        ColorMappingSection(vm, m)
        com.filatune.k2.ui.slicer.SplitSection(vm)
    }
}

/** Tahap & progres membuka model (menyalin, membaca, menyederhanakan, menyiapkan tampilan). */
@Composable
private fun ModelLoadRow(p: ModelLoadProgress) {
    Column(Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) {}) {
        val f = p.fraction
        Text(
            if (f >= 0f) "${p.stage.label}… ${(f * 100).roundToInt()}%" else "${p.stage.label}…",
            color = TextMid,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(4.dp))
        if (f >= 0f) {
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy700)
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy700)
        }
        if (p.stage == ModelLoadStage.SIMPLIFY) {
            Text("Model melebihi kapasitas memori ponsel; dibaca ulang sambil disederhanakan.", color = TextLow, fontSize = 11.sp)
        }
    }
}

private fun count(n: Long) = "%,d".format(n).replace(',', '.')

private fun fileSize(b: Long) = if (b >= 1L shl 20) "${"%.1f".format(b / 1048576.0).replace('.', ',')} MB" else "${(b + 1023) / 1024} KB"

private fun fmtMm(v: Double) = when {
    v < 0.001 -> "< 0,001"
    v < 0.1 -> "%.3f".format(v).replace('.', ',')
    else -> "%.2f".format(v).replace('.', ',')
}

@Composable
private fun ModelViewer(vm: SlicerViewModel, m: LoadedModel, size: Triple<Double, Double, Double>, fits: Boolean, box: Modifier = Modifier.fillMaxWidth().height(280.dp)) {
    val viewer = vm.modelView
    val g = m.geometry
    LaunchedEffect(m, size) {
        val cx = K2Pro.BUILD_X / 2f; val cy = K2Pro.BUILD_Y / 2f
        val hx = (size.first / 2).toFloat(); val hy = (size.second / 2).toFloat()
        viewer.frame(m, cx - hx, cy - hy, 0f, cx + hx, cy + hy, size.third.toFloat())
    }
    val placements = vm.placements()
    val supportMap = vm.supportMap.takeIf { vm.supportBrush != null }
    val frame = {
        ViewerFrame(
            camera = viewer.camera,
            mesh = supportMap?.geometry ?: g,
            placement = placements.first(),
            copies = placements.drop(1),
            meshFits = fits,
            modelColor = vm.filamentColor?.let { ViewerColors.hex(it) },
            showOverhang = vm.showOverhang && vm.paintMode == null && vm.supportBrush == null,
            meshColors = supportMap != null || vm.colorSlots.isNotEmpty() || (vm.paintMode != null && m.mesh.colors != null),
            highlight = if (supportMap != null) -1 else vm.selectedColor ?: -1,
            interacting = viewer.interacting,
        )
    }
    val description = "Pratinjau 3D model di plat K2 Pro, bisa diputar 360 derajat"
    // Mode cat: ketukan menjadi sinar dari kamera ke model.
    val onTap: ((androidx.compose.ui.geometry.Offset, androidx.compose.ui.unit.IntSize) -> Unit)? =
        if (vm.paintMode == null && vm.supportBrush == null) null else { pos, size ->
            val (o, d) = Picking.ray(viewer.camera, pos.x, pos.y, size.width, size.height)
            if (vm.supportBrush != null) vm.supportAt(o, d) else vm.paintAt(o, d)
        }
    if (viewer.fullscreen) {
        ViewerPlaceholder(box) { viewer.fullscreen = false }
        FullscreenViewer(viewer, m.mesh.name, frame, description, onTap = onTap) {
            if (vm.supportBrush != null) {
                SupportEditSection(vm)
                EditStatus(vm)
            } else if (vm.paintMode != null) {
                PaintSection(vm)
                EditStatus(vm)
            } else {
                ModelControls(vm, vm.maxScale(), fits)
            }
        }
    } else {
        Viewer3D(
            viewer, frame, box, description, onFullscreen = { viewer.fullscreen = true }, onTap = onTap,
            overlay = {
                if (vm.supportBrush != null) {
                    Text(
                        "Edit support: ${vm.supportBrush?.label?.lowercase()} — ketuk model",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (vm.supportBrush == com.filatune.k2.ui.slicer.SupportBrush.BLOCK) Coral else SharxGreen)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                } else if (vm.paintMode != null) {
                    Text(
                        "Mode cat: ketuk bagian model",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(8.dp))
                            .background(Cyan).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelControls(vm: SlicerViewModel, maxScale: Double, fits: Boolean) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Skala", color = TextMid, modifier = Modifier.width(56.dp))
            Slider(
                value = vm.scalePercent.toFloat(),
                onValueChange = { vm.scalePercent = (it / 5).roundToInt() * 5.0 },
                valueRange = 10f..400f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
            )
            Text("${vm.scalePercent.roundToInt()}%", color = if (fits) TextHigh else Coral, modifier = Modifier.width(52.dp), fontWeight = FontWeight.SemiBold)
        }
        if (!fits) {
            Text("Terlalu besar untuk plat ${K2Pro.BUILD_X}×${K2Pro.BUILD_Y}×${K2Pro.BUILD_Z} mm. Maksimum ±${maxScale.toInt()}%.", color = Coral, fontSize = 12.sp)
        }
        OrientationControls(vm)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(featureOverhang))
            Text(" Tandai overhang > 45° (butuh support)", color = TextHigh, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = vm.showOverhang,
                onCheckedChange = { vm.showOverhang = it },
                colors = SwitchDefaults.colors(checkedThumbColor = featureOverhang, checkedTrackColor = featureOverhang.copy(alpha = 0.4f)),
            )
        }
    }
}

/** Putar X/Y (merebahkan / menegakkan), Z (memutar di plat), rebahkan otomatis & balik. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrientationControls(vm: SlicerViewModel) {
    Spacer(Modifier.height(4.dp))
    Text("Orientasi model", color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = vm::layFlat, enabled = !vm.orienting, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            if (vm.orienting) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = SharxGreen)
                Spacer(Modifier.width(6.dp))
            }
            Text("Rebahkan otomatis", fontSize = 13.sp)
        }
        OutlinedButton(onClick = vm::flip, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Balik 180°", fontSize = 13.sp) }
        TextButton(onClick = vm::resetOrientation, enabled = !vm.orientation.isNone, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Reset", fontSize = 13.sp) }
    }
    AxisRow(vm, Axis.X, "Putar X", Coral)
    AxisRow(vm, Axis.Y, "Putar Y", Mint)
    AxisRow(vm, Axis.Z, "Putar Z", SharxGreen)
    Text(
        "X & Y merebahkan / menegakkan model, Z memutar di atas plat. Model selalu diturunkan sampai menempel ke plat. " +
            "\"Rebahkan otomatis\" menaruh sisi datar terluas di plat (cetak lebih stabil, support lebih sedikit).",
        color = TextLow,
        fontSize = 11.sp,
    )
}

@Composable
private fun AxisRow(vm: SlicerViewModel, axis: Axis, label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, color = TextHigh, fontSize = 13.sp, modifier = Modifier.width(56.dp))
        Text(angleLabel(vm.orientation.angle(axis)), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp))
        Spacer(Modifier.weight(1f))
        listOf(-90.0, -15.0, 15.0, 90.0).forEach { d ->
            val text = (if (d > 0) "+" else "−") + "${kotlin.math.abs(d).toInt()}"
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(width = 44.dp, height = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(color.copy(alpha = 0.14f))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.rotate(axis, d) }
                    .semantics { contentDescription = "$label $text°" },
                contentAlignment = Alignment.Center,
            ) { Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

private fun angleLabel(deg: Double): String {
    val r = Math.round(deg * 10) / 10.0
    return (if (r == r.toLong().toDouble()) r.toLong().toString() else "%.1f".format(java.util.Locale.US, r)) + "°"
}

private val featureOverhang = Color(0xFFFB923C)

// ---------------------------------------------------------------- Profil

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilePanel(vm: SlicerViewModel, profile: ProfileResult, onPickFilament: () -> Unit) {
    val f = vm.filament
    Panel(accent = Amber) {
        Text("2 · Filamen, nozzle & mode kualitas", color = Amber, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Navy800)
                .clickable(onClickLabel = "Ganti filamen", onClick = onPickFilament)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(categoryColor(f.category)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, color = TextHigh, fontWeight = FontWeight.SemiBold)
                Text(f.category.label, color = TextMid, fontSize = 12.sp)
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TextMid)
        }
        Spacer(Modifier.height(8.dp))
        FilamentColorPicker(vm)
        Spacer(Modifier.height(8.dp))
        Text("Nozzle (mm)", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            K2Pro.nozzles.forEach { n ->
                val ok = n + 1e-9 >= f.traits.minNozzle
                FilterChip(
                    selected = n == vm.nozzle,
                    onClick = { vm.nozzle = n },
                    label = { Text(nozzleLabel(n) + if (ok) "" else " ✕") },
                    colors = chipColors(SharxGreen),
                )
            }
        }
        Text("Mode kualitas", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ResultOption.entries.forEach { o ->
                FilterChip(selected = o == vm.option, onClick = { vm.option = o }, label = { Text(o.label) }, colors = chipColors(Amber))
            }
        }
        Spacer(Modifier.height(6.dp))
        when (profile) {
            is ProfileResult.Blocked -> {
                Text(profile.reason, color = Coral, style = MaterialTheme.typography.bodySmall)
                Text(profile.alternative, color = Amber, style = MaterialTheme.typography.bodySmall)
            }
            is ProfileResult.Ready -> {
                ProfileSummary(profile.values)
                var editTemps by remember { mutableStateOf(false) }
                TextButton(onClick = { editTemps = !editTemps }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                    Text(
                        if (editTemps) "Tutup pengaturan suhu" else if (profile.values.customTemps) "Atur suhu (kustom aktif)…" else "Atur suhu sendiri…",
                        color = SharxGreen,
                    )
                }
                if (editTemps) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Navy800).padding(10.dp)) {
                        TemperatureEditor(profile.values)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileSummary(v: ProfileValues) {
    Text("Setting yang dipakai slicer", color = TextHigh, style = MaterialTheme.typography.labelLarge)
    KeyValue("Layer", "${fmt(v.layerHeight)} mm (layer awal ${fmt(v.firstLayerHeight)} mm)")
    KeyValue("Dinding", if (v.spiralVase) "1 (spiral vase)" else "${v.walls} · atas ${v.topLayers} / bawah ${v.bottomLayers} layer")
    KeyValue("Infill", if (v.spiralVase) "— (mode vas)" else "${v.infillPercent}% ${v.infillPattern?.label ?: ""}")
    KeyValue(
        if (v.customTemps) "Suhu (kustom)" else "Suhu",
        "Nozzle ${v.nozzleTemp} °C (awal ${v.nozzleTempFirstLayer}) · bed ${v.bedTemp} °C (awal ${v.bedTempFirstLayer}) · chamber ${v.chamberTemp} °C",
    )
    KeyValue("Kecepatan", "Dinding luar ${v.speeds.outerWall} · infill ${v.speeds.sparseInfill} · layer awal ${v.speeds.firstLayer} mm/s")
    KeyValue("Aliran", "MVS ${fmt(v.maxVolumetricSpeed)} mm³/s · flow ${fmt(v.flowRatio)} · PA ${fmt(v.pressureAdvance)}")
    KeyValue("Kipas", "${v.fanMin}–${v.fanMax}% · aux ${v.auxFan}% · retraksi ${fmt(v.retractLength)} mm")
}

// ---------------------------------------------------------------- Opsi

@Composable
private fun OptionsPanel(vm: SlicerViewModel, profile: ProfileResult) {
    val v = (profile as? ProfileResult.Ready)?.values
    Panel {
        Text("3 · Opsi slicing", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        SupportPanel(vm.support, v?.support) { vm.support = it }
        Spacer(Modifier.height(4.dp))
        BrimSection(vm, v)
        com.filatune.k2.ui.slicer.PurgeSection(vm)
        FlexiSection(vm)
    }
}

// ---------------------------------------------------------------- Slice

@Composable
private fun SliceControls(vm: SlicerViewModel, profile: ProfileResult) {
    val job = vm.job
    val ready = profile is ProfileResult.Ready && vm.model != null && vm.scalePercent <= vm.maxScale() + 1e-6
    when (job) {
        is SliceJob.Running -> SliceProgressCard(job.progress, vm.buildView, onCancel = { vm.cancelSlice() })
        else -> Column {
            Button(
                onClick = { vm.slice() },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (job is SliceJob.Done) "Slice ulang" else "Slice sekarang", fontWeight = FontWeight.Bold)
            }
            if (vm.model == null) Text("Pilih model dulu.", color = TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            if (job is SliceJob.Failed) {
                Spacer(Modifier.height(6.dp))
                WarningRow(job.message, Coral)
            }
        }
    }
}

@Composable
private fun ResultPanel(r: SliceResult, stale: Boolean, onPrintPreview: () -> Unit) {
    val st = r.stats
    Panel(accent = Mint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hasil slicing", color = Mint, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (stale) Pill("setting berubah", Amber)
        }
        if (stale) Text("Setting atau model berubah sejak slicing ini. Tekan \"Slice ulang\" agar G-code sesuai.", color = Amber, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(durationText(st.printSeconds), "Perkiraan waktu", SharxGreen, Modifier.weight(1f))
            StatTile("${fmt1(st.filamentGrams)} g", "Filamen", Amber, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("${fmt1(st.filamentMm / 1000)} m", "Panjang filamen", Violet, Modifier.weight(1f))
            StatTile("${st.layers}", "Layer · tinggi ${fmt1(st.maxZ)} mm", Mint, Modifier.weight(1f))
        }
        if (r.tools.size > 1) ToolUsage(r)
        Spacer(Modifier.height(6.dp))
        Text(r.fileName, color = TextMid, fontSize = 12.sp)
        Text("Waktu adalah perkiraan slicer (akselerasi disederhanakan); printer bisa sedikit berbeda.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onPrintPreview, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(PlayIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Print preview (simulasi cetak 3D)", fontWeight = FontWeight.Bold)
        }
        Text("Printhead 3D berjalan di jalur G-code; kecepatan bisa dipilih 1×–500×.", color = TextLow, fontSize = 11.sp)
    }
}

/** Multi-warna: filamen per slot CFS (gram & meter) dan jumlah ganti filamen. */
@Composable
private fun ToolUsage(r: SliceResult) {
    val st = r.stats
    Spacer(Modifier.height(8.dp))
    Text(
        "Multi-warna ${r.tools.size} filamen · ganti filamen ${st.toolChanges}×",
        color = TextHigh,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
    )
    r.tools.forEachIndexed { i, t ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(ViewerColors.hex(t.color).let { Color(it.r, it.g, it.b) }))
            Text(
                "  Slot ${t.slot} · ${t.color}${t.type.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}",
                color = TextMid,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            val g = st.toolFilamentGrams.getOrNull(i) ?: 0.0
            val m = st.toolFilamentMm.getOrNull(i) ?: 0.0
            Text("${fmt1(g)} g · ${fmt1(m / 1000)} m", color = TextHigh, fontSize = 12.sp)
        }
    }
    Text(
        "Termasuk filamen yang dibuang ke prime tower saat berganti warna.",
        color = TextLow,
        fontSize = 11.sp,
    )
}

@Composable
private fun PreviewPanel(vm: SlicerViewModel, done: SliceJob.Done) {
    val r = done.result
    // Multi-warna: warna tiap alat; satu warna: warna filamen pilihan (bila dipilih).
    val toolColors = remember(r, vm.filamentColor) {
        r.tools.takeIf { it.size > 1 }?.map { ViewerColors.hex(it.color) } ?: vm.filamentColor?.let { listOf(ViewerColors.hex(it)) }
    }
    Panel {
        Text("Pratinjau jalur", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        PreviewModeChips(vm)
        if (toolColors != null && vm.previewMode == PreviewMode.PATHS_3D) ToolColorChips(vm)
        PreviewStage(vm, done, Modifier.fillMaxWidth().height(320.dp), compact = false)
    }
}

@Composable
private fun PreviewModeChips(vm: SlicerViewModel) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewMode.entries.forEach { m ->
                FilterChip(
                    selected = vm.previewMode == m,
                    onClick = {
                        if (vm.previewMode == PreviewMode.SIMULATION && m != PreviewMode.SIMULATION) vm.sim.pause()
                        vm.previewMode = m
                    },
                    label = { Text(m.label) },
                    colors = chipColors(SharxGreen),
                )
            }
        }
}

@Composable
private fun ToolColorChips(vm: SlicerViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Warna jalur:", color = TextMid, fontSize = 12.sp)
        FilterChip(selected = vm.colorByTool, onClick = { vm.colorByTool = true }, label = { Text("Filamen") }, colors = chipColors(SharxGreen))
        FilterChip(selected = !vm.colorByTool, onClick = { vm.colorByTool = false }, label = { Text("Fitur") }, colors = chipColors(SharxGreen))
    }
}

/** Isi pratinjau (layer 2D, jalur 3D, atau simulasi) dalam kotak [box]; [compact] = kontrol ringkas (tata letak landscape). */
@Composable
private fun PreviewStage(vm: SlicerViewModel, done: SliceJob.Done, box: Modifier, compact: Boolean) {
    val r = done.result
    val viewer = vm.pathView
    val paths = done.paths
    LaunchedEffect(paths) { viewer.frame(paths, paths.minX, paths.minY, 0f, paths.maxX, paths.maxY, paths.maxZ) }
    val toolColors = remember(r, vm.filamentColor) {
        r.tools.takeIf { it.size > 1 }?.map { ViewerColors.hex(it.color) } ?: vm.filamentColor?.let { listOf(ViewerColors.hex(it)) }
    }
    val frame = {
        ViewerFrame(
            camera = viewer.camera,
            paths = paths,
            layer = vm.previewLayer,
            hidden = vm.hiddenFeatures,
            toolColors = toolColors?.takeIf { vm.colorByTool },
            interacting = viewer.interacting,
        )
    }
    val description = "Pratinjau 3D jalur cetak sampai layer ${vm.previewLayer + 1}, bisa diputar 360 derajat"
    when (vm.previewMode) {
        PreviewMode.LAYER -> {
            LayerView2D(r, vm.previewLayer, vm.hiddenFeatures, box)
            PreviewControls(vm, r, compact = compact, legend = !compact)
        }
        PreviewMode.PATHS_3D -> {
            if (viewer.fullscreen) {
                ViewerPlaceholder(box) { viewer.fullscreen = false }
                FullscreenViewer(viewer, r.fileName, frame, description) { PreviewControls(vm, r, compact = true) }
            } else {
                Viewer3D(viewer, frame, box, description, onFullscreen = { viewer.fullscreen = true })
            }
            PreviewControls(vm, r, compact = compact, legend = !compact)
        }
        PreviewMode.SIMULATION -> SimulationView(vm, done, box, compact)
    }
}

/** Print preview: printhead 3D berjalan di sepanjang jalur G-code, kecepatan bisa dipilih & bisa digeser. */
@Composable
private fun SimulationView(vm: SlicerViewModel, done: SliceJob.Done, box: Modifier, compact: Boolean = false) {
    val sim = vm.sim
    val r = done.result
    val viewer = vm.simView
    LaunchedEffect(done) { sim.prepare(done, r.gcode, r.fileName) }
    val scene = sim.scene
    if (scene == null) {
        Box(box.clip(RoundedCornerShape(12.dp)).background(Navy900), contentAlignment = Alignment.Center) {
            val err = sim.error
            if (err != null) {
                Text(err, color = Amber, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = SharxGreen)
                    Spacer(Modifier.height(8.dp))
                    Text("Menyiapkan print preview… ${((sim.loading ?: 0f) * 100).roundToInt()}%", color = TextMid, fontSize = 12.sp)
                }
            }
        }
        return
    }
    LaunchedEffect(scene) {
        val b = scene.timeline.objectBounds
        viewer.frame(scene, b[0], b[1], 0f, b[2], b[3], b[4])
    }
    LaunchedEffect(scene, sim.playing) {
        // Teks & slider ±10×/detik; posisi printhead sendiri dihitung renderer tiap frame.
        while (sim.playing) {
            sim.tick()
            withContext(Dispatchers.Default) { delay(100) }
        }
        sim.tick()
    }
    val colors = remember(scene, vm.filamentColor) { scene.timeline.toolColorHex(vm.filamentColor) }
    val rgba = remember(colors) { colors?.toRgba() }
    val frame = {
        sim.version
        ViewerFrame(
            camera = viewer.camera,
            interacting = viewer.interacting,
            live = LiveView(scene.geometry, scene.playhead, ghost = vm.simGhost, animate = sim.playing, toolColors = rgba?.takeIf { vm.colorByTool }),
        )
    }
    val description = "Print preview 3D ${r.fileName}: printhead bergerak di sepanjang jalur, bisa diputar 360 derajat"
    if (viewer.fullscreen) {
        ViewerPlaceholder(box) { viewer.fullscreen = false }
        FullscreenViewer(viewer, "Print preview · ${r.fileName}", frame, description) { SimulationControls(vm, r, scene, colors, compact = true) }
    } else {
        Viewer3D(viewer, frame, box, description, onFullscreen = { viewer.fullscreen = true })
    }
    SimulationControls(vm, r, scene, colors, compact = compact)
    if (!compact) MergeNote(scene.timeline)
}

/** G-code melebihi kapasitas memori: gerakan hampir segaris digabung untuk tampilan (tanpa batas jumlah gerakan). */
@Composable
fun MergeNote(tl: com.filatune.k2.backend.live.GcodeTimeline) {
    if (tl.mergeTolerance <= 0f) return
    Text(
        "G-code besar (${count(tl.sourceMoves)} gerakan): untuk tampilan, gerakan yang hampir segaris digabung menjadi " +
            "${count(tl.moveCount.toLong())} gerakan (simpangan ≤ ${fmtMm(tl.mergeTolerance.toDouble())} mm). File yang dikirim ke printer tidak berubah.",
        color = TextLow,
        fontSize = 11.sp,
    )
}

@Composable
private fun SimulationControls(vm: SlicerViewModel, r: SliceResult, scene: LiveScene, colors: List<String>?, compact: Boolean) {
    val sim = vm.sim
    val tl = scene.timeline
    val duration = tl.duration
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sim.playing) {
            OutlinedButton(onClick = { sim.pause() }) {
                Icon(PauseIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Jeda")
            }
        } else {
            Button(onClick = { sim.play() }) {
                Icon(PlayIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Putar")
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).semantics { contentDescription = "Kecepatan print preview" },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PrintSimulation.SPEEDS.forEach { x ->
                FilterChip(
                    selected = sim.speed == x,
                    onClick = { sim.chooseSpeed(x) },
                    label = { Text("${x}×", fontSize = 12.sp) },
                    colors = chipColors(SharxGreen),
                )
            }
        }
    }
    Slider(
        value = if (duration > 0) (sim.time / duration).toFloat().coerceIn(0f, 1f) else 0f,
        onValueChange = { sim.seek(it * duration) },
        modifier = Modifier.semantics { contentDescription = "Posisi simulasi" },
        colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
    )
    val move = tl.moveAt(sim.time)
    val layer = tl.layerOf(move) + 1
    val feature = tl.feature(move)?.label ?: "Pindah (travel)"
    Text(
        "${clock(sim.time)} / ${clock(duration)} · Layer ${layer.coerceAtLeast(1)} / ${tl.layerCount} · $feature",
        color = TextHigh,
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    if (compact) {
        // Landscape: satu baris (warna filamen + sisa samar) agar tampilan 3D tetap besar.
        val ghostChip: @Composable RowScope.() -> Unit = {
            FilterChip(selected = vm.simGhost, onClick = { vm.simGhost = !vm.simGhost }, label = { Text("Sisa samar", fontSize = 11.sp) }, colors = chipColors(SharxGreen))
        }
        if (colors != null) {
            FilamentLegend(tl, colors, tl.toolOf(move), vm.colorByTool, { vm.colorByTool = it }, extra = ghostChip)
        } else {
            Row(content = ghostChip)
        }
        return
    }
    if (colors != null) FilamentLegend(tl, colors, tl.toolOf(move), vm.colorByTool, { vm.colorByTool = it })
    Text(
        "Kecepatan preview ${sim.speed}× · preview selesai dalam ±${clock((duration - sim.time).coerceAtLeast(0.0) / sim.speed)}",
        color = SharxGreen,
        fontSize = 12.sp,
    )
    Text(
        "Waktu dari perencana gerak (akselerasi & tikungan): ${clock(duration)}. Perkiraan slicer: ${clock(r.stats.printSeconds)}.",
        color = TextLow,
        fontSize = 11.sp,
    )
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Sisa model samar", color = TextHigh, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = vm.simGhost,
            onCheckedChange = { vm.simGhost = it },
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
}

private fun clock(sec: Double): String {
    val s = sec.roundToLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewControls(vm: SlicerViewModel, r: SliceResult, compact: Boolean, legend: Boolean = true) {
    val layer = vm.previewLayer.coerceIn(0, r.preview.lastIndex.coerceAtLeast(0))
    if (r.preview.size > 1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.previewLayer = (layer - 1).coerceAtLeast(0) }, enabled = layer > 0) { Text("−") }
            Slider(
                value = layer.toFloat(),
                onValueChange = { vm.previewLayer = it.roundToInt() },
                valueRange = 0f..r.preview.lastIndex.toFloat(),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
            )
            TextButton(onClick = { vm.previewLayer = (layer + 1).coerceAtMost(r.preview.lastIndex) }, enabled = layer < r.preview.lastIndex) { Text("+") }
        }
    }
    val pl = r.preview.getOrNull(layer)
    if (pl != null) Text("Layer ${layer + 1} / ${r.preview.size} · Z ${fmt(pl.z)} mm · tebal ${fmt(pl.height)} mm", color = TextMid, fontSize = 12.sp)
    if (legend) FeatureLegend(vm, r, compact)
}

/** Daftar jenis jalur (warna + panjang); ketuk untuk menyembunyikan/menampilkan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeatureLegend(vm: SlicerViewModel, r: SliceResult, compact: Boolean) {
    Spacer(Modifier.height(6.dp))
    if (!compact) Text("Ketuk jenis jalur untuk menyembunyikan/menampilkan:", color = TextLow, fontSize = 11.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Feature.entries.filter { (r.stats.featureMm[it] ?: 0.0) > 0 }.forEach { f ->
            val off = f in vm.hiddenFeatures
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).clickable { vm.hiddenFeatures = if (off) vm.hiddenFeatures - f else vm.hiddenFeatures + f }.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (off) Navy700 else featureColor(f)))
                Text(
                    " ${f.label} ${fmt1((r.stats.featureMm[f] ?: 0.0) / 1000)} m",
                    color = if (off) TextLow else TextHigh,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun ActionsPanel(
    result: SliceResult,
    printer: PrinterViewModel,
    filament: Filament,
    onSave: () -> Unit,
    onSend: () -> Unit,
    savedToHistory: Boolean,
    savingHistory: Boolean,
    onHistory: () -> Unit,
) {
    Panel(accent = SharxGreen) {
        Text("4 · Simpan atau cetak", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        printer.active?.let { s ->
            key(s.id) { FilamentSourcePicker(s, filament) }
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = onSend,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Kirim ke printer", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Done, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Simpan G-code ke ponsel / USB")
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onHistory, modifier = Modifier.fillMaxWidth(), enabled = !savingHistory) {
            Icon(if (savedToHistory) Icons.Filled.Done else Icons.AutoMirrored.Filled.List, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    savingHistory -> "Menyimpan ke riwayat…"
                    savedToHistory -> "Tersimpan di riwayat · lihat"
                    else -> "Simpan model & parameter ke riwayat"
                },
            )
        }
        Text("Saat dicetak lewat tombol Kirim, model & parameter otomatis masuk Riwayat cetak.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        TargetsLine(printer)
        TransferSummary(printer)
        Text("Ukuran G-code ${result.gcode.length() / 1024} KB", color = TextLow, fontSize = 11.sp)
    }
}

@Composable
private fun LimitsPanel() {
    Panel(accent = Amber) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Amber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Batasan slicer internal", color = Amber, style = MaterialTheme.typography.titleSmall)
        }
        Bullet("Slicer ponsel ini dasar: dinding Classic (tanpa Arachne), support otomatis saja (tanpa lukis support manual/Organic), tanpa seam scarf atau fuzzy skin.", color = Amber)
        Bullet("Tree support versi ponsel memakai cabang lurus yang menyatu ke batang; bentuknya lebih sederhana dari tree/organic Creality Print. Cek pratinjau sebelum cetak.", color = Amber)
        Bullet("Semua ${InfillPattern.sparsePatterns.size} pola infill dibuat oleh slicer ini sendiri. Lightning, Adaptive Cubic, dan Support Cubic memakai zona \"di bawah permukaan atas\" yang disederhanakan (kerucut 45°), bukan algoritme pohon/oktree Orca. Contour Concentric & Spiral Inset belum tersedia.", color = Amber)
        Bullet("Multi-warna CFS didukung dengan prime tower sederhana. Untuk model sangat rumit, gunakan Creality Print di PC dengan setting dari tab Filamen.", color = Amber)
        Bullet("Selalu pantau layer pertama. Hasil belum diverifikasi pada setiap model dan printer fisik.", color = Amber)
    }
}

// ---------------------------------------------------------------- Pemilih filamen

@Composable
private fun FilamentPicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val list = remember(query) {
        FilamentCatalog.all.filter { it.printable && (query.isBlank() || it.name.contains(query.trim(), true) || it.category.label.contains(query.trim(), true)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih filamen") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Cari, mis. PETG") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Hapus") } },
                )
                Spacer(Modifier.height(6.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list, key = { it.id }) { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (f.id == current) SharxGreen.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onPick(f.id) }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(categoryColor(f.category)))
                            Spacer(Modifier.width(10.dp))
                            Text(f.name, color = TextHigh, modifier = Modifier.weight(1f))
                            Text(f.category.short, color = TextLow, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

// ---------------------------------------------------------------- util

@Composable
private fun WarningRow(text: String, color: Color = Amber) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(10.dp),
    ) {
        Box(Modifier.padding(top = 6.dp).size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text, color = TextHigh, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun fmt1(x: Double) = "%.1f".format(java.util.Locale.US, x)

internal fun durationText(sec: Double): String {
    val t = sec.roundToInt()
    val h = t / 3600; val m = (t % 3600) / 60
    return when {
        h > 0 -> "${h}j ${m}m"
        m > 0 -> "${m}m ${t % 60}d"
        else -> "${t}d"
    }
}

/** Status ringkas printer untuk layar lain. */
internal fun stateColor(s: PrintState) = when (s) {
    PrintState.PRINTING, PrintState.STARTING -> SharxGreen
    PrintState.PAUSED, PrintState.BUSY, PrintState.CONNECTING -> Amber
    PrintState.FINISHED, PrintState.IDLE -> Mint
    PrintState.ERROR, PrintState.STOPPED -> Coral
    PrintState.OFFLINE, PrintState.UNKNOWN -> TextMid
}
