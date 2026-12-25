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
import id.studio3d.app.MainActivity
import id.studio3d.app.R
import id.studio3d.app.StudioApp
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/** Detak jantung perusahaan: tiap 15 menit, tetap jalan saat aplikasi ditutup dan setelah ponsel dinyalakan ulang. */
class CompanyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Android bisa menolak layanan latar depan dari latar belakang; pekerjaan tetap jalan dengan batas waktu sistem.
        runCatching { setForeground(getForegroundInfo()) }
        val company = (applicationContext as StudioApp).company
        // Pesanan manual menunggu putaran yang sedang berjalan, lalu mengerjakan sisanya.
        while (!company.tick()) {
            if (TAG_NOW !in tags) return Result.success()
            delay(3_000)
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Tim sedang bekerja", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_note)
            .setContentTitle("Tim Studio 3D sedang bekerja").setContentText("Buka dashboard untuk melihatnya langsung")
            .setContentIntent(open).setOngoing(true).build()
        return ForegroundInfo(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val CHANNEL = "kerja"
        private const val TAG_NOW = "sekarang"
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "detak", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<CompanyWorker>(15, TimeUnit.MINUTES).setConstraints(online).build(),
            )
        }

        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sekarang", ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<CompanyWorker>().setConstraints(online).addTag(TAG_NOW).build(),
            )
        }
    }
}
