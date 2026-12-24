package com.filatune.k2

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
        incoming = modelUri(intent)
        setContent { FilaTuneTheme { AppNavHost(incoming = incoming, onIncomingHandled = { incoming = null }) } }
    }

    /** File model yang dibuka/dibagikan dari aplikasi lain; diteruskan ke Slicer. */
    private var incoming by mutableStateOf<Uri?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        modelUri(intent)?.let { incoming = it }
    }

    private fun modelUri(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }
}
