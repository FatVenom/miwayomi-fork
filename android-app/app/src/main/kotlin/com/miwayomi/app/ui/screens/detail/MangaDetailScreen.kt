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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.miwayomi.app.data.model.CategoryDto
import com.miwayomi.app.data.model.ChapterDto
import com.miwayomi.app.data.model.FavoriteReqDto
import com.miwayomi.app.data.model.MangaDto
import com.miwayomi.app.data.model.statusLabel
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.CategoryPickerDialog
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.ProxiedCover
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MangaDetailScreen(
    viewModel: MainViewModel,
    sourceId: String,
    mangaUrl: String,
    initialTitle: String,
    initialThumb: String?,
    onBack: () -> Unit,
    onReadChapter: (mangaTitle: String, thumb: String?, chapter: ChapterDto) -> Unit,
) {
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<MangaDto?>(null) }
    var chapters by remember { mutableStateOf<List<ChapterDto>>(emptyList()) }
    var inverted by remember { mutableStateOf(false) }
    var expandDesc by remember { mutableStateOf(false) }
    var chFilter by remember { mutableStateOf("") }

    var isFav by remember { mutableStateOf(false) }
    var inLib by remember { mutableStateOf(false) }
    var libCategories by remember { mutableStateOf<List<Long>>(emptyList()) }
    var allMangaCats by remember { mutableStateOf<List<CategoryDto>>(emptyList()) }
    var lastReadUrl by remember { mutableStateOf<String?>(null) }
    var showCatDialog by remember { mutableStateOf(false) }

    fun load(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            error = null
            try {
                val detDef = async { runCatching { viewModel.api.mangaDetails(sourceId, mangaUrl) } }
                val chDef = async { runCatching { viewModel.api.mangaChapters(sourceId, mangaUrl) } }
                val favDef = async { runCatching { viewModel.api.favoriteCheck(sourceId, mangaUrl) } }
                val libDef = async { runCatching { viewModel.api.libraryCheck(sourceId, mangaUrl) } }
                val catDef = async { runCatching { viewModel.api.categories() } }

                val detRes = detDef.await()
                val chRes = chDef.await()
                val favRes = favDef.await()
                val libRes = libDef.await()
                val catRes = catDef.await()

                listOf(detRes, chRes).firstNotNullOfOrNull { it.exceptionOrNull() as? UnauthorizedException }?.let {
                    viewModel.handleUnauthorized()
                    return@launch
                }

                details = detRes.getOrNull()
                chapters = chRes.getOrThrow().chapters
                favRes.getOrNull()?.let {
                    isFav = it.ok
                    if (lastReadUrl == null) lastReadUrl = it.favorite?.lastReadUrl
                }
                libRes.getOrNull()?.let {
                    inLib = it.ok
                    libCategories = it.favorite?.categories ?: emptyList()
                    lastReadUrl = it.favorite?.lastReadUrl ?: lastReadUrl
                }
                allMangaCats = catRes.getOrNull()?.manga ?: emptyList()
            } catch (e: Exception) {
                error = e.message ?: "Failed to load manga"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(sourceId, mangaUrl) { load() }

    val displayTitle = details?.title?.ifBlank { initialTitle } ?: initialTitle
    val displayThumb = details?.thumbnail_url?.ifBlank { initialThumb } ?: initialThumb
    val orderedChapters = remember(chapters, inverted, chFilter) {
        val base = if (inverted) chapters.reversed() else chapters
        base.filter { chFilter.isBlank() || it.name.contains(chFilter, ignoreCase = true) }
    }
    val resumeChapter = remember(chapters, lastReadUrl) {
        chapters.firstOrNull { it.url == lastReadUrl } ?: chapters.lastOrNull()
    }

    Box(modifier = Modifier.fillMaxSize().background(MiwayomiColors.Bg)) {
        when {
            loading -> FullScreenLoading("Loading manga…")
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
                                    proxiedUrl = viewModel.api.proxyUrl(sourceId, displayThumb),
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
                                            "${statusLabel(details?.status ?: 0)} · ${chapters.size} chapters",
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
                                    resumeChapter?.let { ch ->
                                        Button(
                                            onClick = { onReadChapter(displayTitle, displayThumb, ch) },
                                            colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                            Text(if (lastReadUrl != null) " Continue" else " Read", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                if (inLib) {
                                                    runCatching { viewModel.api.libraryRemove(sourceId, mangaUrl) }
                                                    inLib = false
                                                    libCategories = emptyList()
                                                } else {
                                                    runCatching {
                                                        viewModel.api.libraryAdd(
                                                            FavoriteReqDto(sourceId, mangaUrl, displayTitle, displayThumb, "manga"),
                                                        )
                                                    }
                                                    inLib = true
                                                    if (allMangaCats.isNotEmpty()) showCatDialog = true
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
                                    if (inLib && allMangaCats.isNotEmpty()) {
                                        OutlinedButton(onClick = { showCatDialog = true }) {
                                            Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = "Categories", tint = MiwayomiColors.Text)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                if (isFav) {
                                                    runCatching { viewModel.api.favoriteRemove(sourceId, mangaUrl) }
                                                    isFav = false
                                                } else {
                                                    runCatching {
                                                        viewModel.api.favoriteAdd(
                                                            FavoriteReqDto(sourceId, mangaUrl, displayTitle, displayThumb, "manga"),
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
                                    Text("Chapters (${orderedChapters.size}/${chapters.size})", style = MaterialTheme.typography.titleLarge)
                                    IconButton(onClick = { inverted = !inverted }) {
                                        Icon(Icons.Rounded.SwapVert, contentDescription = "Reverse order", tint = MiwayomiColors.AccentHi)
                                    }
                                }
                                if (chapters.size > 15) {
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = chFilter,
                                        onValueChange = { chFilter = it },
                                        placeholder = { Text("Filter chapters…", color = MiwayomiColors.Muted) },
                                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.Muted) },
                                        trailingIcon = {
                                            if (chFilter.isNotEmpty()) {
                                                IconButton(onClick = { chFilter = "" }) {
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

                        items(orderedChapters, key = { it.url }) { ch ->
                            val isLast = ch.url == lastReadUrl
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isLast) MiwayomiColors.AccentDim else MiwayomiColors.Panel)
                                    .border(
                                        1.dp,
                                        if (isLast) MiwayomiColors.Accent.copy(alpha = 0.6f) else MiwayomiColors.Border.copy(alpha = 0.5f),
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onReadChapter(displayTitle, displayThumb, ch) }
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isLast) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    ch.scanlator?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (isLast) {
                                    Text("LAST READ", style = MaterialTheme.typography.labelSmall, color = MiwayomiColors.AccentHi)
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
            categories = allMangaCats,
            selectedIds = libCategories,
            onDismiss = { showCatDialog = false },
            onConfirm = { picked ->
                showCatDialog = false
                scope.launch {
                    runCatching { viewModel.api.librarySetCategories(sourceId, mangaUrl, picked) }
                    libCategories = picked
                    viewModel.notifyDataChanged()
                }
            },
        )
    }
}
