package com.miwayomi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.navigation.Routes
import com.miwayomi.app.ui.navigation.decodeArg
import com.miwayomi.app.ui.screens.browse.BrowseScreen
import com.miwayomi.app.ui.screens.browse.SourceCatalogScreen
import com.miwayomi.app.ui.screens.connect.ConnectScreen
import com.miwayomi.app.ui.screens.detail.AnimeDetailScreen
import com.miwayomi.app.ui.screens.detail.MangaDetailScreen
import com.miwayomi.app.ui.screens.extensions.ExtensionsScreen
import com.miwayomi.app.ui.screens.favorites.FavoritesScreen
import com.miwayomi.app.ui.screens.history.HistoryScreen
import com.miwayomi.app.ui.screens.library.LibraryScreen
import com.miwayomi.app.ui.screens.player.AnimePlayerScreen
import com.miwayomi.app.ui.screens.reader.MangaReaderScreen
import com.miwayomi.app.ui.screens.settings.SettingsScreen
import com.miwayomi.app.ui.theme.MiwayomiColors

private data class BottomTab(val route: String, val label: String, val icon: ImageVector)

private val bottomTabs = listOf(
    BottomTab(Routes.LIBRARY, "Library", Icons.Rounded.Bookmark),
    BottomTab(Routes.BROWSE, "Browse", Icons.Rounded.Explore),
    BottomTab(Routes.FAVORITES, "Favorites", Icons.Rounded.Favorite),
    BottomTab(Routes.HISTORY, "History", Icons.Rounded.History),
    BottomTab(Routes.SETTINGS, "Settings", Icons.Rounded.Settings),
)

@Composable
fun MiwayomiRoot(viewModel: MainViewModel) {
    val connState by viewModel.connectionState.collectAsState()

    when (connState) {
        ConnectionState.Booting -> FullScreenLoading("Connecting to miwayomi…")
        ConnectionState.NeedsConnect -> ConnectScreen(viewModel = viewModel)
        is ConnectionState.Ready -> MiwayomiNavHost(viewModel = viewModel)
    }
}

@Composable
private fun MiwayomiNavHost(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = currentRoute in bottomTabs.map { it.route }

    Scaffold(
        containerColor = MiwayomiColors.Bg,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = MiwayomiColors.Panel) {
                    bottomTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MiwayomiColors.AccentHi,
                                selectedTextColor = MiwayomiColors.AccentHi,
                                unselectedIconColor = MiwayomiColors.Muted,
                                unselectedTextColor = MiwayomiColors.Muted,
                                indicatorColor = MiwayomiColors.AccentDim,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (showBottomBar) innerPadding else PaddingValues()),
        ) {
            NavHost(navController = navController, startDestination = Routes.LIBRARY) {
                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        viewModel = viewModel,
                        onOpenBrowse = { navController.navigate(Routes.BROWSE) },
                        onOpenAnimeDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.animeDetail(sourceId, url, title, thumb))
                        },
                        onOpenMangaDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.mangaDetail(sourceId, url, title, thumb))
                        },
                    )
                }

                composable(Routes.BROWSE) {
                    BrowseScreen(
                        viewModel = viewModel,
                        onOpenSource = { type, sourceId, sourceName ->
                            navController.navigate(Routes.sourceCatalog(type, sourceId, sourceName))
                        },
                        onOpenExtensions = { navController.navigate(Routes.EXTENSIONS) },
                        onOpenAnimeDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.animeDetail(sourceId, url, title, thumb))
                        },
                        onOpenMangaDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.mangaDetail(sourceId, url, title, thumb))
                        },
                    )
                }

                composable(Routes.FAVORITES) {
                    FavoritesScreen(
                        viewModel = viewModel,
                        onOpenBrowse = { navController.navigate(Routes.BROWSE) },
                        onOpenAnimeDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.animeDetail(sourceId, url, title, thumb))
                        },
                        onOpenMangaDetail = { sourceId, url, title, thumb ->
                            navController.navigate(Routes.mangaDetail(sourceId, url, title, thumb))
                        },
                    )
                }

                composable(Routes.HISTORY) {
                    HistoryScreen(
                        viewModel = viewModel,
                        onResumeAnime = { e ->
                            navController.navigate(
                                Routes.animePlayer(
                                    e.sourceId, e.animeUrl, e.animeTitle, e.thumb, e.epUrl, e.epName, e.episodeNumber,
                                ),
                            )
                        },
                        onResumeManga = { e ->
                            navController.navigate(
                                Routes.mangaReader(
                                    e.sourceId, e.mangaUrl, e.mangaTitle, e.thumb, e.chapterUrl, e.chapterName,
                                ),
                            )
                        },
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenExtensions = { navController.navigate(Routes.EXTENSIONS) },
                    )
                }

                composable(Routes.EXTENSIONS) {
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        ExtensionsScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }

                composable(
                    route = Routes.SOURCE_CATALOG,
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("sourceId") { type = NavType.StringType },
                        navArgument("sourceName") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val type = entry.arguments?.getString("type").orEmpty()
                    val sourceId = decodeArg(entry.arguments?.getString("sourceId").orEmpty())
                    val sourceName = decodeArg(entry.arguments?.getString("sourceName").orEmpty())
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        SourceCatalogScreen(
                            viewModel = viewModel,
                            type = type,
                            sourceId = sourceId,
                            sourceName = sourceName,
                            onBack = { navController.popBackStack() },
                            onOpenItem = { url, title, thumb ->
                                if (type == "anime") {
                                    navController.navigate(Routes.animeDetail(sourceId, url, title, thumb))
                                } else {
                                    navController.navigate(Routes.mangaDetail(sourceId, url, title, thumb))
                                }
                            },
                        )
                    }
                }

                composable(
                    route = Routes.MANGA_DETAIL,
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType },
                        navArgument("url") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType },
                        navArgument("thumb") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val sourceId = decodeArg(entry.arguments?.getString("sourceId").orEmpty())
                    val url = decodeArg(entry.arguments?.getString("url").orEmpty())
                    val title = decodeArg(entry.arguments?.getString("title").orEmpty())
                    val thumb = decodeArg(entry.arguments?.getString("thumb").orEmpty()).ifBlank { null }
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        MangaDetailScreen(
                            viewModel = viewModel,
                            sourceId = sourceId,
                            mangaUrl = url,
                            initialTitle = title,
                            initialThumb = thumb,
                            onBack = { navController.popBackStack() },
                            onReadChapter = { mangaTitle, mangaThumb, ch ->
                                navController.navigate(
                                    Routes.mangaReader(sourceId, url, mangaTitle, mangaThumb, ch.url, ch.name),
                                )
                            },
                        )
                    }
                }

                composable(
                    route = Routes.ANIME_DETAIL,
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType },
                        navArgument("url") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType },
                        navArgument("thumb") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val sourceId = decodeArg(entry.arguments?.getString("sourceId").orEmpty())
                    val url = decodeArg(entry.arguments?.getString("url").orEmpty())
                    val title = decodeArg(entry.arguments?.getString("title").orEmpty())
                    val thumb = decodeArg(entry.arguments?.getString("thumb").orEmpty()).ifBlank { null }
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        AnimeDetailScreen(
                            viewModel = viewModel,
                            sourceId = sourceId,
                            animeUrl = url,
                            initialTitle = title,
                            initialThumb = thumb,
                            onBack = { navController.popBackStack() },
                            onPlayEpisode = { animeTitle, animeThumb, ep ->
                                navController.navigate(
                                    Routes.animePlayer(
                                        sourceId,
                                        url,
                                        animeTitle,
                                        animeThumb,
                                        ep.url,
                                        ep.name,
                                        ep.episode_number.takeIf { it > 0f }?.toInt(),
                                    ),
                                )
                            },
                            onOpenSeason = { sUrl, sTitle, sThumb ->
                                navController.navigate(Routes.animeDetail(sourceId, sUrl, sTitle, sThumb))
                            },
                        )
                    }
                }

                composable(
                    route = Routes.MANGA_READER,
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType },
                        navArgument("mangaUrl") { type = NavType.StringType },
                        navArgument("mangaTitle") { type = NavType.StringType },
                        navArgument("thumb") { type = NavType.StringType },
                        navArgument("chapterUrl") { type = NavType.StringType },
                        navArgument("chapterName") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val sourceId = decodeArg(entry.arguments?.getString("sourceId").orEmpty())
                    val mangaUrl = decodeArg(entry.arguments?.getString("mangaUrl").orEmpty())
                    val mangaTitle = decodeArg(entry.arguments?.getString("mangaTitle").orEmpty())
                    val thumb = decodeArg(entry.arguments?.getString("thumb").orEmpty()).ifBlank { null }
                    val chapterUrl = decodeArg(entry.arguments?.getString("chapterUrl").orEmpty())
                    val chapterName = decodeArg(entry.arguments?.getString("chapterName").orEmpty())
                    MangaReaderScreen(
                        viewModel = viewModel,
                        sourceId = sourceId,
                        mangaUrl = mangaUrl,
                        mangaTitle = mangaTitle,
                        thumb = thumb,
                        initialChapterUrl = chapterUrl,
                        initialChapterName = chapterName,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(
                    route = Routes.ANIME_PLAYER,
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType },
                        navArgument("animeUrl") { type = NavType.StringType },
                        navArgument("animeTitle") { type = NavType.StringType },
                        navArgument("thumb") { type = NavType.StringType },
                        navArgument("epUrl") { type = NavType.StringType },
                        navArgument("epName") { type = NavType.StringType },
                        navArgument("epNum") { type = NavType.IntType },
                    ),
                ) { entry ->
                    val sourceId = decodeArg(entry.arguments?.getString("sourceId").orEmpty())
                    val animeUrl = decodeArg(entry.arguments?.getString("animeUrl").orEmpty())
                    val animeTitle = decodeArg(entry.arguments?.getString("animeTitle").orEmpty())
                    val thumb = decodeArg(entry.arguments?.getString("thumb").orEmpty()).ifBlank { null }
                    val epUrl = decodeArg(entry.arguments?.getString("epUrl").orEmpty())
                    val epName = decodeArg(entry.arguments?.getString("epName").orEmpty())
                    val epNumRaw = entry.arguments?.getInt("epNum") ?: -1
                    AnimePlayerScreen(
                        viewModel = viewModel,
                        sourceId = sourceId,
                        animeUrl = animeUrl,
                        animeTitle = animeTitle,
                        thumb = thumb,
                        initialEpUrl = epUrl,
                        initialEpName = epName,
                        initialEpNum = epNumRaw.takeIf { it > 0 },
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}
