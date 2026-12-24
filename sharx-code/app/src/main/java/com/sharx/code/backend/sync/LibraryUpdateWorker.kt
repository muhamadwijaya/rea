package com.sharx.code.backend.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sharx.code.SharxApp
import java.util.concurrent.TimeUnit

/** Worker harian: memperbarui library & materi lewat Google AI Studio (Gemini). */
class LibraryUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val services = (applicationContext as SharxApp).services
        if (!services.settings.current.hasApiKey || !services.settings.current.autoUpdate) return Result.success()
        val report = services.repository.autoUpdate()
        return when {
            report.ok -> Result.success()
            // Kuota/jaringan bermasalah: coba lagi nanti dengan backoff, maksimal 3 kali.
            runAttemptCount < 3 -> Result.retry()
            else -> Result.failure()
        }
    }
}

object UpdateScheduler {
    private const val WORK_NAME = "sharx-auto-update"

    fun apply(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<LibraryUpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setInitialDelay(15, TimeUnit.MINUTES)
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
