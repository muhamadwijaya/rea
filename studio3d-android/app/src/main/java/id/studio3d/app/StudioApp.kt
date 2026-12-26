package id.studio3d.app

import android.app.Application
import android.os.Build
import id.studio3d.app.core.Core
import id.studio3d.app.core.KeystoreSecrets
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64

open class StudioApp : Application() {
    val secrets by lazy { KeystoreSecrets(this) }
    val phone by lazy { Phone(this) }
    /** Seluruh alur kerja ada di sini; sisanya di Kotlin hanya layar dan perangkat keras ponsel. */
    val core by lazy {
        val natives = applicationInfo.nativeLibraryDir.orEmpty()
        Core(args("files" to filesDir.path, "natives" to natives, "arm" to (Build.SUPPORTED_64_BIT_ABIS.firstOrNull() == "arm64-v8a"), "ca" to extraCa()), phone::on)
    }

    /** Build debug memakai gudang sertifikat Android, termasuk yang ditambahkan pengguna, untuk server uji. */
    private fun extraCa(): String? = if (!BuildConfig.DEBUG) null else runCatching {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        store.aliases().toList().joinToString("") { a ->
            "-----BEGIN CERTIFICATE-----\n${Base64.getMimeEncoder().encodeToString((store.getCertificate(a) as X509Certificate).encoded)}\n-----END CERTIFICATE-----\n"
        }.ifEmpty { null }
    }.getOrNull()

    /** Folder kerja bengkel: satu folder per video, berisi model buatan Claude. */
    val models get() = File(filesDir, "bengkel/kerja")

    override fun onCreate() {
        super.onCreate()
        // Proses render hanya menggambar; perusahaannya cukup satu, di proses utama.
        if (Build.VERSION.SDK_INT >= 28 && getProcessName() != packageName) return
        if (Build.VERSION.SDK_INT < 28 && File("/proc/self/cmdline").readText().substringBefore('\u0000') != packageName) return
        Recovery.arm(this)
        startHeartbeat()
        Recovery.resume(this)
    }

    protected open fun startHeartbeat() = CompanyWorker.schedule(this)
}
