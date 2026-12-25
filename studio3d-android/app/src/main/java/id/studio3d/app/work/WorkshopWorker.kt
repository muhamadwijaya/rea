package id.studio3d.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import id.studio3d.app.StudioApp
import id.studio3d.app.workshop.Need

/**
 * Pemasangan bengkel dan proses masuk Claude. Dijalankan sebagai layanan latar depan karena unduhannya besar, dan
 * karena Claude Code harus tetap hidup saat peramban sedang di depan.
 */
class WorkshopWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { setForeground(getForegroundInfo()) }
        (applicationContext as StudioApp).workshop.setUp(Need.valueOf(inputData.getString(NEED)!!))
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
