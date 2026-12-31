package com.miwayomi.app.ui.screens.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.AnimeDto
import com.miwayomi.app.data.model.CategoryDto
import com.miwayomi.app.data.model.EpisodeDto
import com.miwayomi.app.data.model.FavoriteReqDto
import com.miwayomi.app.data.model.WatchEntryDto
import com.miwayomi.app.data.model.statusLabel
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.CategoryPickerDialog
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.ProxiedCover
import com.miwayomi.app.ui.components.formatDuration
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AnimeDetailScreen(
    viewModel: MainViewModel,
    sourceId: String,
    animeUrl: String,
    initialTitle: String,
    initialThumb: String?,
    onBack: () -> Unit,
    onPlayEpisode: (animeTitle: String, thumb: String?, episode: EpisodeDto) -> Unit,
    onOpenSeason: (url: String, title: String, thumb: String?) -> Unit = { _, _, _ -> },
) {
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<AnimeDto?>(null) }
    var episodes by remember { mutableStateOf<List<EpisodeDto>>(emptyList()) }
    var seasons by remember { mutableStateOf<List<AnimeDto>>(emptyList()) }
    var watchByEp by remember { mutableStateOf<Map<String, WatchEntryDto>>(emptyMap()) }
    var inverted by remember { mutableStateOf(false) }
    var expandDesc by remember { mutableStateOf(false) }
    var epFilter by remember { mutableStateOf("") }
    var unwatchedOnly by remember { mutableStateOf(false) }

    var isFav by remember { mutableStateOf(false) }
    var inLib by remember { mutableStateOf(false) }
    var libCategories by remember { mutableStateOf<List<Long>>(emptyList()) }
    var allAnimeCats by remember { mutableStateOf<List<CategoryDto>>(emptyList()) }
    var showCatDialog by remember { mutableStateOf(false) }

    fun load(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            error = null
            try {
                val detDef = async { runCatching { viewModel.api.animeDetails(sourceId, animeUrl) } }
                val epDef = async { runCatching { viewModel.api.animeEpisodes(sourceId, animeUrl) } }
                val seaDef = async { runCatching { viewModel.api.animeSeasons(sourceId, animeUrl) } }
                val favDef = async { runCatching { viewModel.api.favoriteCheck(sourceId, animeUrl) } }
                val libDef = async { runCatching { viewModel.api.libraryCheck(sourceId, animeUrl) } }
                val catDef = async { runCatching { viewModel.api.categories() } }
                val watchDef = async { runCatching { viewModel.api.watchHistory() } }

                val detRes = detDef.await()
                val epRes = epDef.await()

                listOf(detRes, epRes).firstNotNullOfOrNull { it.exceptionOrNull() as? UnauthorizedException }?.let {
                    viewModel.handleUnauthorized()
                    return@launch
                }

                details = detRes.getOrNull()
                episodes = epRes.getOrThrow().episodes
                seasons = seaDef.await().getOrNull()?.seasons.orEmpty()
                favDef.await().getOrNull()?.let { isFav = it.ok }
                libDef.await().getOrNull()?.let {
                    inLib = it.ok
                    libCategories = it.favorite?.categories ?: emptyList()
                }
                allAnimeCats = catDef.await().getOrNull()?.anime ?: emptyList()
                watchByEp = watchDef.await().getOrDefault(emptyList())
                    .filter { it.sourceId == sourceId && it.animeUrl == animeUrl }
                    .associateBy { it.epUrl }
            } catch (e: Exception) {
                error = e.message ?: "Failed to load anime"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(sourceId, animeUrl) { load() }

    val displayTitle = details?.title?.ifBlank { initialTitle } ?: initialTitle
    val displayThumb = details?.thumbnail_url?.ifBlank { initialThumb } ?: initialThumb
    val backdrop = details?.background_url?.ifBlank { displayThumb } ?: displayThumb
    val orderedEpisodes = remember(episodes, inverted, epFilter, unwatchedOnly, watchByEp) {
        val base = if (inverted) episodes.reversed() else episodes
        base
            .filter { epFilter.isBlank() || it.name.contains(epFilter, ignoreCase = true) }
            .filter { !unwatchedOnly || watchByEp[it.url]?.completed != true }
    }
    val resumeEp = remember(episodes, watchByEp) {
        val latest = watchByEp.values.maxByOrNull { it.updatedAt }
        if (latest != null) episodes.firstOrNull { it.url == latest.epUrl } ?: episodes.lastOrNull()
        else episodes.lastOrNull()
    }

    Box(modifier = Modifier.fillMaxSize().background(MiwayomiColors.Bg)) {
        when {
            loading -> FullScreenLoading("Loading anime…")
            error != null -> Column(Modifier.fillMaxSize()) {
                IconButton(onClick = onBack, modifier = Modifier.padding(8.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = MiwayomiColors.Text)
                }
                ErrorState(error!!, onRetry = { load() })
            }
            else -> {
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { load(isPull = true) },
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 32.dp),
                    ) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                ProxiedCover(
                                    proxiedUrl = viewModel.api.proxyUrl(sourceId, backdrop),
                                    contentDescription = displayTitle,
                                    modifier = Modifier.fillMaxWidth().height(260.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Black.copy(alpha = 0.45f),
                                                    MiwayomiColors.Bg.copy(alpha = 0.92f),
                                                    MiwayomiColors.Bg,
                                                ),
                                            ),
                                        ),
                                )
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(Color.Black.copy(alpha = 0.45f)),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    ProxiedCover(
                                        proxiedUrl = viewModel.api.proxyUrl(sourceId, displayThumb),
                                        contentDescription = displayTitle,
                                        modifier = Modifier
                                            .width(104.dp)
                                            .height(152.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, MiwayomiColors.Border, RoundedCornerShape(10.dp)),
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            displayTitle,
                                            style = MaterialTheme.typography.headlineMedium,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        details?.author?.takeIf { it.isNotBlank() }?.let {
                                            Spacer(Modifier.height(4.dp))
                                            Text(it, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "${statusLabel(details?.status ?: 0)} · ${episodes.size} episodes",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MiwayomiColors.AccentHi,
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    resumeEp?.let { ep ->
                                        Button(
                                            onClick = { onPlayEpisode(displayTitle, displayThumb, ep) },
                                            colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                            Text(if (watchByEp.isNotEmpty()) " Resume" else " Watch", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                if (inLib) {
                                                    runCatching { viewModel.api.libraryRemove(sourceId, animeUrl) }
                                                    inLib = false
                                                    libCategories = emptyList()
                                                } else {
                                                    runCatching {
                                                        viewModel.api.libraryAdd(
                                                            FavoriteReqDto(sourceId, animeUrl, displayTitle, displayThumb, "anime"),
                                                        )
                                                    }
                                                    inLib = true
                                                    if (allAnimeCats.isNotEmpty()) showCatDialog = true
                                                }
                                                viewModel.notifyDataChanged()
                                            }
                                        },
                                    ) {
                                        Icon(
                                            if (inLib) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = "Library",
                                            tint = if (inLib) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                        )
                                    }
                                    if (inLib && allAnimeCats.isNotEmpty()) {
                                        OutlinedButton(onClick = { showCatDialog = true }) {
                                            Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = "Categories", tint = MiwayomiColors.Text)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                if (isFav) {
                                                    runCatching { viewModel.api.favoriteRemove(sourceId, animeUrl) }
                                                    isFav = false
                                                } else {
                                                    runCatching {
                                                        viewModel.api.favoriteAdd(
                                                            FavoriteReqDto(sourceId, animeUrl, displayTitle, displayThumb, "anime"),
                                                        )
                                                    }
                                                    isFav = true
                                                }
                                                viewModel.notifyDataChanged()
                                            }
                                        },
                                    ) {
                                        Icon(
                                            if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "Favorite",
                                            tint = if (isFav) MiwayomiColors.Fav else MiwayomiColors.Text,
                                        )
                                    }
                                }

                                if (seasons.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text("Seasons", style = MaterialTheme.typography.labelLarge, color = MiwayomiColors.AccentHi)
                                    Spacer(Modifier.height(6.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(seasons, key = { it.url }) { s ->
                                            FilterChip(
                                                selected = s.url == animeUrl,
                                                onClick = {
                                                    if (s.url != animeUrl) onOpenSeason(s.url, s.title, s.thumbnail_url)
                                                },
                                                label = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MiwayomiColors.AccentDim,
                                                    selectedLabelColor = MiwayomiColors.AccentHi,
                                                ),
                                            )
                                        }
                                    }
                                }

                                details?.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MiwayomiColors.Muted,
                                        maxLines = if (expandDesc) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .animateContentSize()
                                            .clickable { expandDesc = !expandDesc },
                                    )
                                }

                                details?.genre?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { genres ->
                                    Spacer(Modifier.height(12.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        genres.forEach { g ->
                                            Text(
                                                text = g,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MiwayomiColors.Text,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MiwayomiColors.Panel2)
                                                    .border(1.dp, MiwayomiColors.Border, RoundedCornerShape(8.dp))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Episodes (${orderedEpisodes.size}/${episodes.size})", style = MaterialTheme.typography.titleLarge)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FilterChip(
                                            selected = unwatchedOnly,
                                            onClick = { unwatchedOnly = !unwatchedOnly },
                                            label = { Text("Unwatched") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MiwayomiColors.AccentDim,
                                                selectedLabelColor = MiwayomiColors.AccentHi,
                                            ),
                                        )
                                        IconButton(onClick = { inverted = !inverted }) {
                                            Icon(Icons.Rounded.SwapVert, contentDescription = "Reverse order", tint = MiwayomiColors.AccentHi)
                                        }
                                    }
                                }
                                if (episodes.size > 12) {
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = epFilter,
                                        onValueChange = { epFilter = it },
                                        placeholder = { Text("Filter episodes…", color = MiwayomiColors.Muted) },
                                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.Muted) },
                                        trailingIcon = {
                                            if (epFilter.isNotEmpty()) {
                                                IconButton(onClick = { epFilter = "" }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = MiwayomiColors.Muted)
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = MiwayomiColors.Accent,
                                            unfocusedBorderColor = MiwayomiColors.Border,
                                            focusedContainerColor = MiwayomiColors.Panel,
                                            unfocusedContainerColor = MiwayomiColors.Panel,
                                            focusedTextColor = MiwayomiColors.Text,
                                            unfocusedTextColor = MiwayomiColors.Text,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        items(orderedEpisodes, key = { it.url }) { ep ->
                            val watch = watchByEp[ep.url]
                            val progress = if (watch != null && watch.durationSeconds > 0.0) {
                                (watch.timeSeconds / watch.durationSeconds).toFloat().coerceIn(0f, 1f)
                            } else 0f

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (watch != null) MiwayomiColors.Panel2 else MiwayomiColors.Panel)
                                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                    .clickable { onPlayEpisode(displayTitle, displayThumb, ep) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = ep.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = if (watch?.completed == true) MiwayomiColors.Muted else MiwayomiColors.Text,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (ep.fillermark) {
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    "FILLER",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MiwayomiColors.Fav,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MiwayomiColors.Fav.copy(alpha = 0.15f))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                        if (watch != null && watch.durationSeconds > 0.0) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = if (watch.completed) "Watched"
                                                else "${formatDuration(watch.timeSeconds)} / ${formatDuration(watch.durationSeconds)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MiwayomiColors.AccentHi,
                                            )
                                        }
                                    }
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = MiwayomiColors.AccentHi)
                                }
                                if (watch != null && (progress > 0f || watch.completed)) {
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { if (watch.completed) 1f else progress },
                                        modifier = Modifier.fillMaxWidth().height(3.dp),
                                        color = MiwayomiColors.Accent,
                                        trackColor = MiwayomiColors.Panel3,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCatDialog) {
        CategoryPickerDialog(
            title = "Assign Categories",
            categories = allAnimeCats,
            selectedIds = libCategories,
            onDismiss = { showCatDialog = false },
            onConfirm = { picked ->
                showCatDialog = false
                scope.launch {
                    runCatching { viewModel.api.librarySetCategories(sourceId, animeUrl, picked) }
                    libCategories = picked
                    viewModel.notifyDataChanged()
                }
            },
        )
    }
}
