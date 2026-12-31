package com.miwayomi.app.ui.screens.reader

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.miwayomi.app.data.model.ChapterDto
import com.miwayomi.app.data.model.PageDto
import com.miwayomi.app.data.model.ReadHistoryReqDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.data.storage.ReaderMode
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch

@Composable
fun MangaReaderScreen(
    viewModel: MainViewModel,
    sourceId: String,
    mangaUrl: String,
    mangaTitle: String,
    thumb: String?,
    initialChapterUrl: String,
    initialChapterName: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs by viewModel.prefs.collectAsState()
    val scope = rememberCoroutineScope()

    var currentChapterUrl by remember { mutableStateOf(initialChapterUrl) }
    var currentChapterName by remember { mutableStateOf(initialChapterName) }
    var chapters by remember { mutableStateOf<List<ChapterDto>>(emptyList()) }
    var pages by remember { mutableStateOf<List<PageDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showChrome by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }

    val readerMode = prefs.readerMode

    // Keep screen awake while reading
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(sourceId, mangaUrl) {
        runCatching { viewModel.api.mangaChapters(sourceId, mangaUrl) }.onSuccess {
            chapters = it.chapters
        }
    }

    fun loadChapter(chUrl: String, chName: String) {
        scope.launch {
            loading = true
            error = null
            currentChapterUrl = chUrl
            currentChapterName = chName
            try {
                val res = viewModel.api.mangaPages(sourceId, chUrl)
                pages = res.pages
                runCatching {
                    viewModel.api.readHistorySave(
                        ReadHistoryReqDto(sourceId, mangaUrl, chUrl, mangaTitle, chName, thumb),
                    )
                }
                runCatching { viewModel.api.libraryProgress(sourceId, mangaUrl, chUrl, chName) }
                runCatching { viewModel.api.favoriteProgress(sourceId, mangaUrl, chUrl, chName) }
                viewModel.notifyDataChanged()
            } catch (_: UnauthorizedException) {
                viewModel.handleUnauthorized()
            } catch (e: Exception) {
                error = e.message ?: "Failed to load pages"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(currentChapterUrl) {
        loadChapter(currentChapterUrl, currentChapterName)
    }

    val chIndex = chapters.indexOfFirst { it.url == currentChapterUrl }
    val nextChapter = if (chIndex > 0) chapters[chIndex - 1] else null
    val prevChapter = if (chIndex in 0 until chapters.lastIndex) chapters[chIndex + 1] else null

    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    val currentPageIndex by remember(readerMode, pages.size) {
        derivedStateOf {
            if (readerMode == ReaderMode.VERTICAL) {
                listState.firstVisibleItemIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            } else {
                pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            }
        }
    }

    // Preload next 3 pages into Coil cache for instant page turns
    LaunchedEffect(currentPageIndex, pages) {
        if (pages.isEmpty()) return@LaunchedEffect
        for (offset in 1..3) {
            val target = pages.getOrNull(currentPageIndex + offset) ?: break
            val imgUrl = viewModel.api.proxyUrl(sourceId, target.imageUrl ?: target.url) ?: continue
            viewModel.container.imageLoader.enqueue(
                ImageRequest.Builder(context).data(imgUrl).build(),
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            loading -> FullScreenLoading("Loading chapter…")
            error != null -> ErrorState(error!!, onRetry = { loadChapter(currentChapterUrl, currentChapterName) })
            pages.isEmpty() -> EmptyState("No pages found for this chapter")
            readerMode == ReaderMode.VERTICAL -> {
                var zoom by remember { mutableFloatStateOf(1f) }
                var panX by remember { mutableFloatStateOf(0f) }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = panX
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { showChrome = !showChrome },
                                onDoubleTap = {
                                    if (zoom > 1.1f) {
                                        zoom = 1f
                                        panX = 0f
                                    } else {
                                        zoom = 2f
                                    }
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val nextZoom = (zoom * gestureZoom).coerceIn(1f, 3f)
                                zoom = nextZoom
                                panX = if (nextZoom > 1.05f) {
                                    (panX + pan.x).coerceIn(-600f * (nextZoom - 1f), 600f * (nextZoom - 1f))
                                } else 0f
                            }
                        },
                ) {
                    itemsIndexed(pages, key = { idx, p -> "${idx}_${p.url}" }) { _, page ->
                        val imgUrl = viewModel.api.proxyUrl(sourceId, page.imageUrl ?: page.url)
                        SubcomposeAsyncImage(
                            model = imgUrl,
                            contentDescription = "Page ${page.index + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth(),
                            loading = {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(360.dp),
                                    contentAlignment = Alignment.Center,
                                ) { CircularProgressIndicator(color = MiwayomiColors.Accent) }
                            },
                            error = {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(200.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text("Failed to load page ${page.index + 1}", color = MiwayomiColors.Muted) }
                            },
                        )
                    }
                    if (nextChapter != null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp)
                                    .background(MiwayomiColors.Panel, RoundedCornerShape(12.dp))
                                    .clickable { loadChapter(nextChapter.url, nextChapter.name) }
                                    .padding(18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "Next Chapter: ${nextChapter.name}",
                                    color = MiwayomiColors.AccentHi,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                val isRtl = readerMode == ReaderMode.RTL
                HorizontalPager(
                    state = pagerState,
                    reverseLayout = isRtl,
                    modifier = Modifier.fillMaxSize(),
                ) { pageIdx ->
                    val page = pages[pageIdx]
                    val imgUrl = viewModel.api.proxyUrl(sourceId, page.imageUrl ?: page.url)
                    var scale by remember(pageIdx) { mutableFloatStateOf(1f) }
                    var offset by remember(pageIdx) { mutableStateOf(Offset.Zero) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(pageIdx, isRtl) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.1f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2.4f
                                        }
                                    },
                                    onTap = { pos ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val frac = pos.x / w
                                        when {
                                            frac < 0.30f -> scope.launch {
                                                val target = if (isRtl) pageIdx + 1 else pageIdx - 1
                                                if (target in pages.indices) pagerState.animateScrollToPage(target)
                                            }
                                            frac > 0.70f -> scope.launch {
                                                val target = if (isRtl) pageIdx - 1 else pageIdx + 1
                                                if (target in pages.indices) pagerState.animateScrollToPage(target)
                                            }
                                            else -> showChrome = !showChrome
                                        }
                                    },
                                )
                            }
                            .pointerInput(pageIdx) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    if (gestureZoom != 1f || scale > 1.05f) {
                                        val nextScale = (scale * gestureZoom).coerceIn(1f, 3.5f)
                                        scale = nextScale
                                        offset = if (nextScale > 1.05f) {
                                            val maxX = size.width * (nextScale - 1f) / 2f
                                            val maxY = size.height * (nextScale - 1f) / 2f
                                            Offset(
                                                (offset.x + pan.x).coerceIn(-maxX, maxX),
                                                (offset.y + pan.y).coerceIn(-maxY, maxY),
                                            )
                                        } else Offset.Zero
                                    }
                                }
                            },
                    ) {
                        SubcomposeAsyncImage(
                            model = imgUrl,
                            contentDescription = "Page ${pageIdx + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                            loading = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MiwayomiColors.Accent)
                                }
                            },
                            error = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Failed to load page ${pageIdx + 1}", color = MiwayomiColors.Muted)
                                }
                            },
                        )
                    }
                }
            }
        }

        // Top chrome
        AnimatedVisibility(
            visible = showChrome || error != null || loading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        mangaTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        currentChapterName,
                        color = MiwayomiColors.AccentHi,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { showModeMenu = true }) {
                        Icon(
                            if (readerMode == ReaderMode.VERTICAL) Icons.Rounded.ViewAgenda else Icons.Rounded.ViewCarousel,
                            contentDescription = "Reader mode",
                            tint = Color.White,
                        )
                    }
                    DropdownMenu(
                        expanded = showModeMenu,
                        onDismissRequest = { showModeMenu = false },
                        modifier = Modifier.background(MiwayomiColors.Panel),
                    ) {
                        ReaderMode.entries.forEach { m ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        m.label,
                                        color = if (m == readerMode) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                    )
                                },
                                onClick = {
                                    showModeMenu = false
                                    scope.launch { viewModel.sessionStore.setReaderMode(m) }
                                },
                            )
                        }
                        HorizontalDivider(color = MiwayomiColors.Border)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Pinch / double-tap to zoom",
                                    color = MiwayomiColors.Muted,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            onClick = { showModeMenu = false },
                        )
                    }
                }
            }
        }

        // Bottom chrome
        AnimatedVisibility(
            visible = showChrome && pages.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.88f))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        enabled = prevChapter != null,
                        onClick = { prevChapter?.let { loadChapter(it.url, it.name) } },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateBefore,
                            contentDescription = "Previous chapter",
                            tint = if (prevChapter != null) Color.White else MiwayomiColors.Muted.copy(alpha = 0.4f),
                        )
                    }
                    Text(
                        "${currentPageIndex + 1} / ${pages.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    IconButton(
                        enabled = nextChapter != null,
                        onClick = { nextChapter?.let { loadChapter(it.url, it.name) } },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateNext,
                            contentDescription = "Next chapter",
                            tint = if (nextChapter != null) Color.White else MiwayomiColors.Muted.copy(alpha = 0.4f),
                        )
                    }
                }
                if (pages.size > 1) {
                    Slider(
                        value = currentPageIndex.toFloat(),
                        onValueChange = { v ->
                            val idx = v.toInt().coerceIn(0, pages.lastIndex)
                            scope.launch {
                                if (readerMode == ReaderMode.VERTICAL) {
                                    listState.scrollToItem(idx)
                                } else {
                                    pagerState.scrollToPage(idx)
                                }
                            }
                        },
                        valueRange = 0f..pages.lastIndex.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MiwayomiColors.Accent,
                            activeTrackColor = MiwayomiColors.Accent,
                            inactiveTrackColor = MiwayomiColors.Panel3,
                        ),
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
