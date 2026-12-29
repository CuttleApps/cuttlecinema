@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.data.CategoryRow
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.ui.components.LocalBottomPadding
import io.github.shoalapps.cuttlecinema.ui.components.isWideScreen
import io.github.shoalapps.cuttlecinema.ui.player.PlayerSheet
import io.github.shoalapps.cuttlecinema.ui.player.TorrentNotice
import io.github.shoalapps.cuttlecinema.ui.player.VideoSurface
import io.github.shoalapps.cuttlecinema.ui.screens.SourceScreen
import io.github.shoalapps.cuttlecinema.ui.screens.SourcesScreen
import io.github.shoalapps.cuttlecinema.ui.screens.CategoryScreen
import io.github.shoalapps.cuttlecinema.ui.screens.LogScreen
import io.github.shoalapps.cuttlecinema.ui.screens.NuvioScreen
import io.github.shoalapps.cuttlecinema.ui.screens.SearchScreen
import io.github.shoalapps.cuttlecinema.ui.screens.ServerScreen
import io.github.shoalapps.cuttlecinema.ui.screens.SettingsScreen
import io.github.shoalapps.cuttlecinema.ui.screens.ShelvesScreen
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

private data class Tab(val route: String, val label: String, val selected: ImageVector, val unselected: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    Tab("films", "Films", Icons.Rounded.Movie, Icons.Outlined.Movie),
    Tab("shows", "Shows", Icons.Rounded.Tv, Icons.Outlined.Tv),
    Tab("sources", "Sources", Icons.Rounded.Extension, Icons.Outlined.Extension),
)

private fun isTab(route: String?) = tabs.any { it.route == route }

// Material motion, as in CuttleTube: fade-through between tabs, shared X-axis for going deeper.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs() =
    isTab(initialState.destination.route) && isTab(targetState.destination.route)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(from: Int): EnterTransition =
    if (betweenTabs()) fadeIn(tween(210, delayMillis = 90)) + scaleIn(tween(210, delayMillis = 90), initialScale = 0.92f)
    else slideInHorizontally(tween(300)) { from * it / 6 } + fadeIn(tween(300))

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(to: Int): ExitTransition =
    if (betweenTabs()) fadeOut(tween(90))
    else slideOutHorizontally(tween(300)) { to * it / 6 } + fadeOut(tween(200))

@Composable
fun AppRoot(vm: PlayerModel, inPip: Boolean, addonLink: String?, onLinkTaken: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route == null || isTab(route)
    val goTab: (String) -> Unit = { r ->
        nav.navigate(r) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    LaunchedEffect(addonLink) {
        if (addonLink != null) {
            if (vm.sheetVisible) vm.collapse()
            goTab("sources")
        }
    }

    val view = LocalView.current
    val watching = vm.isPlaying && !vm.onTv
    DisposableEffect(watching) {
        view.keepScreenOn = watching
        onDispose { view.keepScreenOn = false }
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val useRail = LocalConfiguration.current.screenWidthDp >= 600
    val bottomExtra = (if (showBar && !useRail) 0.dp else navInset) + (if (vm.sheetVisible && !isWideScreen()) 76.dp else 0.dp)
    val openTitle: (Title, String?) -> Unit = vm::open
    val openAll: (CategoryRow) -> Unit = { nav.navigate("category/${Uri.encode(it.key)}") }
    val select: (Tab) -> Unit = { if (route == it.route) TabReselect.taps.tryEmit(it.route) else goTab(it.route) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxSize()) {
            // Material adaptive navigation: a rail beside the content from medium widths up.
            if (useRail) WideNavigationRail {
                tabs.forEach { tab ->
                    val selected = route == tab.route
                    WideNavigationRailItem(
                        selected = selected,
                        onClick = { select(tab) },
                        icon = { Icon(if (selected) tab.selected else tab.unselected, null) },
                        label = { Text(tab.label) },
                        railExpanded = false,
                    )
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    AnimatedVisibility(showBar && !useRail, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                        ShortNavigationBar(Modifier.graphicsLayer { translationY = if (vm.sheetVisible) size.height * vm.expand.value else 0f }) {
                            tabs.forEach { tab ->
                                val selected = route == tab.route
                                ShortNavigationBarItem(
                                    selected = selected,
                                    onClick = { select(tab) },
                                    icon = { Icon(if (selected) tab.selected else tab.unselected, null) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { pad ->
                CompositionLocalProvider(LocalBottomPadding provides bottomExtra) {
                    NavHost(
                        navController = nav,
                        startDestination = "home",
                        modifier = Modifier.padding(bottom = pad.calculateBottomPadding()),
                        enterTransition = { enter(1) },
                        exitTransition = { exit(-1) },
                        popEnterTransition = { enter(-1) },
                        popExitTransition = { exit(1) },
                    ) {
                        listOf("home" to null, "films" to "movie", "shows" to "series").forEach { (route, type) ->
                            composable(route) {
                                ShelvesScreen(
                                    route, type, openTitle,
                                    onSearch = { nav.navigate("search") },
                                    onSettings = { nav.navigate("settings") },
                                    onSources = { goTab("sources") },
                                    onAll = openAll,
                                )
                            }
                        }
                        composable("sources") { SourcesScreen(addonLink, onLinkTaken, onSource = { nav.navigate("source/${Uri.encode(it.key)}") }, onServer = { nav.navigate("server") }) }
                        composable("server") { ServerScreen(onBack = { nav.popBackStack() }) }
                        composable("source/{key}") { e -> SourceScreen(e.arguments?.getString("key").orEmpty(), onBack = { nav.popBackStack() }) }
                        composable("search") { SearchScreen(onBack = { nav.popBackStack() }, onTitle = { openTitle(it, null) }) }
                        composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, onLog = { nav.navigate("log") }, onNuvio = { nav.navigate("nuvio") }) }
                        composable("nuvio") { NuvioScreen(onBack = { nav.popBackStack() }) }
                        composable("log") { LogScreen(onBack = { nav.popBackStack() }) }
                        composable("category/{key}") { e ->
                            val row = AppGraph.catalogues.row(e.arguments?.getString("key").orEmpty())
                            // Its source was removed, or the category hidden.
                            if (row == null) LaunchedEffect(Unit) { nav.popBackStack() }
                            else CategoryScreen(row, onBack = { nav.popBackStack() }, onTitle = { openTitle(it, null) })
                        }
                    }
                }
            }
        }

        if (vm.sheetVisible && !inPip) PlayerSheet(vm, bottomBarVisible = showBar && !useRail, startInset = if (useRail) 96.dp else 0.dp)
        TorrentNotice(vm)

        // Picture-in-picture: just the video, on black.
        if (inPip) Box(Modifier.fillMaxSize().background(Color.Black)) { VideoSurface(vm, Modifier.fillMaxSize()) }
    }
}
