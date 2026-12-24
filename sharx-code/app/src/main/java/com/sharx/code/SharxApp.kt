package com.sharx.code

import android.app.Application
import androidx.work.Configuration
import com.sharx.code.backend.Services
import com.sharx.code.backend.sync.UpdateScheduler

class SharxApp : Application(), Configuration.Provider {
    lateinit var services: Services
        private set

    /** WorkManager dibuat saat pertama dipakai (inisialisasi otomatis dimatikan di manifest). */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        services = Services(this)
        val settings = services.settings.current
        UpdateScheduler.apply(this, settings.autoUpdate && settings.hasApiKey)
    }
}
