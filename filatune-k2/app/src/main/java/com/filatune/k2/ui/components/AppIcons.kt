package com.filatune.k2.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Ikon tumpukan layer untuk tab Slicer (24 dp, gaya Material). */
val LayersIcon: ImageVector by lazy {
    ImageVector.Builder("Layers", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 3f); lineTo(2f, 8.5f); lineTo(12f, 14f); lineTo(22f, 8.5f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(4.2f, 11.9f); lineTo(2f, 13.1f); lineTo(12f, 18.6f); lineTo(22f, 13.1f); lineTo(19.8f, 11.9f)
            lineTo(12f, 16.2f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(4.2f, 16.5f); lineTo(2f, 17.7f); lineTo(12f, 23.2f); lineTo(22f, 17.7f); lineTo(19.8f, 16.5f)
            lineTo(12f, 20.8f); close()
        }
    }.build()
}

/** Ikon Wi-Fi sederhana untuk koneksi printer. */
val WifiIcon: ImageVector by lazy {
    ImageVector.Builder("Wifi", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 20.5f); lineTo(15.2f, 16.6f)
            curveTo(13.3f, 15f, 10.7f, 15f, 8.8f, 16.6f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(5.8f, 13.3f); lineTo(7.6f, 15.4f)
            curveTo(10.1f, 13.2f, 13.9f, 13.2f, 16.4f, 15.4f); lineTo(18.2f, 13.3f)
            curveTo(14.6f, 10.2f, 9.4f, 10.2f, 5.8f, 13.3f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(2.6f, 9.6f); lineTo(4.4f, 11.7f)
            curveTo(8.8f, 7.9f, 15.2f, 7.9f, 19.6f, 11.7f); lineTo(21.4f, 9.6f)
            curveTo(16f, 4.9f, 8f, 4.9f, 2.6f, 9.6f); close()
        }
    }.build()
}
