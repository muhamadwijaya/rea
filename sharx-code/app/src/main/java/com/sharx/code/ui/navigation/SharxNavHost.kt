package com.sharx.code.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sharx.code.ui.components.SharxLogo
import com.sharx.code.ui.screens.HomeScreen
import com.sharx.code.ui.screens.LanguageScreen
import com.sharx.code.ui.screens.LessonScreen
import com.sharx.code.ui.screens.LibraryScreen
import com.sharx.code.ui.screens.PlaygroundScreen
import com.sharx.code.ui.screens.SettingsScreen
import com.sharx.code.ui.theme.Navy900
import com.sharx.code.ui.theme.Navy950
import com.sharx.code.ui.theme.YellowLight
import kotlinx.coroutines.launch

private object Routes {
    const val SPLASH = "splash"
    const val MAIN = "main"
    const val LANGUAGE = "language/{id}"
    const val LESSON = "lesson/{lang}/{lesson}"
    fun language(id: String) = "language/$id"
    fun lesson(lang: String, lesson: String) = "lesson/$lang/$lesson"
}

@Composable
fun SharxNavHost() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.SPLASH, modifier = Modifier.background(Navy950)) {
        composable(Routes.SPLASH) {
            SplashScreen {
                nav.navigate(Routes.MAIN) { popUpTo(Routes.SPLASH) { inclusive = true } }
            }
        }
        composable(Routes.MAIN) { MainScreen(nav) }
        composable(Routes.LANGUAGE) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            LanguageScreen(
                languageId = id,
                onBack = { nav.popBackStack() },
                onOpenLesson = { lesson -> nav.navigate(Routes.lesson(id, lesson)) },
            )
        }
        composable(Routes.LESSON) { entry ->
            val lang = entry.arguments?.getString("lang").orEmpty()
            val lesson = entry.arguments?.getString("lesson").orEmpty()
            LessonScreen(
                languageId = lang,
                lessonId = lesson,
                onBack = { nav.popBackStack() },
                onOpenLesson = { next ->
                    nav.popBackStack()
                    nav.navigate(Routes.lesson(lang, next))
                },
            )
        }
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("Belajar", Icons.Filled.Home),
    Tab("Playground", Icons.Filled.Create),
    Tab("Library", Icons.Filled.Build),
    Tab("Pengaturan", Icons.Filled.Settings),
)

@Composable
private fun MainScreen(nav: NavHostController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = Navy950,
        bottomBar = {
            NavigationBar(containerColor = Navy900) {
                TABS.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(item.icon, item.label) },
                        label = { Text(item.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Navy900,
                            selectedTextColor = YellowLight,
                            indicatorColor = YellowLight,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        when (tab) {
            0 -> HomeScreen(
                padding = padding,
                onOpenLanguage = { nav.navigate(Routes.language(it)) },
                onOpenLesson = { lang, lesson -> nav.navigate(Routes.lesson(lang, lesson.ifBlank { "_" })) },
            )
            1 -> PlaygroundScreen(padding)
            2 -> LibraryScreen(padding, onOpenSettings = { tab = 3 })
            else -> SettingsScreen(padding)
        }
    }
}

@Composable
private fun SplashScreen(onDone: () -> Unit) {
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, tween(900)) }
        alpha.animateTo(1f, tween(900))
        kotlinx.coroutines.delay(700)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Navy950), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.alpha(alpha.value).scale(scale.value).padding(32.dp),
        ) {
            SharxLogo(Modifier.fillMaxWidth())
            Text(
                "Belajar coding semua bahasa\nUI & Backend • Visual • AI",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = YellowLight,
            )
        }
    }
}
