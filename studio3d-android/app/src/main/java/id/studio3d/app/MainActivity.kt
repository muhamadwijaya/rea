package id.studio3d.app

import androidx.activity.SystemBarStyle
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import id.studio3d.app.ui.StudioUi
import id.studio3d.app.work.SheetWatch

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tampilannya selalu gelap, jadi jam dan baterai di bilah status selalu putih.
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT); enableEdgeToEdge(clear, clear)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        // Layar 120 Hz dipakai sepenuhnya; banyak ponsel menjalankan aplikasi di 60 Hz bila tidak diminta.
        @Suppress("DEPRECATION") val screen = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
        screen?.let { d -> d.supportedModes.filter { it.physicalWidth == d.mode.physicalWidth && it.physicalHeight == d.mode.physicalHeight }.maxByOrNull { it.refreshRate } }
            ?.let { m -> window.attributes = window.attributes.apply { preferredDisplayModeId = m.modeId } }
        SheetWatch.start(application as StudioApp)
        setContent { StudioUi(application as StudioApp) }
    }
}
