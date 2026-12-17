package com.filatune.k2.ui.calibration

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.filatune.k2.BuildConfig
import com.filatune.k2.backend.calibration.Calibration
import com.filatune.k2.backend.calibration.CalibrationPrint
import com.filatune.k2.backend.calibration.CalibrationRange
import com.filatune.k2.backend.calibration.CalibrationTest
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.slicer.SliceException
import com.filatune.k2.ui.settings.UserCalibration
import com.filatune.k2.ui.settings.UserTemps
import com.filatune.k2.ui.viewer.Geometry
import com.filatune.k2.ui.viewer.ToolpathGeometry
import com.filatune.k2.ui.viewer.ViewerController
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CalibrationJob {
    data object Idle : CalibrationJob
    data object Running : CalibrationJob
    class Done(val print: CalibrationPrint, val paths: ToolpathGeometry, val filamentId: String, val values: ProfileValues) : CalibrationJob
    data class Failed(val message: String) : CalibrationJob
}

/**
 * Menu kalibrasi opsional: pilih uji, atur rentang, buat G-code, cetak, lalu terapkan nilai terbaik ke filamen.
 * Tidak ada yang berubah di slicer sampai pengguna menekan "Terapkan".
 */
class CalibrationViewModel(app: Application) : AndroidViewModel(app) {
    init {
        UserTemps.attach(app)
        UserCalibration.attach(app)
    }

    var test by mutableStateOf<CalibrationTest?>(null)
        private set
    var range by mutableStateOf<CalibrationRange?>(null)
    var job by mutableStateOf<CalibrationJob>(CalibrationJob.Idle)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    /** Pita/nilai yang dipilih pengguna sebagai hasil terbaik. */
    var chosen by mutableStateOf<Int?>(null)
    var message by mutableStateOf<String?>(null)
    val view = ViewerController()

    private var work: Job? = null

    fun select(t: CalibrationTest?, values: ProfileValues?) {
        if (t == test) return
        work?.cancel()
        test = t
        range = if (t != null && values != null) Calibration.defaults(t, values) else null
        job = CalibrationJob.Idle
        chosen = null
        message = null
    }

    fun resetRange(values: ProfileValues) {
        val t = test ?: return
        range = Calibration.defaults(t, values)
    }

    fun generate(filamentId: String, values: ProfileValues) {
        val t = test ?: return
        val r = range ?: return
        Calibration.validate(t, r)?.let { job = CalibrationJob.Failed(it); return }
        work?.cancel()
        job = CalibrationJob.Running
        progress = 0f
        chosen = null
        message = null
        val dir = File(getApplication<Application>().cacheDir, "calibration").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        work = viewModelScope.launch {
            try {
                val (print, paths) = withContext(Dispatchers.Default) {
                    val p = Calibration.generate(t, r, values, dir, BuildConfig.VERSION_NAME, progress = { progress = it.fraction }, cancelled = { !isActive })
                    p to Geometry.toolpaths(p.result)
                }
                view.frame(paths, paths.minX, paths.minY, 0f, paths.maxX, paths.maxY, paths.maxZ)
                job = CalibrationJob.Done(print, paths, filamentId, values)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SliceException) {
                job = CalibrationJob.Failed(e.message ?: "G-code kalibrasi gagal dibuat.")
            } catch (e: OutOfMemoryError) {
                job = CalibrationJob.Failed("Memori ponsel tidak cukup.")
            } catch (e: Exception) {
                job = CalibrationJob.Failed("G-code kalibrasi gagal dibuat: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Terapkan nilai pita [chosen] ke filamen hasil uji (suhu → suhu kustom; lainnya → hasil kalibrasi). */
    fun apply() {
        val done = job as? CalibrationJob.Done ?: return
        val k = chosen ?: return
        val band = done.print.bands.getOrNull(k) ?: return
        val id = done.filamentId
        val v = done.values
        val now = UserCalibration.of(id)
        when (done.print.test) {
            CalibrationTest.TEMPERATURE -> {
                val t = band.value.roundToInt()
                UserTemps.set(id, UserTemps.of(id).copy(nozzle = t))
            }
            CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE -> UserCalibration.set(id, now.copy(flowRatio = Calibration.flowFrom(v, band.value)))
            CalibrationTest.PA_TOWER, CalibrationTest.PA_LINE -> UserCalibration.set(id, now.copy(pressureAdvance = band.value))
            CalibrationTest.RETRACTION -> UserCalibration.set(id, now.copy(retractLength = band.value))
            CalibrationTest.MAX_FLOW -> UserCalibration.set(id, now.copy(maxVolumetricSpeed = Math.round(band.value * 0.9 * 10) / 10.0))
            CalibrationTest.VFA -> UserCalibration.set(id, now.copy(maxWallSpeed = band.value.roundToInt()))
        }
        message = "Diterapkan: ${Calibration.describeApply(done.print.test, band.value, v)}. Slicer memakai nilai ini untuk filamen tersebut."
    }

    fun clearCalibration(filamentId: String) {
        UserCalibration.set(filamentId, com.filatune.k2.backend.model.CalibrationValues.NONE)
        message = "Hasil kalibrasi dihapus; slicer kembali memakai profil filamen."
    }

    fun saveGcode(uri: Uri) {
        val done = job as? CalibrationJob.Done ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { out -> done.print.result.gcode.inputStream().use { it.copyTo(out) } }
                        ?: error("tidak bisa menulis")
                    "G-code kalibrasi tersimpan."
                }.getOrElse { "Gagal menyimpan: ${it.message}" }
            }
        }
    }
}
