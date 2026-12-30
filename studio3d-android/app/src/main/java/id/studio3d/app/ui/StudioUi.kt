package id.studio3d.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Facebook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform

private val Platform.icon: ImageVector get() = when (media) {
    Media.YOUTUBE -> Icons.Filled.PlayCircle
    Media.TIKTOK -> Icons.Filled.MusicNote
    Media.INSTAGRAM -> Icons.Filled.PhotoCamera
    Media.FACEBOOK -> Icons.Filled.Facebook
}

@Composable
fun StudioUi(app: StudioApp) = StudioTheme {
    val state by app.core.state.collectAsStateWithLifecycle()
    val working by app.core.working.collectAsStateWithLifecycle()
    val secrets by app.secrets.values.collectAsStateWithLifecycle()
    val shop by app.core.shop.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { app.core.call("refreshLogin") } }
    var page by rememberSaveable { mutableStateOf("kantor") }
    BackHandler(page != "kantor") { page = if (page.startsWith("bengkel:")) "bengkel" else if (page == "bengkel") "pengaturan" else "kantor" }
    Scaffold(
        containerColor = Paper,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                @Composable fun item(key: String, label: String, icon: ImageVector, tint: Color) = NavigationBarItem(
                    selected = page == key || page.startsWith("${key}_") || (key == "kantor" && (page == "pengaturan" || page.startsWith("bengkel"))), onClick = { page = key },
                    icon = { Icon(icon, null) }, label = { Text(if (label == "Instagram") "Insta" else label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White, indicatorColor = tint, selectedTextColor = Ink, unselectedIconColor = Muted, unselectedTextColor = Muted,
                    ),
                )
                item("kantor", "Kantor", Icons.Filled.Apartment, Ink)
                for (p in Platform.entries) item(p.name, p.label, p.icon, p.color)
                item("clipper", "Clipper", Icons.Filled.ContentCut, ClipperColor)
                item("aset", "Aset 3D", Icons.Filled.ViewInAr, AssetColor)
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner)) {
            when (page) {
                "kantor" -> Office(state, working, secrets, shop.loggedIn == true || shop.gptIn == true || !shop.supported, onNote = { t -> app.core.company { it.copy(board = t) } }, onOpen = { page = it })
                "pengaturan" -> CompanySettingsPage(app, state, secrets, onBack = { page = "kantor" }, onWorkshop = { page = "bengkel" })
                "bengkel" -> WorkshopPage(app, state, onBack = { page = "pengaturan" }, onOpenModel = { page = "bengkel:$it" })
                "clipper" -> ClipperPage(app, state, working)
                "aset" -> AssetPage(app, state)
                else -> if (page.startsWith("bengkel:")) ModelEditor(app, page.removePrefix("bengkel:")) { page = "bengkel" }
                else {
                    // Channel yang baru dilepas tidak boleh tetap terbuka.
                    val p = Platform.parse(page)?.takeIf { state.has(it) } ?: Platform.YOUTUBE
                    ChannelPage(app, p, state, working, secrets) { page = it.name }
                }
            }
        }
    }
}
