package com.openreader.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.openreader.app.ui.about.AboutScreen
import com.openreader.app.ui.cache.CacheScreen
import com.openreader.app.ui.correction.CorrectionScreen
import com.openreader.app.ui.history.HistoryScreen
import com.openreader.app.ui.me.MeScreen
import com.openreader.app.ui.reader.ReaderScreen
import com.openreader.app.ui.scan.ScanScreen
import com.openreader.app.ui.search.SearchHomeScreen
import com.openreader.app.ui.shelf.ShelfScreen
import com.openreader.app.ui.sources.SourceBrowseScreen
import com.openreader.app.ui.sources.SourcesScreen
import com.openreader.app.ui.web.WebScreen

/**
 * 应用导航骨架：
 * 底部 3 Tab（搜索 home / 书架 shelf / 我的 me）+ 二级页（历史、缓存、朗读纠错、书源、扫码、关于）
 * + 全屏页（内置浏览器 web?url=、阅读页 reader/{bookId}）。浏览器与阅读页不显示底部导航栏。
 */
@Composable
fun OpenReaderApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val isHome = currentRoute == "home" || currentRoute?.startsWith("home?") == true
    val isShelf = currentRoute == "shelf"
    val isMe = currentRoute == "me"
    val showBottom = isHome || isShelf || isMe

    val openWeb: (String) -> Unit = { url ->
        if (url.isNotBlank()) navController.navigate("web?url=${Uri.encode(url)}")
    }
    val openReader: (String) -> Unit = { bookId ->
        if (bookId.isNotBlank()) navController.navigate("reader/$bookId")
    }
    val openScan: () -> Unit = { navController.navigate("scan") }
    val openSources: () -> Unit = { navController.navigate("sources") }

    val navigateTab: (String) -> Unit = { tabRoute ->
        navController.navigate(tabRoute) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottom) {
                NavigationBar {
                    NavigationBarItem(
                        selected = isHome,
                        onClick = { navigateTab("home") },
                        icon = { Icon(Icons.Default.Search, contentDescription = null) },
                        label = { Text("搜索") }
                    )
                    NavigationBarItem(
                        selected = isShelf,
                        onClick = { navigateTab("shelf") },
                        icon = { Icon(Icons.Default.LibraryBooks, contentDescription = null) },
                        label = { Text("书架") }
                    )
                    NavigationBarItem(
                        selected = isMe,
                        onClick = { navigateTab("me") },
                        icon = { Icon(Icons.Default.Person, contentDescription = null) },
                        label = { Text("我的") }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
        ) {
            composable(
                route = "home?q={q}",
                arguments = listOf(navArgument("q") {
                    type = NavType.StringType
                    defaultValue = ""
                })
            ) { entry ->
                val keyword = entry.arguments?.getString("q").orEmpty()
                SearchHomeScreen(
                    initialQuery = keyword,
                    onOpenUrl = openWeb,
                    onOpenReader = openReader,
                    onScan = openScan
                )
            }
            composable("shelf") {
                ShelfScreen(
                    onOpenBook = openReader,
                    onOpenSources = openSources
                )
            }
            composable("me") {
                MeScreen(
                    onOpenHistory = { navController.navigate("history") },
                    onOpenSources = openSources,
                    onOpenCache = { navController.navigate("cache") },
                    onOpenCorrection = { navController.navigate("correction") },
                    onOpenAbout = { navController.navigate("about") },
                    onOpenScan = openScan
                )
            }
            composable("history") {
                HistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUrl = openWeb,
                    onOpenReader = openReader,
                    onSearchAgain = { keyword ->
                        navController.navigate("home?q=${Uri.encode(keyword)}")
                    }
                )
            }
            composable("cache") {
                CacheScreen(onBack = { navController.popBackStack() })
            }
            composable("correction") {
                CorrectionScreen(onBack = { navController.popBackStack() })
            }
            composable("sources") {
                SourcesScreen(
                    onBack = { navController.popBackStack() },
                    onBrowse = { navController.navigate("browse/$it") }
                )
            }
            composable("browse/{sourceId}") { entry ->
                val sourceId = entry.arguments?.getString("sourceId").orEmpty()
                SourceBrowseScreen(
                    sourceId = sourceId,
                    onBack = { navController.popBackStack() },
                    onOpenBook = openReader
                )
            }
            composable("scan") {
                ScanScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUrl = openWeb
                )
            }
            composable(
                route = "web?url={url}",
                arguments = listOf(navArgument("url") {
                    type = NavType.StringType
                    defaultValue = ""
                })
            ) { entry ->
                val url = entry.arguments?.getString("url").orEmpty()
                WebScreen(
                    initialUrl = url,
                    onBack = { navController.popBackStack() },
                    onOpenReader = { bookId ->
                        navController.navigate("reader/$bookId")
                    }
                )
            }
            composable("reader/{bookId}") { entry ->
                val bookId = entry.arguments?.getString("bookId").orEmpty()
                ReaderScreen(
                    bookId = bookId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("about") {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
