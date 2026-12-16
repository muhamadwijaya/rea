package com.filatune.k2.ui.printer

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.FeedPlan
import com.filatune.k2.backend.printer.FeedTarget
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.backend.printer.HostInput
import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrinterException
import com.filatune.k2.backend.printer.PrinterLink
import com.filatune.k2.backend.printer.PrinterLinks
import com.filatune.k2.backend.printer.PrinterPrefs
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.backend.printer.SavedPrinter
import com.filatune.k2.backend.printer.remoteGcodeName
import com.filatune.k2.backend.slicer.ToolSpec
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface Transfer {
    data object Idle : Transfer
    /** Sebelum unggah: menyambung dan membaca isi CFS. */
    data class Preparing(val message: String) : Transfer
    data class Uploading(val name: String, val progress: Float) : Transfer
    data class Starting(val name: String) : Transfer
    data class Finished(val message: String, val ok: Boolean) : Transfer
}

val Transfer.busy: Boolean get() = this is Transfer.Preparing || this is Transfer.Uploading || this is Transfer.Starting

/**
 * Satu printer di daftar: sambungan LAN, status, CFS, kamera, live print, dan pengiriman G-code.
 * Setiap sesi punya scope sendiri yang dibatalkan saat printer dihapus dari daftar.
 */
@Stable
class PrinterSession(
    parent: CoroutineScope,
    initial: SavedPrinter,
    private val prefs: PrinterPrefs,
    liveDir: File,
    history: PrintHistory,
    /** Mode yang terdeteksi atau dipilih → disimpan di daftar printer. */
    private val onSavedChange: (SavedPrinter) -> Unit,
    liveShown: Boolean,
    /** Akun Google: status printer ini disiarkan agar bisa ditonton dari HP lain (null = tidak). */
    cloud: com.filatune.k2.ui.account.CloudAccount? = null,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))

    var saved by mutableStateOf(initial)
        private set
    val id: String get() = saved.id
    val name: String get() = saved.name
    val host: String get() = saved.host
    /** Null = deteksi otomatis. */
    val protocolChoice: PrinterProtocol? get() = saved.protocol
    val hostValid: Boolean get() = HostInput.parse(host) != null

    var connecting by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var transfer by mutableStateOf<Transfer>(Transfer.Idle)
        private set

    private val linkFlow = MutableStateFlow<PrinterLink?>(null)
    val link: PrinterLink? get() = linkFlow.value

    @OptIn(ExperimentalCoroutinesApi::class)
    val status: StateFlow<PrinterStatus> = linkFlow
        .flatMapLatest { it?.status ?: flowOf(PrinterStatus()) }
        .stateIn(scope, SharingStarted.Eagerly, PrinterStatus())

    /** Isi CFS dari printer yang terhubung (null = belum terbaca / tidak didukung). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val cfs: StateFlow<CfsInfo?> = linkFlow
        .flatMapLatest { it?.cfs ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    var source by mutableStateOf(prefs.source)
        private set
    var cfsRefreshing by mutableStateOf(false)
        private set

    private var transferJob: Job? = null

    /** Kamera printer (WebRTC bawaan K2 atau MJPEG), memakai alamat printer ini. */
    val camera = CameraController(scope, prefs, PrinterLinks.client)

    /** Posisi nozzle & kecepatan (beberapa kali per detik saat mencetak). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val motion: StateFlow<MotionSample?> = linkFlow
        .flatMapLatest { it?.motion ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Tampilan cetak live 3D (jalur + printhead mengikuti printer). G-code disimpan di penyimpanan aplikasi
     * (bukan cache) agar cetakan yang sedang berjalan langsung tampil lagi setelah aplikasi dibuka ulang.
     */
    val live = LivePrintController(
        scope,
        liveDir,
        status,
        motion,
        link = { linkFlow.value },
        local = { name ->
            val want = remoteGcodeName(name).lowercase()
            history.findGcode { remoteGcodeName(it).lowercase() == want }
        },
        shown = liveShown,
    )

    init {
        cloud?.publishLive(scope, { id }, { name }, status, motion)
    }

    /** Keterangan sambung otomatis saat aplikasi dibuka (null = tidak sedang mencoba). */
    var autoNote by mutableStateOf<String?>(null)
        private set
    private var autoJob: Job? = null
    private var appVisible = true

    init {
        // Printer tersambung → kamera langsung dinyalakan (bisa dimatikan di panel kamera).
        scope.launch {
            status.map { it.connected }.distinctUntilChanged().collect { connected ->
                val l = linkFlow.value
                if (connected && l != null) camera.onPrinterConnected(l.host)
            }
        }
        // Printer yang pernah disambung dihubungkan lagi otomatis: status, live 3D, dan kamera langsung tersedia.
        if (prefs.autoConnect && hostValid) startAutoConnect()
    }

    /** Nama/alamat/mode/foto diubah dari daftar. Alamat atau mode berbeda → sambungan lama diputus. */
    fun update(p: SavedPrinter) {
        val reconnect = p.host != saved.host || p.protocol != saved.protocol
        saved = p
        if (reconnect) {
            drop()
            error = null
            if (prefs.autoConnect && hostValid) startAutoConnect()
        }
    }

    /** Aplikasi terlihat / ke latar belakang (dari activity). */
    fun onAppVisible(visible: Boolean) {
        appVisible = visible
        camera.onAppVisible(visible)
        if (!visible) {
            // Tidak mencoba menyambung terus-menerus di latar belakang.
            if (linkFlow.value == null) {
                autoJob?.cancel()
                autoNote = null
            }
        } else if (prefs.autoConnect && hostValid && linkFlow.value == null && autoJob?.isActive != true && !connecting) {
            startAutoConnect()
        }
    }

    private fun startAutoConnect() {
        autoJob?.cancel()
        autoJob = scope.launch {
            var wait = AUTO_RETRY_FIRST_MS
            while (isActive && appVisible) {
                val h = host.trim()
                if (HostInput.parse(h) == null) break
                if (connecting) {
                    delay(1_000)
                    continue
                }
                autoNote = "Menyambung otomatis ke $h…"
                connecting = true
                try {
                    ensureConnected(h)
                    error = null
                    break
                } catch (e: PrinterException) {
                    autoNote = "Printer di $h belum menjawab. Mencoba lagi dalam ${wait / 1000} detik…"
                } finally {
                    connecting = false
                }
                delay(wait)
                wait = (wait * 2).coerceAtMost(AUTO_RETRY_MAX_MS)
            }
            autoNote = null
        }
    }

    fun chooseSource(s: FilamentSource) {
        source = s
        prefs.source = s
    }

    fun refreshCfs() {
        val l = linkFlow.value ?: return
        if (cfsRefreshing) return
        cfsRefreshing = true
        scope.launch {
            try {
                l.refreshCfs()
            } finally {
                cfsRefreshing = false
            }
        }
    }

    /**
     * Rencana sumber filamen dengan data CFS yang sudah diketahui (pratinjau di dialog).
     * [tools] (≥ 2) = G-code multi-warna: setiap alat ke slot CFS hasil pemetaan warna di Slicer.
     * [color] = warna filamen pilihan untuk cetak satu warna ("#RRGGBB", null = bebas).
     */
    fun plan(filament: Filament?, tools: List<ToolSpec> = emptyList(), color: String? = null): FeedPlan {
        val l = linkFlow.value
        if (tools.size > 1) {
            if (l != null && l.protocol == PrinterProtocol.MOONRAKER) {
                return FeedPlan.Blocked("Cetak multi-warna hanya didukung lewat sambungan Creality (CFS), bukan mode Moonraker.")
            }
            return FilamentRouting.planTools(tools, cfs.value, filament)
        }
        if (l != null && l.protocol == PrinterProtocol.MOONRAKER) {
            return FeedPlan.Ready(FeedTarget.SpoolHolder, "Mode Moonraker: filamen mengikuti pengaturan printer (alat T0).")
        }
        return FilamentRouting.plan(source, cfs.value, filament, color)
    }

    fun connect() {
        if (connecting) return
        val h = host.trim()
        if (HostInput.parse(h) == null) {
            error = "Alamat tidak valid. Contoh: 192.168.1.50"
            return
        }
        prefs.autoConnect = true
        autoJob?.cancel()
        autoNote = null
        connecting = true
        error = null
        scope.launch {
            try {
                ensureConnected(h)
            } catch (e: PrinterException) {
                error = e.message
            } finally {
                connecting = false
            }
        }
    }

    private suspend fun ensureConnected(h: String = host.trim()): PrinterLink {
        linkFlow.value?.let { l -> if (l.host == HostInput.parse(h)?.host && l.status.value.connected) return l }
        linkFlow.value?.close()
        linkFlow.value = null
        val choice = protocolChoice
        val l = if (choice == null) PrinterLinks.detect(h) else PrinterLinks.create(choice, h).also {
            try {
                it.connect()
            } catch (e: PrinterException) {
                it.close(); throw e
            }
        }
        if (h != host.trim() || choice != protocolChoice) {
            // Alamat/mode diubah selama menyambung: sambungan lama tidak dipakai.
            l.close()
            throw PrinterException("Alamat printer diubah saat menyambung.")
        }
        linkFlow.value = l
        if (choice == null) {
            // Simpan mode yang terdeteksi agar sambungan berikutnya langsung.
            saved = saved.copy(protocol = l.protocol)
            onSavedChange(saved)
        }
        return l
    }

    /** Diputus pengguna: aplikasi tidak lagi menyambung otomatis saat dibuka. */
    fun disconnect() {
        prefs.autoConnect = false
        drop()
    }

    private fun drop() {
        autoJob?.cancel()
        autoNote = null
        transferJob?.cancel()
        linkFlow.value?.close()
        linkFlow.value = null
        transfer = Transfer.Idle
        camera.onPrinterDisconnected()
    }

    fun chooseProtocol(p: PrinterProtocol?) {
        if (p == protocolChoice) return
        saved = saved.copy(protocol = p)
        onSavedChange(saved)
        drop()
    }

    /**
     * Unggah G-code lalu (opsional) mulai cetak. Sebelum mengunggah untuk dicetak, isi CFS dibaca
     * ulang: slot yang cocok dipakai, tanpa CFS → spool holder, tidak cocok → dibatalkan dengan pesan.
     * [onStarted] dipanggil sekali setelah perintah cetak terkirim ke printer (mis. untuk menyimpan riwayat).
     */
    fun send(
        file: File,
        name: String,
        print: Boolean,
        filament: Filament? = null,
        tools: List<ToolSpec> = emptyList(),
        color: String? = null,
        onStarted: (() -> Unit)? = null,
    ) {
        if (transfer.busy) return
        transferJob = scope.launch {
            try {
                if (!hostValid) throw PrinterException("Alamat IP ${saved.name} tidak valid. Ubah di daftar printer.")
                transfer = Transfer.Preparing("Menyambung ke printer…")
                val l = ensureConnected()
                var plan: FeedPlan.Ready? = null
                if (print) {
                    if (l.protocol == PrinterProtocol.CREALITY) {
                        transfer = Transfer.Preparing("Membaca isi CFS…")
                        cfsRefreshing = true
                        try { l.refreshCfs() } finally { cfsRefreshing = false }
                    }
                    when (val p = plan(filament, tools, color)) {
                        is FeedPlan.Blocked -> {
                            transfer = Transfer.Finished("Belum dikirim. ${p.summary}", false)
                            return@launch
                        }
                        is FeedPlan.Ready -> plan = p
                    }
                }
                transfer = Transfer.Uploading(name, 0f)
                val remote = l.upload(file, name) { p -> transfer = Transfer.Uploading(name, p) }
                live.remember(file, remote)
                if (!print) {
                    transfer = Transfer.Finished("$remote terunggah ke printer. Mulai cetak dari layar printer bila siap.", true)
                    return@launch
                }
                transfer = Transfer.Starting(remote)
                val feed = plan?.target ?: FeedTarget.SpoolHolder
                val res = l.startPrint(remote, feed)
                onStarted?.invoke()
                transfer = if (res.confirmed) {
                    Transfer.Finished("Printer mulai mencetak $remote. ${plan?.summary ?: ""}".trim(), true)
                } else {
                    Transfer.Finished(
                        "$remote terunggah dan perintah cetak terkirim, tetapi printer belum melaporkan status mencetak. " +
                            "Periksa layar printer; bila belum mulai, pilih file itu dari daftar file printer.",
                        false,
                    )
                }
            } catch (e: PrinterException) {
                transfer = Transfer.Finished(e.message ?: "Gagal mengirim.", false)
            } catch (e: CancellationException) {
                transfer = Transfer.Idle
                throw e
            } catch (e: Exception) {
                transfer = Transfer.Finished("Gagal mengirim: ${e.message ?: e.javaClass.simpleName}", false)
            }
        }
    }

    fun clearTransfer() {
        if (transfer is Transfer.Finished) transfer = Transfer.Idle
    }

    private fun control(action: suspend PrinterLink.() -> Unit) {
        val l = linkFlow.value ?: return
        scope.launch {
            try {
                l.action()
                error = null
            } catch (e: PrinterException) {
                error = e.message
            }
        }
    }

    fun pause() = control { pause() }
    fun resume() = control { resume() }
    fun stop() = control { stop() }
    fun setLight(on: Boolean) = control { setLight(on) }

    /** Printer dihapus dari daftar / aplikasi ditutup: sambungan, kamera, dan semua tugas dihentikan. */
    fun close() {
        camera.stop()
        linkFlow.value?.close()
        linkFlow.value = null
        scope.cancel()
    }

    private companion object {
        const val AUTO_RETRY_FIRST_MS = 5_000L
        const val AUTO_RETRY_MAX_MS = 60_000L
    }
}
