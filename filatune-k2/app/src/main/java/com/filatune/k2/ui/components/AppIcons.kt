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

/** Ikon layar penuh (empat sudut). */
val FullscreenIcon: ImageVector by lazy {
    ImageVector.Builder("Fullscreen", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 3f); lineTo(10f, 3f); lineTo(10f, 5.5f); lineTo(5.5f, 5.5f); lineTo(5.5f, 10f); lineTo(3f, 10f); close()
            moveTo(14f, 3f); lineTo(21f, 3f); lineTo(21f, 10f); lineTo(18.5f, 10f); lineTo(18.5f, 5.5f); lineTo(14f, 5.5f); close()
            moveTo(3f, 14f); lineTo(5.5f, 14f); lineTo(5.5f, 18.5f); lineTo(10f, 18.5f); lineTo(10f, 21f); lineTo(3f, 21f); close()
            moveTo(18.5f, 14f); lineTo(21f, 14f); lineTo(21f, 21f); lineTo(14f, 21f); lineTo(14f, 18.5f); lineTo(18.5f, 18.5f); close()
        }
    }.build()
}

/** Ikon kamera video untuk siaran kamera printer. */
val VideoCamIcon: ImageVector by lazy {
    ImageVector.Builder("VideoCam", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 6f); lineTo(15f, 6f); curveTo(16.1f, 6f, 17f, 6.9f, 17f, 8f); lineTo(17f, 10.5f); lineTo(21f, 7.5f)
            lineTo(21f, 16.5f); lineTo(17f, 13.5f); lineTo(17f, 16f); curveTo(17f, 17.1f, 16.1f, 18f, 15f, 18f); lineTo(3f, 18f)
            curveTo(1.9f, 18f, 1f, 17.1f, 1f, 16f); lineTo(1f, 8f); curveTo(1f, 6.9f, 1.9f, 6f, 3f, 6f); close()
        }
    }.build()
}

/** Ikon spool filamen (CFS / spool holder). */
val SpoolIcon: ImageVector by lazy {
    ImageVector.Builder("Spool", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
            moveTo(12f, 2f); curveTo(17.5f, 2f, 22f, 6.5f, 22f, 12f); curveTo(22f, 17.5f, 17.5f, 22f, 12f, 22f)
            curveTo(6.5f, 22f, 2f, 17.5f, 2f, 12f); curveTo(2f, 6.5f, 6.5f, 2f, 12f, 2f); close()
            moveTo(12f, 9f); curveTo(10.3f, 9f, 9f, 10.3f, 9f, 12f); curveTo(9f, 13.7f, 10.3f, 15f, 12f, 15f)
            curveTo(13.7f, 15f, 15f, 13.7f, 15f, 12f); curveTo(15f, 10.3f, 13.7f, 9f, 12f, 9f); close()
        }
    }.build()
}

/** Ikon putar (segitiga). */
val PlayIcon: ImageVector by lazy {
    ImageVector.Builder("Play", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) { moveTo(7f, 4.5f); lineTo(20f, 12f); lineTo(7f, 19.5f); close() }
    }.build()
}

/** Ikon jeda (dua batang). */
val PauseIcon: ImageVector by lazy {
    ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 4.5f); lineTo(10f, 4.5f); lineTo(10f, 19.5f); lineTo(6f, 19.5f); close()
            moveTo(14f, 4.5f); lineTo(18f, 4.5f); lineTo(18f, 19.5f); lineTo(14f, 19.5f); close()
        }
    }.build()
}

/** Ikon kubus isometrik dengan pensil (tab Desain 3D). */
val DesignIcon: ImageVector by lazy {
    ImageVector.Builder("Design3D", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
            // Kubus.
            moveTo(10f, 2f); lineTo(18f, 6.3f); lineTo(18f, 11f); lineTo(16f, 13f); lineTo(16f, 7.6f); lineTo(10f, 4.4f)
            lineTo(4f, 7.6f); lineTo(4f, 15.4f); lineTo(10f, 18.6f); lineTo(11.2f, 18f); lineTo(10.6f, 20.7f); lineTo(10f, 21f)
            lineTo(2f, 16.7f); lineTo(2f, 6.3f); close()
            moveTo(5.5f, 8.5f); lineTo(10f, 11f); lineTo(14.5f, 8.5f); lineTo(14.5f, 10.4f); lineTo(11f, 12.3f); lineTo(11f, 16.7f)
            lineTo(9f, 15.6f); lineTo(9f, 12.3f); lineTo(5.5f, 10.4f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            // Pensil miring.
            moveTo(19.6f, 11.6f); lineTo(22.4f, 14.4f); lineTo(15.4f, 21.4f); lineTo(12f, 22.2f); lineTo(12.6f, 18.6f); close()
        }
    }.build()
}

/** Ikon kubus dengan panah unduh (tab 3D Models). */
val ModelsIcon: ImageVector by lazy {
    ImageVector.Builder("Models3D", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
            moveTo(12f, 1.5f); lineTo(21f, 6.3f); lineTo(21f, 13f); lineTo(19f, 13f); lineTo(19f, 7.6f); lineTo(12f, 3.9f)
            lineTo(5f, 7.6f); lineTo(5f, 16.4f); lineTo(10f, 19.1f); lineTo(10f, 21.4f); lineTo(3f, 17.7f); lineTo(3f, 6.3f); close()
            moveTo(6.5f, 8.6f); lineTo(12f, 11.5f); lineTo(17.5f, 8.6f); lineTo(17.5f, 10.6f); lineTo(13f, 13f); lineTo(13f, 14f)
            lineTo(11f, 14f); lineTo(11f, 13f); lineTo(6.5f, 10.6f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            // Panah unduh.
            moveTo(15f, 13.5f); lineTo(19f, 13.5f); lineTo(19f, 17.5f); lineTo(21.5f, 17.5f); lineTo(17f, 22.5f); lineTo(12.5f, 17.5f)
            lineTo(15f, 17.5f); close()
        }
    }.build()
}
