package com.filatune.k2

import android.app.Application
import com.filatune.k2.backend.diag.Diagnostics

class FilaTuneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Paling awal: crash & macet sejak aplikasi mulai ikut tercatat di laporan masalah.
        Diagnostics.install(this)
    }
}
