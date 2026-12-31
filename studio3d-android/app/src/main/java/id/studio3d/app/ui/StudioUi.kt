package id.studio3d.app.ui

import androidx.compose.material.icons.filled.Dashboard
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Facebook
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker

private val Platform.icon: ImageVector get() = when (media) {
    Media.YOUTUBE -> Icons.Outlined.SmartDisplay
    Media.TIKTOK -> Icons.Filled.MusicNote
    Media.INSTAGRAM -> Icons.Outlined.PhotoCamera
    Media.FACEBOOK -> Icons.Filled.Facebook
}

/** Menyalakan atau mematikan semua kantor. Yang tadinya menyala diingat, supaya menyalakannya lagi tidak membangunkan channel lain. */
private fun power(app: StudioApp, state: AppState, on: Boolean) {
    val kept = app.getSharedPreferences("tampilan", Context.MODE_PRIVATE)
    if (!on) kept.edit().putStringSet("menyala", state.channels.filter { it.settings.enabled }.map { it.platform.name }.toSet()).apply()
    val back = kept.getStringSet("menyala", null).orEmpty().mapNotNull(Platform::parse).filter(state::has).ifEmpty { listOf(Platform.YOUTUBE) }
    for (c in state.channels) if (if (on) c.platform in back else c.settings.enabled) app.core.channel(c.platform) { it.copy(enabled = on) }
    if (on) CompanyWorker.runNow(app)
}

/** Alamat halaman: namanya, lalu nomor tab setelah tanda pagar. */
@Composable
fun StudioUi(app: StudioApp) = StudioTheme {
    val state by app.core.state.collectAsStateWithLifecycle()
    val working by app.core.working.collectAsStateWithLifecycle()
    val secrets by app.secrets.values.collectAsStateWithLifecycle()
    val shop by app.core.shop.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { app.core.call("refreshLogin") } }
    var page by rememberSaveable { mutableStateOf("kantor") }; var visit by rememberSaveable { mutableIntStateOf(0) }; var adding by rememberSaveable { mutableStateOf(false) }
    fun open(to: String) { page = to; visit++ }
    val name = page.substringBefore('#'); val tab = page.substringAfter('#', "0").toIntOrNull() ?: 0
    BackHandler(page != "kantor") { open(if (page.startsWith("bengkel:")) "bengkel" else if (page == "bengkel") "kantor#4" else "kantor") }
    Scaffold(
        Modifier.night(), containerColor = Color.Transparent, contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            Box(Modifier.background(Color(0xE6020A1E)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                BottomBar(
                    listOf(NavItem("kantor", "Kantor", Icons.Filled.Home)) + Platform.entries.map { NavItem(it.name, if (it.media == Media.INSTAGRAM) "Insta" else it.label, it.icon) } +
                        NavItem("clipper", "Clipper", Icons.Filled.ContentCut) + NavItem("aset", "Aset 3D", Icons.Outlined.ViewInAr),
                    when { name.startsWith("bengkel") -> "kantor"; else -> Platform.parse(name)?.media?.name ?: name }, { adding = true }, ::open,
                )
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner)) {
            when (name) {
                "kantor" -> Office(
                    state, working, secrets, shop.loggedIn == true || shop.gptIn == true || !shop.supported, onNote = { t -> app.core.company { it.copy(board = t) } }, onOpen = ::open, start = tab, visit = visit, onActive = { power(app, state, it) }, onWorkshop = { open("bengkel") },
                )
                "bengkel" -> WorkshopPage(app, state, onBack = { open("kantor#4") }, onOpenModel = { open("bengkel:$it") })
                "clipper" -> ClipperPage(app, state, working, tab, visit, ::open)
                "aset" -> AssetPage(app, state, ::open)
                else -> if (name.startsWith("bengkel:")) ModelEditor(app, name.removePrefix("bengkel:")) { open("bengkel") }
                else {
                    // Channel yang baru dilepas tidak boleh tetap terbuka.
                    val p = Platform.parse(name)?.takeIf { state.has(it) } ?: Platform.YOUTUBE
                    ChannelPage(app, p, state, working, secrets, tab, visit, ::open)
                }
            }
        }
    }
    // Halaman yang tidak punya kartu tidak bisa ditata.
    if (adding) Create(app, state, if (name.startsWith("bengkel:")) null else ({ Tidy.page = name; adding = false }), { adding = false }) { adding = false; open(it) }
}

/** Lembar tombol tambah: jalan pintas ke semua yang bisa dibuat pemilik. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Create(app: StudioApp, state: AppState, arrange: (() -> Unit)?, close: () -> Unit, open: (String) -> Unit) = ModalBottomSheet(close, containerColor = Color(0xFF071635), contentColor = Ink) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Buat baru", style = MaterialTheme.typography.titleLarge)
        @Composable fun row(icon: ImageVector, title: String, why: String, tint: Color, go: () -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = go).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(26.dp), tint = tint); Column(Modifier.padding(start = 14.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Note(why) }
        }
        for (c in state.channels) {
            val on = c.settings.enabled
            row(c.platform.icon, "Video untuk ${state.called(c.platform)}", if (on) "Tim langsung mengerjakannya" else "Kantornya mati. Buka lalu nyalakan dulu", c.platform.color) {
                if (on) { app.core.send("order", args("platform" to c.platform)); CompanyWorker.runNow(app) }
                open("${c.platform.name}#1")
            }
        }
        row(Icons.Outlined.Link, "Konten dari tautan", "Tempel tautan contoh, tim membuat versi kita", Sun) { open("kantor#1") }
        row(Icons.Filled.ContentCut, "Klip dari video panjang", "Potong otomatis jadi beberapa short", Sun) { open("clipper") }
        row(Icons.Outlined.ViewInAr, "Aset 3D", "Tambah model, material, atau partikel ke gudang", Sun) { open("aset") }
        if (arrange != null) row(Icons.Filled.Dashboard, "Tata tampilan halaman ini", "Pindahkan, ubah ukuran, atau sembunyikan kartunya", Sky, arrange)
    }
}
