package com.filatune.k2.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import com.filatune.k2.ui.screens.FilamentsScreen
import com.filatune.k2.ui.screens.GuideDetailScreen
import com.filatune.k2.ui.screens.GuidesScreen
import com.filatune.k2.ui.screens.HomeScreen
import com.filatune.k2.ui.screens.PrinterScreen
import com.filatune.k2.ui.screens.SlicerScreen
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
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Beranda", Icons.Filled.Home),
    Tab(Routes.FILAMENTS, "Filamen", Icons.AutoMirrored.Filled.List),
    Tab(Routes.SLICER, "Slicer", LayersIcon),
    Tab(Routes.GUIDES, "Panduan", Icons.Filled.Build),
    Tab(Routes.PRINTER, "Printer", Icons.Filled.Info),
)

@Composable
fun AppNavHost(nav: NavHostController = rememberNavController()) {
    // Satu instance per activity: hasil slicing & koneksi printer bertahan saat berpindah tab.
    val slicerVm: SlicerViewModel = viewModel()
    val printerVm: PrinterViewModel = viewModel()
    val historyVm: HistoryViewModel = viewModel()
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (currentTab != null) {
                NavigationBar(containerColor = Navy900) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = { openTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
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
        },
    ) { padding ->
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
                )
            }
            composable(Routes.PRINTER) { PrinterScreen(padding, printerVm, filament = slicerVm.filament) }
        }
    }
}
