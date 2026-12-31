package com.miwayomi.app.ui.screens.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.MediaCard
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch

private data class CatalogItem(
    val url: String,
    val title: String,
    val thumb: String?,
)

@Composable
fun SourceCatalogScreen(
    viewModel: MainViewModel,
    type: String,
    sourceId: String,
    sourceName: String,
    onBack: () -> Unit,
    onOpenItem: (url: String, title: String, thumb: String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val gridState = rememberLazyGridState()

    var mode by remember { mutableIntStateOf(0) } // 0 = Popular, 1 = Latest, 2 = Search
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }

    var items by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var hasNextPage by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun fetchPage(targetPage: Int, reset: Boolean) {
        if (mode == 2 && submittedQuery.isBlank()) {
            items = emptyList()
            hasNextPage = false
            loading = false
            error = null
            return
        }
        scope.launch {
            if (reset) {
                loading = true
                error = null
            } else {
                loadingMore = true
            }
            try {
                val (newItems, next) = if (type == "anime") {
                    val res = when (mode) {
                        0 -> viewModel.api.animePopular(sourceId, targetPage)
                        1 -> viewModel.api.animeLatest(sourceId, targetPage)
                        else -> viewModel.api.animeSearch(sourceId, submittedQuery, targetPage)
                    }
                    res.animes.map { CatalogItem(it.url, it.title, it.thumbnail_url) } to res.hasNextPage
                } else {
                    val res = when (mode) {
                        0 -> viewModel.api.mangaPopular(sourceId, targetPage)
                        1 -> viewModel.api.mangaLatest(sourceId, targetPage)
                        else -> viewModel.api.mangaSearch(sourceId, submittedQuery, targetPage)
                    }
                    res.mangas.map { CatalogItem(it.url, it.title, it.thumbnail_url) } to res.hasNextPage
                }
                items = if (reset) newItems else (items + newItems).distinctBy { it.url }
                page = targetPage
                hasNextPage = next
            } catch (_: UnauthorizedException) {
                viewModel.handleUnauthorized()
            } catch (e: Exception) {
                if (reset) error = e.message ?: "Failed to load catalog"
            } finally {
                loading = false
                loadingMore = false
            }
        }
    }

    LaunchedEffect(mode, submittedQuery) {
        fetchPage(1, reset = true)
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 6
        }
    }

    LaunchedEffect(shouldLoadMore, hasNextPage, loadingMore, loading) {
        if (shouldLoadMore && hasNextPage && !loadingMore && !loading) {
            fetchPage(page + 1, reset = false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiwayomiColors.Bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = MiwayomiColors.Text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    sourceName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    type.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelSmall,
                    color = MiwayomiColors.AccentHi,
                )
            }
        }

        TabRow(
            selectedTabIndex = mode,
            containerColor = MiwayomiColors.Bg,
            contentColor = MiwayomiColors.AccentHi,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    Modifier.tabIndicatorOffset(positions[mode]),
                    color = MiwayomiColors.Accent,
                )
            },
        ) {
            Tab(selected = mode == 0, onClick = { mode = 0 }, text = { Text("Popular") })
            Tab(selected = mode == 1, onClick = { mode = 1 }, text = { Text("Latest") })
            Tab(selected = mode == 2, onClick = { mode = 2 }, text = { Text("Search") })
        }

        if (mode == 2) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search $sourceName…", color = MiwayomiColors.Muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.AccentHi) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; submittedQuery = "" }) {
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    submittedQuery = query.trim()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
        }

        when {
            loading -> FullScreenLoading("Loading from $sourceName…")
            error != null -> ErrorState(error!!, onRetry = { fetchPage(1, reset = true) }, modifier = Modifier.weight(1f))
            mode == 2 && submittedQuery.isBlank() -> {
                EmptyState("Search $sourceName", "Type a title above and press Search.", modifier = Modifier.weight(1f))
            }
            items.isEmpty() -> {
                EmptyState("No results", "Try a different tab or search query.", modifier = Modifier.weight(1f))
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    state = gridState,
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it.url }) { item ->
                        MediaCard(
                            title = item.title,
                            proxiedThumb = viewModel.api.proxyUrl(sourceId, item.thumb),
                            onClick = { onOpenItem(item.url, item.title, item.thumb) },
                        )
                    }
                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    color = MiwayomiColors.Accent,
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.5.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
