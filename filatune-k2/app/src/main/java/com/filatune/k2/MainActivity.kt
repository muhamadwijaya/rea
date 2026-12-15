package com.filatune.k2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.filatune.k2.ui.DisplayRate
import com.filatune.k2.ui.navigation.AppNavHost
import com.filatune.k2.ui.settings.UserTemps
import com.filatune.k2.ui.theme.FilaTuneTheme
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.Navy950

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Navy950.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Navy900.toArgb()),
        )
        super.onCreate(savedInstanceState)
        UserTemps.attach(this)
        // Layar 90/120 Hz: minta mode tercepat agar animasi & viewer 3D tidak terkunci di 60 Hz.
        DisplayRate.prefer(this)
        setContent { FilaTuneTheme { AppNavHost() } }
    }
}
