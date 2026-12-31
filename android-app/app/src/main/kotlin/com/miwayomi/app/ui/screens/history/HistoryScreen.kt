package com.miwayomi.app.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.ReadHistoryDto
import com.miwayomi.app.data.model.WatchEntryDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.ProxiedCover
import com.miwayomi.app.ui.components.formatDuration
import com.miwayomi.app.ui.components.formatRelativeTime
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: MainViewModel,
    onResumeAnime: (WatchEntryDto) -> Unit,
    onResumeManga: (ReadHistoryDto) -> Unit,
) {
    val refreshTick by viewModel.refreshTick.collectAsState()
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf("anime") }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var watch by remember { mutableStateOf<List<WatchEntryDto>>(emptyList()) }
    var reads by remember { mutableStateOf<List<ReadHistoryDto>>(emptyList()) }

    fun load(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            error = null
            try {
                val wDef = async { runCatching { viewModel.api.watchHistory() } }
                val rDef = async { runCatching { viewModel.api.readHistory() } }
                val wRes = wDef.await()
                val rRes = rDef.await()
                listOf(wRes, rRes).firstNotNullOfOrNull { it.exceptionOrNull() as? UnauthorizedException }?.let {
                    viewModel.handleUnauthorized()
                    return@launch
                }
                watch = wRes.getOrThrow()
                reads = rRes.getOrThrow()
            } catch (e: Exception) {
                error = e.message ?: "Failed to load history"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(refreshTick) { load() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiwayomiColors.Bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("History", style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = { load() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = MiwayomiColors.AccentHi)
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            SegmentedButton(
                selected = tab == "anime",
                onClick = { tab = "anime" },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) {
                Text("Watched (${watch.size})", fontWeight = FontWeight.SemiBold)
            }
            SegmentedButton(
                selected = tab == "manga",
                onClick = { tab = "manga" },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) {
                Text("Read (${reads.size})", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(8.dp))

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { load(isPull = true) },
            modifier = Modifier.weight(1f),
        ) {
        when {
            loading -> FullScreenLoading("Loading history…")
            error != null -> ErrorState(error!!, onRetry = { load() })
            tab == "anime" && watch.isEmpty() -> EmptyState("No watch history yet")
            tab == "manga" && reads.isEmpty() -> EmptyState("No reading history yet")
            tab == "anime" -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(watch, key = { "${it.sourceId}|${it.epUrl}" }) { entry ->
                        val progress = if (entry.durationSeconds > 0.0) {
                            (entry.timeSeconds / entry.durationSeconds).toFloat().coerceIn(0f, 1f)
                        } else 0f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiwayomiColors.Panel)
                                .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .clickable { onResumeAnime(entry) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProxiedCover(
                                proxiedUrl = viewModel.api.proxyUrl(entry.sourceId, entry.thumb),
                                contentDescription = entry.animeTitle,
                                modifier = Modifier
                                    .width(88.dp)
                                    .height(56.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.animeTitle.ifBlank { "Anime" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.epName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MiwayomiColors.AccentHi,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { if (entry.completed) 1f else progress },
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = MiwayomiColors.Accent,
                                    trackColor = MiwayomiColors.Panel3,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    buildString {
                                        if (entry.durationSeconds > 0.0) {
                                            append("${formatDuration(entry.timeSeconds)} / ${formatDuration(entry.durationSeconds)}")
                                            append(" · ")
                                        }
                                        append(formatRelativeTime(entry.updatedAt))
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            viewModel.api.watchDelete(entry.sourceId, entry.animeUrl, entry.epUrl)
                                        }
                                        watch = watch.filterNot { it.epUrl == entry.epUrl && it.sourceId == entry.sourceId }
                                        viewModel.notifyDataChanged()
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = MiwayomiColors.Muted)
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(reads, key = { "${it.sourceId}|${it.chapterUrl}" }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiwayomiColors.Panel)
                                .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .clickable { onResumeManga(entry) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProxiedCover(
                                proxiedUrl = viewModel.api.proxyUrl(entry.sourceId, entry.thumb),
                                contentDescription = entry.mangaTitle,
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(68.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.mangaTitle.ifBlank { "Manga" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.chapterName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MiwayomiColors.AccentHi,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    formatRelativeTime(entry.updatedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            viewModel.api.readHistoryDelete(entry.sourceId, entry.mangaUrl, entry.chapterUrl)
                                        }
                                        reads = reads.filterNot { it.chapterUrl == entry.chapterUrl && it.sourceId == entry.sourceId }
                                        viewModel.notifyDataChanged()
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = MiwayomiColors.Muted)
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
