package id.studio3d.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import id.studio3d.app.MainActivity
import id.studio3d.app.R
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Need
import id.studio3d.app.core.args
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/** Detak jantung perusahaan: tiap 15 menit, tetap jalan saat aplikasi ditutup dan setelah ponsel dinyalakan ulang. */
class CompanyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Android bisa menolak layanan latar depan dari latar belakang; pekerjaan tetap jalan dengan batas waktu sistem.
        runCatching { setForeground(getForegroundInfo()) }
        val core = (applicationContext as StudioApp).core
        // Pesanan manual menunggu putaran yang sedang berjalan, lalu mengerjakan sisanya.
        while (!core.tick()) {
            if (TAG_NOW !in tags) return Result.success()
            delay(3_000)
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo() = notice(applicationContext, 1, "Tim Studio 3D sedang bekerja", "Buka dashboard untuk melihatnya langsung")

    companion object {
        /** Notifikasi layanan latar depan, wajib supaya Android membiarkan pekerjaan panjang selesai. */
        fun notice(context: Context, id: Int, title: String, text: String): ForegroundInfo {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Tim sedang bekerja", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val note = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_note)
                .setContentTitle(title).setContentText(text).setContentIntent(open).setOngoing(true).build()
            return ForegroundInfo(id, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }

        /** Pesan yang butuh jawaban pemilik, misalnya permohonan direktur. */
        fun tell(context: Context, title: String, text: String) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(PRAYERS, "Pray for Director", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            // Tanpa izin notifikasi, pesannya tetap ada di halaman Kantor.
            manager.notify(title.hashCode(), NotificationCompat.Builder(context, PRAYERS).setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
        }

        private const val PRAYERS = "doa"
        private const val CHANNEL = "kerja"
        private const val TAG_NOW = "sekarang"
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "detak", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<CompanyWorker>(15, TimeUnit.MINUTES).setConstraints(online).build(),
            )
        }

        /** Pemilik sedang menulis catatan: direktur dipanggil setelah ia berhenti mengetik. */
        fun noted(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("catatan", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<NoteWorker>().setInitialDelay(20, TimeUnit.SECONDS).build())
        }

        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sekarang", ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<CompanyWorker>().setConstraints(online).addTag(TAG_NOW).build(),
            )
        }
    }
}

/** Dipisah dari [CompanyWorker] supaya ketikan berikutnya hanya menunda panggilannya, tidak menghentikan pekerjaan yang sedang berjalan. */
class NoteWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { CompanyWorker.runNow(applicationContext); return Result.success() }
}

/**
 * Pemasangan bengkel dan proses masuk Claude. Dijalankan sebagai layanan latar depan karena unduhannya besar, dan
 * karena Claude Code harus tetap hidup saat peramban sedang di depan.
 */
class WorkshopWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { setForeground(getForegroundInfo()) }
        (applicationContext as StudioApp).core.call("setUp", args("need" to inputData.getString(NEED)), stop = "cancelSetUp")
        return Result.success()
    }

    override suspend fun getForegroundInfo() = CompanyWorker.notice(applicationContext, 2, "Menyiapkan Bengkel 3D", "Jangan tutup paksa aplikasi sampai selesai")

    companion object {
        private const val NEED = "need"

        fun run(context: Context, need: Need) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "bengkel", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WorkshopWorker>().setInputData(workDataOf(NEED to need.name)).build(),
            )
        }

        fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork("bengkel") }
    }
}
