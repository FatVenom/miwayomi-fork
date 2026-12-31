package com.miwayomi.app.ui.screens.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.FavoriteDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.MediaCard
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    viewModel: MainViewModel,
    onOpenBrowse: () -> Unit,
    onOpenAnimeDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
    onOpenMangaDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
) {
    val refreshTick by viewModel.refreshTick.collectAsState()
    val scope = rememberCoroutineScope()

    var mediaType by remember { mutableStateOf("all") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var favoriteItems by remember { mutableStateOf<List<FavoriteDto>>(emptyList()) }

    fun load(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            error = null
            try {
                favoriteItems = viewModel.api.favorites()
            } catch (_: UnauthorizedException) {
                viewModel.handleUnauthorized()
            } catch (e: Exception) {
                error = e.message ?: "Failed to load favorites"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(refreshTick) { load() }

    val shown = remember(mediaType, favoriteItems, searchQuery) {
        favoriteItems
            .filter { mediaType == "all" || it.type == mediaType }
            .filter { searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiwayomiColors.Bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Favorites", style = MaterialTheme.typography.headlineMedium)
                Text("${favoriteItems.size} favorites", style = MaterialTheme.typography.labelMedium)
            }
            Row {
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "Search favorites",
                        tint = if (searchOpen) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                    )
                }
                IconButton(onClick = { load() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = MiwayomiColors.AccentHi)
                }
            }
        }

        if (searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter favorites…", color = MiwayomiColors.Muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.Muted) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = MiwayomiColors.Muted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MiwayomiColors.Accent,
                    unfocusedBorderColor = MiwayomiColors.Border,
                    focusedContainerColor = MiwayomiColors.Panel,
                    unfocusedContainerColor = MiwayomiColors.Panel,
                    focusedTextColor = MiwayomiColors.Text,
                    unfocusedTextColor = MiwayomiColors.Text,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = mediaType == "all",
                    onClick = { mediaType = "all" },
                    label = { Text("All") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MiwayomiColors.AccentDim,
                        selectedLabelColor = MiwayomiColors.AccentHi,
                    ),
                )
            }
            item {
                FilterChip(
                    selected = mediaType == "anime",
                    onClick = { mediaType = "anime" },
                    label = { Text("Anime") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MiwayomiColors.AccentDim,
                        selectedLabelColor = MiwayomiColors.AccentHi,
                    ),
                )
            }
            item {
                FilterChip(
                    selected = mediaType == "manga",
                    onClick = { mediaType = "manga" },
                    label = { Text("Manga") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MiwayomiColors.AccentDim,
                        selectedLabelColor = MiwayomiColors.AccentHi,
                    ),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { load(isPull = true) },
            modifier = Modifier.weight(1f),
        ) {
            when {
                loading -> FullScreenLoading("Loading favorites…")
                error != null -> ErrorState(error!!, onRetry = { load() })
                shown.isEmpty() -> {
                    EmptyState(
                        title = "No favorites yet",
                        subtitle = "Open any anime or manga title and tap the heart icon for quick access here.",
                        actionLabel = "Browse Sources",
                        onAction = onOpenBrowse,
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        contentPadding = PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(shown, key = { "${it.sourceId}|${it.url}" }) { item ->
                            MediaCard(
                                title = item.title,
                                proxiedThumb = viewModel.api.proxyUrl(item.sourceId, item.thumbnailUrl),
                                subtitle = item.lastReadName,
                                badge = if (item.type == "anime") "ANIME" else "MANGA",
                                onClick = {
                                    if (item.type == "anime") {
                                        onOpenAnimeDetail(item.sourceId, item.url, item.title, item.thumbnailUrl)
                                    } else {
                                        onOpenMangaDetail(item.sourceId, item.url, item.title, item.thumbnailUrl)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
