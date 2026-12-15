package com.filatune.k2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.filatune.k2.ui.navigation.AppNavHost
import com.filatune.k2.ui.settings.UserTemps
import com.filatune.k2.ui.theme.FilaTuneTheme
import com.filatune.k2.ui.theme.Graphite900
import com.filatune.k2.ui.theme.Graphite950

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Graphite950.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Graphite900.toArgb()),
        )
        super.onCreate(savedInstanceState)
        UserTemps.attach(this)
        setContent { FilaTuneTheme { AppNavHost() } }
    }
}
