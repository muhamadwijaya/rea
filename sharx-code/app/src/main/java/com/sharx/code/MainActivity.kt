package com.sharx.code

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.sharx.code.ui.navigation.SharxNavHost
import com.sharx.code.ui.theme.Navy900
import com.sharx.code.ui.theme.Navy950
import com.sharx.code.ui.theme.SharxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Navy950.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Navy900.toArgb()),
        )
        super.onCreate(savedInstanceState)
        setContent { SharxTheme { SharxNavHost() } }
    }
}
