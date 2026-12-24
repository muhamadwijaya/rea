package com.filatune.k2.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.filatune.k2.ui.calibration.CalibrationScreen
import com.filatune.k2.ui.calibration.CalibrationViewModel
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.R
import com.filatune.k2.ui.components.DesignIcon
import com.filatune.k2.ui.components.ModelsIcon
import com.filatune.k2.ui.web.WebHolder
import com.filatune.k2.ui.web.WebModelScreen
import com.filatune.k2.ui.web.WebSite
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItem
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.ui.screens.FilamentDetailScreen
import com.filatune.k2.ui.screens.INFILL_ID
import com.filatune.k2.ui.screens.DIAGNOSTICS_ID
import com.filatune.k2.ui.screens.ProblemNotice
import com.filatune.k2.backend.diag.Diagnostics
import com.filatune.k2.ui.screens.FilamentsScreen
import com.filatune.k2.ui.screens.GuideDetailScreen
import com.filatune.k2.ui.screens.GuidesScreen
import com.filatune.k2.ui.screens.HomeScreen
import com.filatune.k2.ui.screens.PrinterScreen
import com.filatune.k2.ui.screens.SlicerScreen
import com.filatune.k2.ui.account.AccountAvatar
import com.filatune.k2.ui.account.AccountScreen
import com.filatune.k2.ui.components.LayersIcon
import com.filatune.k2.ui.history.HistoryDetailScreen
import com.filatune.k2.ui.history.HistoryScreen
import com.filatune.k2.ui.history.HistoryViewModel
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.slicer.SlicerViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.TextMid

private object Routes {
    const val HOME = "home"
    const val FILAMENTS = "filaments"
    const val FILAMENTS_PATTERN = "filaments?cat={cat}"
    const val FILAMENT = "filament/{id}"
    const val GUIDES = "guides"
    const val GUIDE = "guide/{id}"
    const val PRINTER = "printer"
    const val SLICER = "slicer"
    const val HISTORY = "history"
    const val HISTORY_ENTRY = "history/{id}"
    const val DESIGN = "design"
    const val MODELS = "models"
    const val CALIBRATION = "calibration"
    const val ACCOUNT = "account"
}

private sealed interface TabIcon {
    data class Vector(val image: ImageVector) : TabIcon
    data class Drawable(val id: Int) : TabIcon
    /** Foto profil akun (foto Google/pilihan pengguna), ikon akun bila belum masuk. */
    data object Avatar : TabIcon
}

private const val UI_PREFS = "ui_session"
private const val LAST_TAB = "last_tab"

private data class Tab(val route: String, val label: String, val icon: TabIcon)

/** Urutan tab: Printer di samping Slicer, 3D Models di kiri Panduan, akun (foto profil) paling kanan. */
private val tabs = listOf(
    Tab(Routes.HOME, "Beranda", TabIcon.Vector(Icons.Filled.Home)),
    Tab(Routes.FILAMENTS, "Filamen", TabIcon.Vector(Icons.AutoMirrored.Filled.List)),
    Tab(Routes.SLICER, "Slicer", TabIcon.Vector(LayersIcon)),
    Tab(Routes.PRINTER, "Printer", TabIcon.Drawable(R.drawable.ic_printer_k2)),
    Tab(Routes.DESIGN, "Desain 3D", TabIcon.Vector(DesignIcon)),
    Tab(Routes.MODELS, "3D Models", TabIcon.Vector(ModelsIcon)),
    Tab(Routes.GUIDES, "Panduan", TabIcon.Vector(Icons.Filled.Build)),
    Tab(Routes.ACCOUNT, "Akun", TabIcon.Avatar),
)

@Composable
fun AppNavHost(nav: NavHostController = rememberNavController(), incoming: Uri? = null, onIncomingHandled: () -> Unit = {}) {
    // Satu instance per activity: hasil slicing & koneksi printer bertahan saat berpindah tab.
    val slicerVm: SlicerViewModel = viewModel()
    val printerVm: PrinterViewModel = viewModel()
    val historyVm: HistoryViewModel = viewModel()
    val calibrationVm: CalibrationViewModel = viewModel()
    // WebView situs bertahan selama activity hidup (pindah tab tidak memuat ulang halaman/desain).
    val design = remember { WebHolder(WebSite.DESIGN) }
    val models = remember { WebHolder(WebSite.MODELS) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val currentTab = tabs.firstOrNull { tab ->
        route == tab.route || (tab.route == Routes.FILAMENTS && route == Routes.FILAMENTS_PATTERN)
    }

    fun openTab(target: String) = nav.navigate(target) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    // Printer & kamera tahu kapan aplikasi terlihat: video tetap tersambung saat panel tidak terlihat atau
    // aplikasi sebentar di latar, dan sambung otomatis tidak berjalan terus di latar.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { printerVm.onAppVisible(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { printerVm.onAppVisible(false) }
    val appContext = LocalContext.current.applicationContext
    DisposableEffect(printerVm) { onDispose { printerVm.onActivityGone(appContext) } }

    // Tab terakhir disimpan; aplikasi yang dibuka lagi kembali ke tab itu (sekali per activity baru).
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE) }
    var tabRestored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!tabRestored) {
            tabRestored = true
            val last = uiPrefs.getString(LAST_TAB, null)
            if (incoming == null && last != null && last != Routes.HOME && tabs.any { it.route == last }) openTab(last)
        }
    }
    LaunchedEffect(currentTab) {
        currentTab?.let { uiPrefs.edit().putString(LAST_TAB, it.route).apply() }
    }
    LaunchedEffect(route) { Diagnostics.screen = currentTab?.label ?: route ?: "-" }

    // File model yang dibuka dari aplikasi lain (mis. unduhan Chrome) → Slicer.
    LaunchedEffect(incoming) {
        if (incoming != null) {
            slicerVm.loadFile(incoming)
            openTab(Routes.SLICER)
            onIncomingHandled()
        }
    }
    val openInSlicer: (String, java.io.File) -> Unit = { name, file ->
        slicerVm.loadDownloaded(name, file)
        openTab(Routes.SLICER)
    }
    // Hasil Desain 3D: warna model yang dikirim lewat Edit 3D dipulihkan (STL SolidCraft tanpa warna).
    val openDesignInSlicer: (String, java.io.File) -> Unit = { name, file ->
        slicerVm.loadDownloaded(name, file, fromDesign = true)
        openTab(Routes.SLICER)
    }

    val navBar: @Composable () -> Unit = {
        // Seperti NavigationBar Material, tetapi tanpa jarak 8 dp antar tab: 8 tab muat di ponsel 360–400 dp
        // tanpa memotong label "Desain 3D" / "3D Models".
        Surface(color = Navy900) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    .defaultMinSize(minHeight = 80.dp).selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            tabs.forEach { tab ->
                NavigationBarItem(
                    selected = tab == currentTab,
                    onClick = { openTab(tab.route) },
                    icon = {
                        when (val i = tab.icon) {
                            is TabIcon.Vector -> Icon(i.image, contentDescription = null)
                            is TabIcon.Drawable -> Icon(painterResource(i.id), contentDescription = null, modifier = Modifier.size(26.dp))
                            TabIcon.Avatar -> AccountAvatar(26.dp)
                        }
                    },
                    label = { Text(tab.label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = SharxGreen,
                        selectedTextColor = SharxGreen,
                        indicatorColor = SharxGreen.copy(alpha = 0.16f),
                        unselectedIconColor = TextMid,
                        unselectedTextColor = TextMid,
                    ),
                )
            }
            }
        }
    }

    // Landscape (layar lebar): menu tab menjadi rel vertikal di kiri agar tinggi layar dipakai penuh oleh konten.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp && config.screenWidthDp >= 560
    val navRail: @Composable () -> Unit = {
        Surface(color = Navy900) {
            androidx.compose.foundation.layout.Column(
                // Inset (kamera/poni di sisi kiri saat miring) ditambahkan di luar lebar rel agar label tidak terpotong.
                Modifier.fillMaxHeight()
                    .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing.only(
                        androidx.compose.foundation.layout.WindowInsetsSides.Start + androidx.compose.foundation.layout.WindowInsetsSides.Vertical,
                    ))
                    .width(80.dp)
                    .verticalScroll(rememberScrollState()).selectableGroup(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                tabs.forEach { tab ->
                    androidx.compose.material3.NavigationRailItem(
                        selected = tab == currentTab,
                        onClick = { openTab(tab.route) },
                        icon = {
                            when (val i = tab.icon) {
                                is TabIcon.Vector -> Icon(i.image, contentDescription = null, modifier = Modifier.size(22.dp))
                                is TabIcon.Drawable -> Icon(painterResource(i.id), contentDescription = null, modifier = Modifier.size(22.dp))
                                TabIcon.Avatar -> AccountAvatar(22.dp)
                            }
                        },
                        label = { Text(tab.label, fontSize = 9.sp, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        colors = androidx.compose.material3.NavigationRailItemDefaults.colors(
                            selectedIconColor = SharxGreen,
                            selectedTextColor = SharxGreen,
                            indicatorColor = SharxGreen.copy(alpha = 0.16f),
                            unselectedIconColor = TextMid,
                            unselectedTextColor = TextMid,
                        ),
                        modifier = Modifier.height(46.dp),
                    )
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // Desain 3D berjalan layar penuh: menu tab melayang di dalam layarnya sendiri dan bisa disembunyikan.
        bottomBar = { if (!wide && currentTab != null && route != Routes.DESIGN) navBar() },
    ) { padding ->
        Row(Modifier.fillMaxSize()) {
        if (wide && currentTab != null && route != Routes.DESIGN) navRail()
        androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
        androidx.compose.runtime.CompositionLocalProvider(com.filatune.k2.ui.components.LocalWide provides wide) {
        NavHost(nav, startDestination = Routes.HOME) {
            composable(Routes.HOME) {
                HomeScreen(
                    padding = padding,
                    onFilament = { nav.navigate("filament/$it") },
                    onCategory = { nav.navigate("${Routes.FILAMENTS}?cat=${it.name}") },
                    onGuide = { nav.navigate("guide/$it") },
                )
            }
            composable(
                Routes.FILAMENTS_PATTERN,
                arguments = listOf(navArgument("cat") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                val cat = e.arguments?.getString("cat")?.let { name -> FilamentCategory.entries.firstOrNull { it.name == name } }
                FilamentsScreen(padding, cat) { nav.navigate("filament/$it") }
            }
            composable(Routes.FILAMENT, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                FilamentDetailScreen(
                    padding = padding,
                    id = e.arguments?.getString("id").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onInfillGallery = { nav.navigate("guide/$INFILL_ID") },
                    onSlice = { id, nozzle, option ->
                        slicerVm.useProfile(id, nozzle, option)
                        openTab(Routes.SLICER)
                    },
                )
            }
            composable(Routes.GUIDES) { GuidesScreen(padding) { nav.navigate("guide/$it") } }
            composable(Routes.ACCOUNT) { AccountScreen(padding) { nav.navigate("guide/$it") } }
            composable(Routes.GUIDE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                GuideDetailScreen(padding, e.arguments?.getString("id").orEmpty()) { nav.popBackStack() }
            }
            composable(Routes.SLICER) {
                SlicerScreen(
                    padding,
                    slicerVm,
                    printerVm,
                    historyVm,
                    onOpenPrinter = { openTab(Routes.PRINTER) },
                    onOpenHistory = { nav.navigate(Routes.HISTORY) },
                    onOpenHistoryEntry = { nav.navigate("history/$it") },
                    onEditDesign = { name, file ->
                        design.importModel(name, file)
                        openTab(Routes.DESIGN)
                    },
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(padding, historyVm, onBack = { nav.popBackStack() }, onOpen = { nav.navigate("history/$it") })
            }
            composable(Routes.HISTORY_ENTRY, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                HistoryDetailScreen(
                    padding = padding,
                    id = e.arguments?.getString("id").orEmpty(),
                    history = historyVm,
                    slicer = slicerVm,
                    printer = printerVm,
                    onBack = { nav.popBackStack() },
                    // Kembali ke tab Slicer yang sudah ada di tumpukan (bukan memulihkan tumpukan riwayat).
                    onApplied = { if (!nav.popBackStack(Routes.SLICER, inclusive = false)) openTab(Routes.SLICER) },
                    onPrinting = { openTab(Routes.PRINTER) },
                )
            }
            composable(Routes.CALIBRATION) {
                CalibrationScreen(
                    padding = padding,
                    vm = calibrationVm,
                    slicer = slicerVm,
                    printer = printerVm,
                    onBack = { nav.popBackStack() },
                    onOpenPrinter = { openTab(Routes.PRINTER) },
                )
            }
            composable(Routes.DESIGN) { WebModelScreen(padding, design, openDesignInSlicer, navBar = navBar) }
            composable(Routes.MODELS) { WebModelScreen(padding, models, openInSlicer) }
            composable(Routes.PRINTER) {
                PrinterScreen(
                    padding,
                    printerVm,
                    filament = slicerVm.filament,
                    calibration = slicerVm.calibration.takeIf { !it.isEmpty }?.summary,
                    onOpenCalibration = { nav.navigate(Routes.CALIBRATION) },
                )
            }
        }
        }
        }
        }
    }
    ProblemNotice(onOpenReports = { nav.navigate("guide/$DIAGNOSTICS_ID") })
    com.filatune.k2.ui.account.SignInPrompt()
}
