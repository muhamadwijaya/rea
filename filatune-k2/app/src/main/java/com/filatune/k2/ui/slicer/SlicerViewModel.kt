package com.filatune.k2.ui.slicer

import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.printer.ColorMapping
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.slicer.LoadPhase
import com.filatune.k2.backend.slicer.ModelArchive
import com.filatune.k2.backend.slicer.ModelFormat
import android.app.Application
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.filatune.k2.BuildConfig
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.slicer.Axis
import com.filatune.k2.backend.slicer.Bounds
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshFormatException
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceException
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.history.HistorySummary
import com.filatune.k2.backend.history.SlicerSession
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject
import com.filatune.k2.ui.history.HistoryDraft
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.SliceProgress
import com.filatune.k2.backend.slicer.SliceStage
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.TuneOptions
import com.filatune.k2.backend.slicer.ImpactInput
import com.filatune.k2.backend.slicer.bottomShellCount
import com.filatune.k2.backend.slicer.topShellCount
import com.filatune.k2.ui.settings.UserTemps
import com.filatune.k2.ui.settings.UserCalibration
import com.filatune.k2.backend.model.CalibrationValues
import com.filatune.k2.ui.viewer.BuildGeometry
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.MeshGeometry
import com.filatune.k2.ui.viewer.MeshPlacement
import com.filatune.k2.ui.viewer.ToolpathGeometry
import com.filatune.k2.ui.live.PrintSimulation
import com.filatune.k2.ui.viewer.ViewerController
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Model yang sudah dibaca (belum diskalakan/diletakkan) + data GPU-nya, disiapkan sekali di thread latar.
 * [sourceTriangles] = segitiga di file asli; [deviation] = batas pergeseran titik (mm) bila model yang terlalu
 * detail untuk memori ponsel disederhanakan otomatis saat dibaca, null bila mesh utuh; [meanError] = jarak rata-rata
 * titik baru ke permukaan asli (mm).
 */
class LoadedModel(
    val mesh: Mesh,
    val source: String,
    val geometry: MeshGeometry,
    val sourceTriangles: Long = mesh.triangleCount.toLong(),
    val deviation: Double? = null,
    val meanError: Double? = null,
) {
    val simplified: Boolean get() = deviation != null

    /** Bagian luas permukaan setiap warna model (0..1, urutan palet); null untuk model satu warna. */
    val colorShares: DoubleArray? = mesh.colors?.let { c ->
        val a = c.areas(mesh.tris)
        val total = a.sum().takeIf { it > 0 } ?: 1.0
        DoubleArray(a.size) { a[it] / total }
    }
}

/** Tahap membuka model (ditampilkan di bawah tombol Buka file). */
enum class ModelLoadStage(val label: String) {
    COPY("Menyalin file"),
    EXTRACT("Mengekstrak dari arsip"),
    READ("Membaca model"),
    SIMPLIFY("Menyederhanakan model besar"),
    DISPLAY("Menyiapkan tampilan 3D"),
}

/** Progres membuka model; diperbarui dari thread latar lewat snapshot. [fraction] < 0 = belum diketahui. */
class ModelLoadProgress {
    var stage by mutableStateOf(ModelLoadStage.READ)
    var fraction by mutableFloatStateOf(-1f)

    internal fun set(stage: ModelLoadStage, fraction: Float) {
        // Dari thread latar: tulis di snapshot sendiri lalu terapkan, seperti progres slicing.
        Snapshot.withMutableSnapshot {
            this.stage = stage
            this.fraction = fraction
        }
    }
}

sealed interface SliceJob {
    data object Idle : SliceJob
    /** [progress] berubah terus selama slicing; objek job sendiri tetap, jadi layar tidak ikut digambar ulang. */
    class Running(val progress: SliceProgressState) : SliceJob
    data class Done(val result: SliceResult, val key: SliceKey, val paths: ToolpathGeometry) : SliceJob
    data class Failed(val message: String) : SliceJob
}

/**
 * Progres slicing yang sedang berjalan. Hanya kartu progres yang membaca nilai ini, sehingga pembaruan
 * 20×/detik tidak membuat seluruh layar slicer (termasuk viewer 3D) ikut menyusun ulang.
 * [build] diisi langsung dari thread slicing (kontur & jalur tiap layer); [version] naik setiap pembaruan
 * sehingga viewer build 3D menggambar ulang tanpa rekomposisi.
 */
class SliceProgressState(val startedAtMs: Long, val build: BuildGeometry) {
    var fraction by mutableFloatStateOf(0f)
    var stage by mutableStateOf(SliceStage.PREPARE)
    var layer by mutableIntStateOf(0)
    var layers by mutableIntStateOf(0)
    var version by mutableIntStateOf(0)
        private set

    val text: String get() = SliceProgress(fraction, stage, layer, layers).text

    internal fun update(p: SliceProgress) {
        fraction = p.fraction
        stage = p.stage
        layer = p.layer
        layers = p.layers
        version++
    }
}

/** Semua masukan yang memengaruhi G-code; dipakai untuk menandai hasil yang sudah usang. */
data class SliceKey(val model: LoadedModel?, val params: SliceParams)

/** Parameter yang terakhir diubah: animasinya ditampilkan & disorot di tampilan dampak 3D. */
enum class ParamFocus { INFILL, DENSITY, SURFACE, IRONING, LAYER, WALLS, SHELLS, SPEED, BRIM }

/** Cara melihat hasil slice. */
enum class PreviewMode(val label: String) {
    PATHS_3D("3D"),
    LAYER("Per layer"),
    SIMULATION("Print preview"),
}

class SlicerViewModel(app: Application) : AndroidViewModel(app) {
    init {
        UserTemps.attach(app)
        UserCalibration.attach(app)
    }

    var filamentId by mutableStateOf("hyper-pla")
    /** Warna filamen pilihan ("#RRGGBB"); null = bebas (model tampil dengan warna bawaan aplikasi). */
    var filamentColor by mutableStateOf<String?>(null)
    var nozzle by mutableDoubleStateOf(K2Pro.DEFAULT_NOZZLE)
    var option by mutableStateOf(ResultOption.STANDARD)
    /** Semua pilihan support & raft (tipe, gaya, sudut, pola, jarak, antarmuka, cabang tree, raft). */
    var support by mutableStateOf(SupportOptions())
    var brim by mutableStateOf(BrimMode.AUTO)
    var infillOverride by mutableStateOf<InfillPattern?>(null)
    var infillPercent by mutableStateOf<Int?>(null)
    /** Pola permukaan atas/bawah/isian padat + ironing. */
    var surface by mutableStateOf(SurfaceOptions())
    /** Penyesuaian layer, dinding, atap/alas, dan kecepatan di atas profil. */
    var tune by mutableStateOf(TuneOptions())
    var focus by mutableStateOf<ParamFocus?>(null)
    var scalePercent by mutableDoubleStateOf(100.0)
    /** Orientasi model (putar X/Y/Z); slicer dan viewer memakai nilai yang sama. */
    var orientation by mutableStateOf(Orientation.NONE)
        private set
    var orienting by mutableStateOf(false)
        private set

    /** Kamera viewer model & jalur; disimpan di sini agar sudut pandang bertahan saat layar digulir. */
    val modelView = ViewerController()
    val pathView = ViewerController()
    /** Kamera build 3D realtime selama slicing. */
    val buildView = ViewerController()
    var showOverhang by mutableStateOf(true)
    var previewLayer by mutableIntStateOf(0)
    var previewMode by mutableStateOf(PreviewMode.PATHS_3D)
    var hiddenFeatures by mutableStateOf(emptySet<Feature>())
    /** Pratinjau multi-warna: jalur diwarnai menurut filamen (true) atau menurut fitur (false). */
    var colorByTool by mutableStateOf(true)
    /** Simulasi cetak hasil slice (printhead bergerak di sepanjang jalur). */
    val sim = PrintSimulation(viewModelScope)
    /** Kamera simulasi sendiri: zoom di mode 3D tidak terbawa, dan framing memakai batas objek (tanpa garis purge). */
    val simView = ViewerController()
    var simGhost by mutableStateOf(true)

    var model by mutableStateOf<LoadedModel?>(null)
        private set

    /** Multi-warna: slot CFS per warna model (lihat [SliceParams.colorSlots]); kosong = satu warna. */
    var colorSlots by mutableStateOf<List<String>>(emptyList())
        private set
    /** Warna model yang disorot di tampilan 3D (indeks palet). */
    var selectedColor by mutableStateOf<Int?>(null)
    /** Pengguna sudah mengubah pemetaan warna sendiri: saran otomatis tidak menimpanya. */
    private var colorSlotsManual = false
    /** Isi CFS printer aktif (dari tab Printer) untuk saran slot & warna alat; bukan bagian kunci slice. */
    var cfsInfo by mutableStateOf<CfsInfo?>(null)
        private set

    /** Isi CFS printer aktif berubah: saran slot diperbarui bila pengguna belum memetakan sendiri. */
    fun updateCfs(info: CfsInfo?) {
        if (info == cfsInfo) return
        cfsInfo = info
        if (!colorSlotsManual && colorSlots.isNotEmpty() && info?.detected == true) autoMapColors(manual = false)
    }

    /** Saran slot CFS untuk semua warna model (warna terdekat dengan isi CFS, atau berurutan 1A, 1B, …). */
    fun autoMapColors(manual: Boolean = true) {
        val m = model ?: return
        val palette = m.mesh.colors?.palette ?: return
        colorSlots = ColorMapping.suggest(palette, m.colorShares, cfsInfo, filament)
        if (manual) colorSlotsManual = false
    }

    fun setColorSlot(index: Int, slot: String) {
        val palette = model?.mesh?.colors?.palette ?: return
        val base = colorSlots.takeIf { it.size == palette.size } ?: ColorMapping.suggest(palette, model?.colorShares, cfsInfo, filament)
        colorSlots = base.toMutableList().also { it[index] = slot }
        colorSlotsManual = true
    }

    /** Nyalakan/matikan cetak multi-warna untuk model berwarna. */
    fun setMultiColor(on: Boolean) {
        if (!on) {
            colorSlots = emptyList()
            selectedColor = null
        } else {
            autoMapColors()
        }
    }

    /** Model baru dibuka: pemetaan warna dari [saved] (sesi/riwayat) bila cocok dengan palet, selain itu saran otomatis. */
    private fun resetColors(m: LoadedModel?, saved: List<String>? = null) {
        selectedColor = null
        colorSlotsManual = false
        val palette = m?.mesh?.colors?.palette
        colorSlots = when {
            palette == null -> emptyList()
            saved != null && (saved.isEmpty() || saved.size == palette.size) -> saved.also { colorSlotsManual = saved.isNotEmpty() }
            else -> ColorMapping.suggest(palette, m.colorShares, cfsInfo, filament)
        }
    }

    /** Alat G-code dari pemetaan warna saat ini (null = satu warna). */
    fun toolPlan(): ToolPlan? {
        val palette = model?.mesh?.colors?.palette ?: return null
        return ColorMapping.plan(palette, colorSlots, cfsInfo, filament)
    }
    /** Jumlah pembacaan model yang sedang berjalan (file, unduhan, atau pemulihan sesi). */
    private var activeLoads by mutableIntStateOf(0)
    val loadingModel: Boolean get() = activeLoads > 0
    var modelError by mutableStateOf<String?>(null)
        private set
    var job by mutableStateOf<SliceJob>(SliceJob.Idle)
        private set
    /**
     * Hasil slice sesi terakhir yang masih berlaku tetapi belum dibuat ulang: slicing berat ditunda sampai tab Slicer
     * dibuka ([onScreenShown]), agar tidak berebut CPU & memori dengan tab lain (mis. SolidCraft) saat aplikasi dibuka.
     */
    private var pendingSlice by mutableStateOf<SliceKey?>(null)

    private var sliceJob: Job? = null

    /**
     * Thread slicing khusus. Prioritasnya sedikit di bawah normal (nice [SLICER_NICE]) sehingga thread UI & render 3D
     * tetap didahulukan, tetapi tidak setinggi THREAD_PRIORITY_BACKGROUND: prioritas latar memindahkan thread ke grup
     * CPU latar (sering hanya inti kecil), yang membuat slicing jauh lebih lambat.
     */
    private val slicerDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            lowerSlicerPriority()
            r.run()
        }, "filatune-slicer").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** Hanya untuk uji: dipanggil di thread slicing setelah tiap pembaruan progres (boleh menahan sejenak). */
    @androidx.annotation.VisibleForTesting
    internal var progressProbe: ((SliceProgress) -> Unit)? = null

    override fun onCleared() {
        sliceJob?.cancel()
        slicerDispatcher.close()
        pendingArchive?.delete()
    }

    // ---------------------------------------------------------------- sesi tersimpan

    private val session = SlicerSession(File(app.filesDir, "slicer-session"))
    /** Semua baca/tulis sesi berurutan di satu jalur IO. */
    private val sessionIo = Dispatchers.IO.limitedParallelism(1)
    /** Mesh yang sudah tersimpan di file sesi (hanya diakses di [sessionIo]); mesh sama tidak ditulis ulang. */
    private var sessionMesh: Pair<Mesh, SlicerSession.ModelRef>? = null

    /** Keadaan yang disimpan: semua parameter, model, apakah hasil slice masih berlaku, dan pilihan tampilan. */
    private data class SessionState(
        val params: SliceParams,
        val model: LoadedModel?,
        val sliced: Boolean,
        val previewMode: PreviewMode,
        val showOverhang: Boolean,
        val simGhost: Boolean,
        val simSpeed: Int,
    )

    init {
        // Pulihkan sesi terakhir dulu, baru mulai menyimpan (agar state default tidak menimpa sesi lama).
        viewModelScope.launch {
            restoreSession()
            snapshotFlow {
                val j = job
                SessionState(
                    params = params,
                    model = model,
                    sliced = j is SliceJob.Running || (j is SliceJob.Done && j.key == key) || pendingSlice == key,
                    previewMode = previewMode,
                    showOverhang = showOverhang,
                    simGhost = simGhost,
                    simSpeed = sim.speed,
                )
            }
                .distinctUntilChanged()
                .collectLatest { s ->
                    delay(SESSION_SAVE_DELAY_MS)
                    withContext(sessionIo + NonCancellable) { persist(s) }
                }
        }
    }

    private suspend fun restoreSession() {
        val saved = withContext(sessionIo) { session.read() } ?: return
        val p = saved.params
        // Suhu kustom sudah tersimpan sendiri di UserTemps; nilai sesi tidak menimpanya.
        if (FilamentCatalog.byId(p.filamentId) != null) filamentId = p.filamentId
        filamentColor = p.filamentColor
        nozzle = p.nozzle
        option = p.option
        support = p.support
        brim = p.brim
        infillOverride = p.infill
        infillPercent = p.infillPercent
        surface = p.surface
        tune = p.tune
        val v = saved.view
        previewMode = PreviewMode.entries.firstOrNull { it.name == v.optString("previewMode") } ?: previewMode
        showOverhang = v.optBoolean("showOverhang", showOverhang)
        simGhost = v.optBoolean("simGhost", simGhost)
        sim.chooseSpeed(v.optInt("simSpeed", sim.speed).coerceIn(1, 500))
        val ref = saved.model ?: return
        if (model != null) return
        activeLoads++
        try {
            val loaded = withContext(sessionIo) {
                val mesh = session.readMesh(ref)
                sessionMesh = mesh to ref
                val source = if (ref.sourceTriangles > mesh.triangleCount) ref.sourceTriangles else mesh.triangleCount.toLong()
                LoadedModel(mesh, ref.source, Geometry.mesh(mesh), source, ref.deviation, ref.meanError)
            }
            // Pengguna sudah membuka model lain selama pemulihan: model itu yang dipakai.
            if (model == null) {
                model = loaded
                resetColors(loaded, p.colorSlots)
                scalePercent = p.scalePercent
                orientation = p.orientation
                if (saved.sliced) pendingSlice = key
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            modelError = "Model sesi terakhir tidak bisa dibuka: memori ponsel tidak cukup."
        } catch (e: Exception) {
            modelError = "Model sesi terakhir tidak bisa dibuka (${e.message ?: e.javaClass.simpleName})."
        } finally {
            activeLoads--
        }
    }

    /** Tab Slicer tampil: buat ulang hasil slice sesi terakhir bila masih berlaku (parameter & model tidak berubah). */
    fun onScreenShown() {
        val pending = pendingSlice ?: return
        pendingSlice = null
        if (pending == key && job !is SliceJob.Running) slice()
    }

    private fun persist(s: SessionState) {
        try {
            val m = s.model
            val ref = when {
                m == null -> null.also { sessionMesh = null }
                sessionMesh?.first === m.mesh -> sessionMesh!!.second.let { if (it.source == m.source) it else it.withSource(m.source) }
                else -> session.writeMesh(m.mesh, m.source, m.sourceTriangles, m.deviation, m.meanError).also { sessionMesh = m.mesh to it }
            }
            val view = JSONObject()
                .put("previewMode", s.previewMode.name)
                .put("showOverhang", s.showOverhang)
                .put("simGhost", s.simGhost)
                .put("simSpeed", s.simSpeed)
            session.write(s.params, ref, s.sliced, view)
        } catch (e: Exception) {
            // Penyimpanan penuh/gagal: dicoba lagi pada perubahan berikutnya.
        } catch (e: OutOfMemoryError) {
        }
    }

    val filament: Filament get() = FilamentCatalog.byId(filamentId) ?: FilamentCatalog.all.first()
    /** Suhu kustom pengguna untuk filamen terpilih (kosong = preset). */
    val temps: TempOverride get() = UserTemps.of(filamentId)
    /** Hasil kalibrasi yang diterapkan untuk filamen terpilih (kosong = profil apa adanya). */
    val calibration: CalibrationValues get() = UserCalibration.of(filamentId)
    /** Profil filamen tanpa penyesuaian pengguna (untuk "nilai profil" di samping pengaturan). */
    val baseProfile: ProfileResult get() = ProfileEngine.compute(filament, nozzle, option, temps)

    /** Profil filamen + penyesuaian pengguna ([tune]) + hasil kalibrasi; inilah nilai yang dipakai slicer. */
    val profile: ProfileResult
        get() = when (val p = baseProfile) {
            is ProfileResult.Ready -> p.copy(values = calibration.applyTo(tune.applyTo(p.values)))
            else -> p
        }

    /** Profil yang dipakai slicer untuk parameter [p] (dipakai untuk ringkasan riwayat hasil lama). */
    private fun profileFor(p: SliceParams): ProfileResult =
        when (val r = ProfileEngine.compute(FilamentCatalog.byId(p.filamentId) ?: FilamentCatalog.all.first(), p.nozzle, p.option, p.temps)) {
            is ProfileResult.Ready -> r.copy(values = p.calibration.applyTo(p.tune.applyTo(r.values)))
            else -> r
        }

    /** Semua pilihan saat ini (tanpa model) — disimpan di riwayat & bisa diterapkan kembali. */
    val params: SliceParams
        get() = SliceParams(filamentId, nozzle, option, temps, support, brim, infillOverride, infillPercent, surface, tune, scalePercent, orientation, calibration, colorSlots, filamentColor)

    /** Warna filamen tidak mengubah G-code, jadi mengganti warna tidak membuat hasil slice usang. */
    val key: SliceKey get() = SliceKey(model, params.copy(filamentColor = null))

    /**
     * Terapkan model & parameter dari riwayat cetak: filamen, nozzle, mode, suhu kustom, support, brim,
     * isian, permukaan, penyesuaian, skala, dan orientasi. Hasil slice lama dibuang.
     */
    /** Buka model riwayat beserta semua parameternya (termasuk skala & orientasi model itu). */
    fun applyHistory(mesh: Mesh, source: String, p: SliceParams) = restoreParams(p, LoadedModel(mesh, source, Geometry.mesh(mesh)))

    /**
     * Pakai parameter riwayat sebagai preset slicer. Tanpa [withModel], model yang sedang dibuka tetap dipakai dan
     * skala & orientasinya tidak diubah (keduanya milik model riwayat, bukan bagian preset).
     */
    fun restoreParams(p: SliceParams, withModel: LoadedModel? = null) {
        if (withModel != null) {
            model = withModel
            resetColors(withModel, p.colorSlots)
            modelError = null
            scalePercent = p.scalePercent
            orientation = p.orientation
        }
        filamentId = p.filamentId
        filamentColor = p.filamentColor
        nozzle = p.nozzle
        option = p.option
        UserTemps.set(p.filamentId, p.temps)
        // Riwayat lama tanpa data kalibrasi tidak menghapus kalibrasi yang sudah diterapkan.
        if (!p.calibration.isEmpty) UserCalibration.set(p.filamentId, p.calibration)
        support = p.support
        brim = p.brim
        infillOverride = p.infill
        infillPercent = p.infillPercent
        surface = p.surface
        tune = p.tune
        focus = null
        sliceJob?.cancel()
        sim.clear()
        job = SliceJob.Idle
    }

    /** Data riwayat dari hasil slice [done] (model & parameter saat slice itu dibuat). */
    fun historyDraft(done: SliceJob.Done): HistoryDraft? {
        val m = done.key.model ?: return null
        // Warna bukan bagian kunci slice: pakai warna pilihan saat ini (yang juga dipakai saat mencetak).
        val p = done.key.params.copy(filamentColor = filamentColor)
        val v = (profileFor(p) as? ProfileResult.Ready)?.values
        val b = m.mesh.orientedBounds(p.orientation)
        val s = p.scalePercent / 100
        val sx = b.sizeX * s; val sy = b.sizeY * s; val sz = b.sizeZ * s
        val cx = K2Pro.BUILD_X / 2.0; val cy = K2Pro.BUILD_Y / 2.0
        val st = done.result.stats
        val pattern = done.result.infillUsed
        return HistoryDraft(
            mesh = m.mesh,
            geometry = m.geometry,
            placement = MeshPlacement.of(m.mesh.bounds, b, p.orientation, s),
            bounds = floatArrayOf((cx - sx / 2).toFloat(), (cy - sy / 2).toFloat(), (cx + sx / 2).toFloat(), (cy + sy / 2).toFloat(), sz.toFloat()),
            params = p,
            summary = HistorySummary(
                filamentName = FilamentCatalog.byId(p.filamentId)?.name ?: p.filamentId,
                quality = p.option.label,
                printSeconds = st.printSeconds,
                grams = st.filamentGrams,
                layers = st.layers,
                layerHeight = v?.layerHeight ?: 0.0,
                infill = if (pattern == null) "Vase" else "${p.infillPercent ?: v?.infillPercent ?: 0}% ${pattern.label}",
                sizeX = sx, sizeY = sy, sizeZ = sz,
            ),
            gcode = done.result.gcode,
            gcodeName = done.result.fileName,
        )
    }

    /** Masukan animasi dampak 3D dari nilai yang akan dipakai slicer. */
    fun impactInput(v: ProfileValues): ImpactInput = ImpactInput(
        layerHeight = v.layerHeight,
        firstLayerHeight = v.firstLayerHeight,
        walls = v.walls,
        topLayers = v.topShellCount(),
        bottomLayers = v.bottomShellCount(),
        infill = if (v.spiralVase) null else infillOverride ?: v.infillPattern ?: InfillPattern.GRID,
        density = infillPercent ?: v.infillPercent,
        surface = surface,
        ironing = surface.ironingType(v),
        lineWidth = v.nozzle * 1.125,
        brimMm = when (brim) {
            BrimMode.OFF -> 0.0
            BrimMode.ON -> 5.0
            BrimMode.AUTO -> v.brimMm.toDouble()
        },
    )

    /** Dipanggil dari layar detail filamen: "Slice dengan profil ini". */
    fun useProfile(id: String, nozzle: Double, option: ResultOption) {
        filamentId = id
        this.nozzle = nozzle
        this.option = option
    }

    fun loadSample(id: String) {
        val s = SampleModels.byId(id) ?: return
        val mesh = s.build()
        model = LoadedModel(mesh, "Contoh: ${s.label}", Geometry.mesh(mesh))
        resetColors(model)
        modelError = null
        scalePercent = 100.0
        orientation = Orientation.NONE
    }

    /** Isi arsip yang berisi beberapa model: pengguna memilih salah satu (null = tidak ada pilihan terbuka). */
    var archiveChoices by mutableStateOf<List<ModelArchive.Entry>?>(null)
        private set

    /** Progres model yang sedang dibuka pengguna (null = tidak ada). */
    var loadProgress by mutableStateOf<ModelLoadProgress?>(null)
        private set

    private var loadJob: Job? = null

    /** Arsip yang isinya sedang ditawarkan di [archiveChoices]; dihapus setelah dipilih/dibatalkan. */
    private var pendingArchive: File? = null

    /**
     * File sementara model yang sedang dibuka (salinan file pilihan, unduhan, isi arsip). Folder per proses;
     * sisa dari proses sebelumnya (mis. aplikasi ditutup paksa saat membaca) dibersihkan di latar.
     */
    private val importRoot = File(app.cacheDir, "import")
    private val importDir = File(importRoot, IMPORT_DIR)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            importRoot.listFiles()?.forEach { if (it != importDir) it.deleteRecursively() }
        }
    }

    private fun importFile(name: String): File {
        importDir.mkdirs()
        val ext = name.substringAfterLast('.', "bin").lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
        return File(importDir, "m${importCounter.incrementAndGet()}.$ext")
    }

    /** File dari pemilih file / aplikasi lain: disalin dulu ke penyimpanan aplikasi (tanpa batas ukuran). */
    fun loadFile(uri: Uri) {
        val ctx = getApplication<Application>()
        startLoad { progress, temps ->
            var size = -1L
            val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(1)) size = c.getLong(1)
                    c.getString(0)
                } else {
                    null
                }
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "model.stl"
            val dest = importFile(name).also { temps += it }
            val free = importDir.usableSpace
            if (size > 0 && free < size + SPARE_BYTES) throw MeshFormatException(ModelArchive.noSpace(size, free))
            progress.set(ModelLoadStage.COPY, if (size > 0) 0f else -1f)
            val worker = currentCoroutineContext()[Job]
            (ctx.contentResolver.openInputStream(uri) ?: throw MeshFormatException("File tidak bisa dibuka.")).use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        worker?.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (size > 0 && done - shown > size / 100) {
                            shown = done
                            progress.set(ModelLoadStage.COPY, (done.toDouble() / size).toFloat().coerceIn(0f, 1f))
                        }
                    }
                }
            }
            name to dest
        }
    }

    /**
     * File model yang sudah diunduh ke penyimpanan aplikasi (tab Desain 3D / 3D Models): STL/3MF/OBJ, atau ZIP
     * berisi model. [file] menjadi milik view model dan dihapus setelah dibaca.
     */
    fun loadDownloaded(name: String, file: File) {
        startLoad { _, temps ->
            val own = importFile(name)
            val f = if (file.renameTo(own)) own else file
            temps += f
            name to f
        }
    }

    /** Pilih satu model dari arsip [archiveChoices] (null = batal). */
    fun chooseArchiveEntry(entry: ModelArchive.Entry?) {
        archiveChoices = null
        val archive = pendingArchive ?: return
        pendingArchive = null
        if (entry == null) {
            viewModelScope.launch(Dispatchers.IO) { archive.delete() }
            return
        }
        startLoad(entry) { _, temps ->
            temps += archive
            entry.name to archive
        }
    }

    /**
     * Buka model: [open] (di thread IO) menyiapkan file & namanya dan mencatat file sementara di `temps`, yang semuanya
     * dihapus setelah selesai (kecuali arsip yang isinya masih ditawarkan). [chosen] = model yang sudah dipilih dari
     * arsip itu. Pembacaan sebelumnya dibatalkan.
     */
    private fun startLoad(chosen: ModelArchive.Entry? = null, open: suspend (ModelLoadProgress, MutableList<File>) -> Pair<String, File>) {
        loadJob?.cancel()
        pendingArchive?.let { old -> viewModelScope.launch(Dispatchers.IO) { old.delete() } }
        pendingArchive = null
        archiveChoices = null
        modelError = null
        val progress = ModelLoadProgress()
        loadProgress = progress
        activeLoads++
        loadJob = viewModelScope.launch {
            val temps = ArrayList<File>()
            var keep: File? = null
            try {
                val (name, file) = withContext(Dispatchers.IO) { open(progress, temps) }
                val entry = chosen ?: run {
                    val entries = withContext(Dispatchers.IO) { ModelArchive.models(file, name) }
                    when {
                        entries.isEmpty() -> throw MeshFormatException("Arsip \"$name\" tidak berisi file STL, 3MF, atau OBJ.")
                        entries.size > 1 -> {
                            keep = file
                            pendingArchive = file
                            archiveChoices = entries
                            return@launch
                        }
                    }
                    entries.single()
                }
                val loaded = withContext(Dispatchers.Default) {
                    val worker = coroutineContext[Job]
                    val src = if (entry.zipName == null) file else {
                        progress.set(ModelLoadStage.EXTRACT, 0f)
                        ModelArchive.extract(file, entry, importFile(entry.name).also { temps += it }) { f ->
                            worker?.ensureActive()
                            progress.set(ModelLoadStage.EXTRACT, f)
                        }
                    }
                    // Pendamping (mis. warna .mtl untuk OBJ) dibaca langsung dari arsip; file tunggal tidak punya pendamping.
                    val resource: (String) -> java.io.InputStream? = if (entry.zipName == null) { _ -> null } else ModelArchive.resource(file, entry)
                    readModel(entry.name, src, progress, worker, resource)
                }
                model = loaded
                resetColors(loaded)
                scalePercent = 100.0
                orientation = Orientation.NONE
                job = SliceJob.Idle
            } catch (e: MeshFormatException) {
                modelError = e.message
            } catch (e: OutOfMemoryError) {
                modelError = "Memori ponsel tidak cukup untuk model ini, bahkan setelah disederhanakan. Tutup aplikasi lain lalu coba lagi."
            } catch (e: CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                val free = importDir.usableSpace
                modelError = if (free < SPARE_BYTES) "Ruang penyimpanan ponsel penuh (tersisa ${free shr 20} MB). Kosongkan sebagian lalu coba lagi."
                else "Gagal membaca file: ${e.message ?: e.javaClass.simpleName}"
            } catch (e: Exception) {
                modelError = "Gagal membaca file: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                // File sementara dihapus dulu: "selesai memuat" berarti tidak ada sisa file impor.
                val drop = temps.filter { it != keep }
                if (drop.isNotEmpty()) withContext(NonCancellable + Dispatchers.IO) { drop.forEach { it.delete() } }
                activeLoads--
                if (loadProgress === progress) loadProgress = null
            }
        }
    }

    /** Baca file model (di thread latar) beserta tampilan GPU-nya; model terlalu detail disederhanakan otomatis. */
    private fun readModel(name: String, file: File, progress: ModelLoadProgress, worker: Job?, resource: (String) -> java.io.InputStream?): LoadedModel {
        val load = MeshReader.read(file, name, resource = resource) { phase, f ->
            worker?.ensureActive()
            progress.set(if (phase == LoadPhase.READ) ModelLoadStage.READ else ModelLoadStage.SIMPLIFY, f)
        }
        progress.set(ModelLoadStage.DISPLAY, -1f)
        return LoadedModel(load.mesh, sourceName(name, load.format), Geometry.mesh(load.mesh), load.sourceTriangles, load.deviation, load.meanError)
    }

    /** Nama sumber dengan ekstensi format sebenarnya (unduhan sering bernama .bin atau tanpa ekstensi). */
    private fun sourceName(name: String, format: ModelFormat): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == format.ext) return name
        val base = if (ext.isNotEmpty() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }) name.substringBeforeLast('.') else name
        return "$base.${format.ext}"
    }

    fun rotate(axis: Axis, deg: Double) {
        orientation = orientation.rotated(axis, deg)
    }

    /** Balik model (atas jadi bawah). */
    fun flip() {
        orientation = orientation.flipped()
    }

    fun resetOrientation() {
        orientation = Orientation.NONE
    }

    /** Rebahkan sisi datar terluas ke plat (dihitung di thread latar; model besar butuh sesaat). */
    fun layFlat() {
        val m = model ?: return
        if (orienting) return
        orienting = true
        val keepZ = orientation.z
        viewModelScope.launch {
            try {
                val o = withContext(Dispatchers.Default) { Orientation.layFlat(m.mesh, keepZ) }
                if (model === m) orientation = o
            } finally {
                orienting = false
            }
        }
    }

    private var boundsCache: Triple<Mesh, Orientation, Bounds>? = null

    /** Kotak pembatas model setelah diputar (belum diskalakan); disimpan agar tidak dihitung tiap frame. */
    fun orientedBounds(): Bounds? {
        val m = model ?: return null
        val o = orientation
        boundsCache?.let { (mesh, oo, b) -> if (mesh === m.mesh && oo == o) return b }
        return m.mesh.orientedBounds(o).also { boundsCache = Triple(m.mesh, o, it) }
    }

    /** Ukuran model setelah skala & rotasi (mm). */
    fun placedSize(): Triple<Double, Double, Double>? {
        val b = orientedBounds() ?: return null
        val s = scalePercent / 100
        return Triple(b.sizeX * s, b.sizeY * s, b.sizeZ * s)
    }

    /** Penempatan untuk viewer 3D, sama persis dengan mesh yang dipotong. */
    fun placement(): MeshPlacement {
        val m = model ?: return MeshPlacement.DEFAULT
        return MeshPlacement.of(m.mesh.bounds, orientedBounds(), orientation, scalePercent / 100)
    }

    /** Skala terbesar (persen) yang masih muat di plat K2 Pro. */
    fun maxScale(): Double {
        val b = orientedBounds() ?: return 100.0
        val limit = listOf(
            (K2Pro.BUILD_X - 4) / b.sizeX.coerceAtLeast(1e-6),
            (K2Pro.BUILD_Y - 4) / b.sizeY.coerceAtLeast(1e-6),
            K2Pro.BUILD_Z / b.sizeZ.coerceAtLeast(1e-6),
        ).min()
        return (limit * 100).coerceAtMost(1000.0)
    }

    fun slice() {
        val ready = profile as? ProfileResult.Ready ?: return
        val m = model ?: return
        val settings = SliceSettings(
            profile = ready.values,
            support = support,
            brim = brim,
            infillOverride = infillOverride,
            infillPercentOverride = infillPercent,
            surface = surface,
            tune = tune,
            appVersion = BuildConfig.VERSION_NAME,
            tools = toolPlan(),
        )
        val k = key
        val scale = scalePercent
        val rot = orientation
        sliceJob?.cancel()
        sim.clear()
        val (sx, sy, sz) = placedSize() ?: Triple(20.0, 20.0, 20.0)
        val cx = K2Pro.BUILD_X / 2.0; val cy = K2Pro.BUILD_Y / 2.0
        val build = BuildGeometry((cx - sx / 2).toFloat(), (cy - sy / 2).toFloat(), (cx + sx / 2).toFloat(), (cy + sy / 2).toFloat(), sz.toFloat())
        val state = SliceProgressState(System.currentTimeMillis(), build)
        buildView.frame(k, build.bounds[0], build.bounds[1], 0f, build.bounds[3], build.bounds[4], build.bounds[5])
        job = SliceJob.Running(state)
        sliceJob = viewModelScope.launch(slicerDispatcher) {
            try {
                val placed = m.mesh.placed(scale, rot, K2Pro.BUILD_X / 2.0, K2Pro.BUILD_Y / 2.0)
                val dir = File(getApplication<Application>().cacheDir, "gcode").apply {
                    mkdirs()
                    listFiles()?.forEach { it.delete() }
                }
                var lastReport = 0L
                val result = Slicer(settings, sliceThreads(), ::lowerSlicerPriority).slice(
                    placed,
                    dir,
                    progress = { p ->
                        // Kontur & layer jadi selalu masuk ke build 3D (langsung di thread ini, tanpa state UI);
                        // state progres dibatasi ±20 pembaruan/detik.
                        p.outline?.let { build.addOutline(it) }
                        p.built?.let { build.addLayer(it, p.headX, p.headY) }
                        val now = System.nanoTime()
                        if (now - lastReport > 50_000_000L || p.fraction >= 1f) {
                            lastReport = now
                            Snapshot.withMutableSnapshot { state.update(p) }
                            progressProbe?.invoke(p)
                        }
                    },
                    cancelled = { !isActive },
                )
                Snapshot.withMutableSnapshot { state.update(SliceProgress(1f, SliceStage.PREVIEW)) }
                val paths = Geometry.toolpaths(result)
                withContext(Dispatchers.Main) {
                    previewLayer = (result.preview.size - 1).coerceAtLeast(0)
                    hiddenFeatures = emptySet()
                    job = SliceJob.Done(result, k, paths)
                }
            } catch (e: CancellationException) {
                withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) { if (job is SliceJob.Running) job = SliceJob.Idle }
                throw e
            } catch (e: SliceException) {
                withContext(Dispatchers.Main) { job = SliceJob.Failed(e.message ?: "Slicing gagal.") }
            } catch (e: OutOfMemoryError) {
                withContext(Dispatchers.Main) { job = SliceJob.Failed("Memori ponsel tidak cukup. Perkecil model atau naikkan tinggi layer.") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { job = SliceJob.Failed("Slicing gagal: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** Tombol "Print preview": buka mode preview cetak dan langsung putar. */
    fun startPrintPreview() {
        previewMode = PreviewMode.SIMULATION
        sim.playWhenReady()
    }

    fun cancelSlice() {
        sliceJob?.cancel()
        job = SliceJob.Idle
    }

    /** Salin G-code hasil ke lokasi yang dipilih pengguna (Storage Access Framework). */
    fun saveTo(uri: Uri, onDone: (String) -> Unit) {
        val done = job as? SliceJob.Done ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { out -> done.result.gcode.inputStream().use { it.copyTo(out) } }
                        ?: error("tidak bisa menulis")
                    "G-code tersimpan (${done.result.gcode.length() / 1024} KB)."
                }.getOrElse { "Gagal menyimpan: ${it.message}" }
            }
            onDone(msg)
        }
    }

    companion object {
        /** Ruang kosong yang disisakan saat menyalin file model ke penyimpanan aplikasi. */
        private const val SPARE_BYTES = 32L shl 20

        /** Folder impor proses ini (semua view model di proses yang sama memakainya bersama). */
        private val IMPORT_DIR = "p${System.currentTimeMillis()}"
        private val importCounter = java.util.concurrent.atomic.AtomicInteger()
    }
}

/** Jeda setelah perubahan terakhir sebelum sesi slicer ditulis (menggeser slider tidak menulis tiap langkah). */
private const val SESSION_SAVE_DELAY_MS = 400L

/** Nice thread slicer: di bawah UI (0) & render, tetap di grup CPU depan. */
private const val SLICER_NICE = 4

private fun lowerSlicerPriority() {
    runCatching { Process.setThreadPriority(SLICER_NICE) }
}

/** Jumlah thread pekerja slicer: sisakan inti untuk UI & render 3D, batasi agar memori tetap aman. */
private fun sliceThreads(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 6)
