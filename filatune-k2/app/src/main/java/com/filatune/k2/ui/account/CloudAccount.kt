package com.filatune.k2.ui.account

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.filatune.k2.BuildConfig
import com.filatune.k2.backend.cloud.DriveException
import com.filatune.k2.backend.cloud.DriveRest
import com.filatune.k2.backend.cloud.HistorySync
import com.filatune.k2.backend.cloud.LiveFeed
import com.filatune.k2.backend.cloud.LivePublishGate
import com.filatune.k2.backend.cloud.SyncProgress
import com.filatune.k2.backend.cloud.SyncReport
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.backend.printer.remoteGcodeName
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Akun yang sedang masuk. */
data class CloudUser(val uid: String, val email: String, val name: String?, val photoUrl: String? = null)

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(val progress: SyncProgress?) : SyncState
    data class Done(val at: Long, val report: SyncReport) : SyncState
    data class Failed(val message: String) : SyncState
}

/**
 * Akun Google aplikasi (satu per proses): login Gmail lewat Firebase Authentication, sinkron riwayat cetak ke
 * folder data aplikasi Google Drive akun itu ([HistorySync]), dan siaran status live printer lewat Firestore
 * (`users/{uid}/live/{printer}`) agar HP lain yang masuk dengan akun sama bisa menonton live print 3D.
 * Proyek Firebase-nya milik pemilik aplikasi ([BuildConfig] dari google-services.json); tanpa itu [configured] false.
 */
class CloudAccount private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("cloud-account", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val history = PrintHistory(File(app.filesDir, "history"))

    // Uji Robolectric tidak punya layanan Google Play: akun dianggap belum disiapkan.
    val configured: Boolean = BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank() &&
        !Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    /** Id pemasangan aplikasi ini (siaran live milik HP ini tidak ditampilkan sebagai "HP lain"). */
    val installId: String = prefs.getString(KEY_INSTALL, null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString(KEY_INSTALL, it).apply()
    }

    private val firebase: FirebaseApp? = if (!configured) null else try {
        FirebaseApp.getApps(app).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME } ?: FirebaseApp.initializeApp(
            app,
            FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build(),
        )
    } catch (e: Exception) {
        Log.w(TAG, "Firebase tidak bisa dimulai", e)
        null
    }
    private val auth: FirebaseAuth? = firebase?.let { FirebaseAuth.getInstance(it) }
    private val db: FirebaseFirestore? = firebase?.let { FirebaseFirestore.getInstance(it) }

    private val _user = MutableStateFlow<CloudUser?>(null)
    val user: StateFlow<CloudUser?> = _user.asStateFlow()

    private val _sync = MutableStateFlow<SyncState>(SyncState.Idle)
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    /** Izin Google Drive perlu dikonfirmasi pengguna (tampilkan [PendingIntent] ini). */
    private val _driveConsent = MutableStateFlow<PendingIntent?>(null)
    val driveConsent: StateFlow<PendingIntent?> = _driveConsent.asStateFlow()

    /** Naik setiap sinkron mengubah riwayat di HP ini (daftar riwayat dimuat ulang). */
    private val _historyVersion = MutableStateFlow(0)
    val historyVersion: StateFlow<Int> = _historyVersion.asStateFlow()

    /** Siaran live dari HP lain di akun ini yang masih aktif (hanya diisi selama ada yang menonton). */
    private val _feeds = MutableStateFlow<List<LiveFeed>>(emptyList())
    val feeds: StateFlow<List<LiveFeed>> = _feeds.asStateFlow()

    /** Popup ajakan masuk sudah ditutup ("Nanti saja"). */
    var promptDismissed: Boolean
        get() = prefs.getBoolean(KEY_PROMPT, false)
        set(v) { prefs.edit().putBoolean(KEY_PROMPT, v).apply() }

    private val syncLock = Mutex()
    private var syncJob: Job? = null
    private var periodicJob: Job? = null
    private var feedWatchers = 0
    private var feedReg: ListenerRegistration? = null
    @Volatile private var token: String? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    private val drive = DriveRest(http, token = { refresh -> driveToken(refresh) })
    private val historySync = HistorySync(history, drive, File(app.cacheDir, "cloud-sync"))

    /** Foto profil (foto Google atau pilihan pengguna) untuk ikon akun & halaman Kelola akun. */
    val photo = ProfilePhoto(app, http, scope)

    init {
        auth?.addAuthStateListener { a -> onUser(a.currentUser?.let { CloudUser(it.uid, it.email.orEmpty(), it.displayName, it.photoUrl?.toString()) }) }
    }

    private fun onUser(u: CloudUser?) {
        if (u == _user.value) return
        _user.value = u
        photo.onUser(u)
        token = null
        _driveConsent.value = null
        periodicJob?.cancel()
        restartFeedListener()
        if (u == null) {
            _sync.value = SyncState.Idle
            return
        }
        // Akun berbeda dari sinkron terakhir: penanda unggah milik akun lama tidak berlaku.
        if (prefs.getString(KEY_LAST_UID, null) != u.uid) {
            scope.launch(Dispatchers.IO) {
                history.resetCloud()
                prefs.edit().putString(KEY_LAST_UID, u.uid).apply()
            }
        }
        requestSync()
        periodicJob = scope.launch {
            while (isActive) {
                delay(PERIODIC_MS)
                requestSync()
            }
        }
    }

    // ------------------------------------------------------------------ login

    /** Popup "Masuk dengan Google" (daftar akun Gmail di HP). Mengembalikan pesan gagal, atau null bila berhasil/batal. */
    suspend fun signIn(activity: Activity): String? {
        val a = auth ?: return NOT_CONFIGURED
        val result = try {
            CredentialManager.create(activity).getCredential(
                activity,
                GetCredentialRequest.Builder()
                    .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
                    .build(),
            )
        } catch (e: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            return "Belum ada akun Google di HP ini. Tambahkan di Setelan → Akun, lalu coba lagi."
        } catch (e: GetCredentialException) {
            return "Login Google gagal: ${e.message ?: e.type}"
        }
        val c = result.credential
        if (c !is CustomCredential || c.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return "Jenis login tidak dikenal."
        }
        return try {
            val idToken = GoogleIdTokenCredential.createFrom(c.data).idToken
            a.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
            promptDismissed = true
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Login ke akun gagal: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun signOut() {
        val a = auth ?: return
        a.signOut()
        scope.launch {
            runCatching { CredentialManager.create(app).clearCredentialState(ClearCredentialStateRequest()) }
        }
    }

    /** Jumlah riwayat cetak di HP ini (yang ikut disinkronkan). */
    suspend fun historyCount(): Int = withContext(Dispatchers.IO) { runCatching { history.list().size }.getOrDefault(0) }

    // ------------------------------------------------------------------ Google Drive

    private fun driveRequest(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_APPDATA)))
        .apply { _user.value?.email?.takeIf { it.isNotBlank() }?.let { setAccount(Account(it, "com.google")) } }
        .build()

    /** Access token Drive; bila pengguna belum mengizinkan, permintaan izin disiapkan di [driveConsent]. */
    private suspend fun driveToken(refresh: Boolean): String {
        if (!refresh) token?.let { return it }
        // Token ditolak Drive (kedaluwarsa/dicabut): buang dari cache Google agar diberi yang baru.
        token?.let { old ->
            token = null
            runCatching { Identity.getAuthorizationClient(app).clearToken(ClearTokenRequest.builder().setToken(old).build()).await() }
        }
        val r: AuthorizationResult = try {
            Identity.getAuthorizationClient(app).authorize(driveRequest()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw DriveException("Izin Google Drive tidak bisa diminta: ${e.message}", cause = e)
        }
        if (r.hasResolution()) {
            _driveConsent.value = r.pendingIntent
            throw DriveException(DRIVE_CONSENT, 401)
        }
        return r.accessToken?.also { token = it } ?: throw DriveException("Google tidak memberi akses Drive")
    }

    /** Hasil layar izin Drive dari [driveConsent]. */
    fun onDriveConsent(data: Intent?) {
        _driveConsent.value = null
        val r = runCatching { Identity.getAuthorizationClient(app).getAuthorizationResultFromIntent(data) }.getOrNull()
        val t = r?.accessToken
        if (t == null) {
            _sync.value = SyncState.Failed("Akses Google Drive belum diizinkan, jadi riwayat belum bisa disinkronkan.")
            return
        }
        token = t
        requestSync()
    }

    // ------------------------------------------------------------------ sinkron riwayat

    /** Sinkronkan riwayat (setelah [delayMs], mis. menunggu beberapa simpanan berturut-turut). */
    fun requestSync(delayMs: Long = 0) {
        if (_user.value == null || db == null) return
        syncJob?.cancel()
        syncJob = scope.launch {
            if (delayMs > 0) delay(delayMs)
            syncLock.withLock {
                if (_user.value == null) return@withLock
                _sync.value = SyncState.Running(null)
                _sync.value = try {
                    val report = withContext(Dispatchers.IO) {
                        historySync.sync { p -> _sync.value = SyncState.Running(p) }
                    }
                    if (report.changedHere) _historyVersion.value++
                    SyncState.Done(System.currentTimeMillis(), report)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    SyncState.Failed(e.message ?: "Sinkron gagal.")
                }
            }
        }
    }

    // ------------------------------------------------------------------ live

    /**
     * Terbitkan status printer ke akun selama [scope] hidup: tiap detik dicek, dikirim sesuai [LivePublishGate].
     * Hanya saat ada akun dan printer tersambung.
     */
    fun publishLive(scope: CoroutineScope, printerId: () -> String, printerName: () -> String, status: StateFlow<PrinterStatus>, motion: StateFlow<MotionSample?>) {
        if (db == null) return
        scope.launch(Dispatchers.Default) {
            val gate = LivePublishGate()
            var gcodeFor: String? = null
            var gcodeRef: Pair<String?, String?> = null to null
            while (isActive) {
                delay(1_000)
                val u = _user.value ?: continue
                val s = status.value
                if (!s.connected) continue
                if (!gate.shouldSend(System.currentTimeMillis(), s)) continue
                if (s.fileName != gcodeFor) {
                    gcodeFor = s.fileName
                    gcodeRef = s.fileName?.let { historyRef(it) } ?: (null to null)
                }
                val m = motion.value
                val feed = LiveFeed(
                    key = printerId(), printerName = printerName(), device = installId, deviceName = Build.MODEL.orEmpty(),
                    status = s, x = m?.x, y = m?.y, z = m?.z, speed = m?.speed, filePosition = m?.filePosition,
                    historyId = gcodeRef.first, driveFile = gcodeRef.second, sentAt = System.currentTimeMillis(),
                )
                val doc = LiveFeed.encode(feed) + ("serverAt" to FieldValue.serverTimestamp())
                runCatching { liveCollection(u.uid)?.document(feed.key)?.set(doc, SetOptions.merge()) }
            }
        }
    }

    /** Entri riwayat (id, id file Drive) yang G-code-nya bernama [printing]. */
    private fun historyRef(printing: String): Pair<String?, String?> {
        val want = remoteGcodeName(printing).lowercase()
        val e = runCatching { history.list().firstOrNull { remoteGcodeName(it.gcodeName).lowercase() == want && it.gcodeFile.isFile } }.getOrNull()
            ?: return null to null
        return e.id to history.cloudFileId(e.id)
    }

    /** Mulai menonton siaran live akun; panggil [unwatchFeeds] saat tampilan ditutup. */
    fun watchFeeds() {
        feedWatchers++
        if (feedWatchers == 1) restartFeedListener()
    }

    fun unwatchFeeds() {
        feedWatchers = (feedWatchers - 1).coerceAtLeast(0)
        if (feedWatchers == 0) restartFeedListener()
    }

    private fun restartFeedListener() {
        feedReg?.remove()
        feedReg = null
        _feeds.value = emptyList()
        val u = _user.value ?: return
        if (feedWatchers == 0) return
        feedReg = liveCollection(u.uid)?.addSnapshotListener { snap, err ->
            if (err != null || snap == null) return@addSnapshotListener
            _feeds.value = snap.documents.mapNotNull { d ->
                LiveFeed.decode(d.id, d.data.orEmpty(), d.getTimestamp("serverAt")?.toDate()?.time)
            }
        }
    }

    private fun liveCollection(uid: String) = db?.collection("users")?.document(uid)?.collection("live")

    /**
     * G-code cetakan [feed] di HP ini (dipanggil di thread IO oleh tampilan live): dari riwayat yang sudah
     * tersinkron, atau diunduh dari akun bila entrinya belum ada.
     */
    fun gcodeFor(feed: LiveFeed, name: String): File? {
        feed.historyId?.let { id -> history.get(id)?.gcodeFile?.takeIf { it.isFile }?.let { return it } }
        val want = remoteGcodeName(name).lowercase()
        history.findGcode { remoteGcodeName(it).lowercase() == want }?.let { return it }
        val id = feed.historyId ?: return null
        val fileId = feed.driveFile ?: return null
        if (_user.value == null) return null
        return runBlocking {
            syncLock.withLock {
                history.get(id)?.gcodeFile?.takeIf { it.isFile } ?: run {
                    val work = File(app.cacheDir, "cloud-sync").apply { mkdirs() }
                    val zip = File(work, "live-$id.zip")
                    try {
                        drive.download(fileId, zip)
                        history.installBundle(id, zip, fileId).gcodeFile.takeIf { it.isFile }
                            ?.also { _historyVersion.value++ }
                    } catch (e: IOException) {
                        null
                    } finally {
                        zip.delete()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "FilaTuneCloud"
        private const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val KEY_INSTALL = "install-id"
        private const val KEY_PROMPT = "prompt-dismissed"
        private const val KEY_LAST_UID = "last-uid"
        private const val PERIODIC_MS = 10 * 60_000L
        const val NOT_CONFIGURED = "Login Google belum disiapkan di APK ini (konfigurasi Firebase belum dipasang)."
        const val DRIVE_CONSENT = "Izinkan FilaTune menyimpan riwayat di Google Drive Anda."

        @Volatile private var instance: CloudAccount? = null

        fun get(context: Context): CloudAccount = instance ?: synchronized(this) {
            instance ?: CloudAccount(context).also { instance = it }
        }
    }
}
