package com.miwayomi.app.ui.screens.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.SourceDto
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ExtensionIcon
import com.miwayomi.app.ui.components.MediaCard
import com.miwayomi.app.ui.components.SectionHeader
import com.miwayomi.app.ui.components.SourcePrefsDialog
import com.miwayomi.app.ui.theme.MiwayomiColors
import java.net.URLEncoder
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private data class GlobalHit(val url: String, val title: String, val thumb: String?)
private data class GlobalGroup(val source: SourceDto, val hits: List<GlobalHit>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: MainViewModel,
    onOpenSource: (type: String, sourceId: String, sourceName: String) -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenAnimeDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
    onOpenMangaDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
) {
    val animeSources by viewModel.animeSources.collectAsState()
    val mangaSources by viewModel.mangaSources.collectAsState()
    val extensionIcons by viewModel.extensionIcons.collectAsState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var selectedType by remember { mutableStateOf("anime") }
    var selectedLang by remember { mutableStateOf("all") }
    var filterQuery by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }

    var globalSearchMode by remember { mutableStateOf(false) }
    var globalQuery by remember { mutableStateOf("") }
    var globalSearching by remember { mutableStateOf(false) }
    var globalResults by remember { mutableStateOf<List<GlobalGroup>>(emptyList()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var prefsTarget by remember { mutableStateOf<SourceDto?>(null) }

    val baseList = remember(selectedType, animeSources, mangaSources) {
        (if (selectedType == "anime") animeSources else mangaSources).filter { it.enabled }
    }
    val langs = remember(baseList) {
        listOf("all") + baseList.map { it.lang.lowercase() }
            .filter { it.isNotBlank() && it != "all" }
            .distinct()
            .sorted()
    }
    val filtered = remember(baseList, selectedLang, filterQuery) {
        baseList
            .filter { selectedLang == "all" || it.lang.equals(selectedLang, ignoreCase = true) }
            .filter { filterQuery.isBlank() || it.name.contains(filterQuery, ignoreCase = true) }
            .sortedWith(compareBy({ it.lang.lowercase() }, { it.name.lowercase() }))
    }
    val grouped = remember(filtered) {
        filtered.groupBy { it.lang.uppercase().ifBlank { "OTHER" } }
    }

    fun runGlobalSearch() {
        val q = globalQuery.trim()
        if (q.isEmpty()) return
        keyboard?.hide()
        searchJob?.cancel()
        globalResults = emptyList()
        globalSearching = true
        val targets = baseList.filter { selectedLang == "all" || it.lang.equals(selectedLang, ignoreCase = true) }
        val sem = Semaphore(4)
        searchJob = scope.launch {
            targets.map { src ->
                async {
                    sem.withPermit {
                        val hits = runCatching {
                            if (selectedType == "anime") {
                                viewModel.api.animeSearch(src.id, q, 1).animes.map { GlobalHit(it.url, it.title, it.thumbnail_url) }
                            } else {
                                viewModel.api.mangaSearch(src.id, q, 1).mangas.map { GlobalHit(it.url, it.title, it.thumbnail_url) }
                            }
                        }.getOrDefault(emptyList())
                        if (hits.isNotEmpty()) {
                            globalResults = globalResults + GlobalGroup(src, hits)
                        }
                    }
                }
            }.awaitAll()
            globalSearching = false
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(if (globalSearchMode) "Global Search" else "Browse", style = MaterialTheme.typography.headlineMedium)
            Row {
                IconButton(onClick = {
                    globalSearchMode = !globalSearchMode
                    if (!globalSearchMode) {
                        searchJob?.cancel()
                        globalSearching = false
                    }
                }) {
                    Icon(
                        Icons.Rounded.TravelExplore,
                        contentDescription = "Global Search",
                        tint = if (globalSearchMode) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                    )
                }
                IconButton(onClick = onOpenExtensions) {
                    Icon(Icons.Rounded.Extension, contentDescription = "Extensions", tint = MiwayomiColors.Text)
                }
                IconButton(onClick = { viewModel.loadSources() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = MiwayomiColors.AccentHi)
                }
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            SegmentedButton(
                selected = selectedType == "anime",
                onClick = { selectedType = "anime"; selectedLang = "all"; globalResults = emptyList() },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) {
                Text("Anime (${animeSources.count { it.enabled }})", fontWeight = FontWeight.SemiBold)
            }
            SegmentedButton(
                selected = selectedType == "manga",
                onClick = { selectedType = "manga"; selectedLang = "all"; globalResults = emptyList() },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) {
                Text("Manga (${mangaSources.count { it.enabled }})", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (globalSearchMode) {
            OutlinedTextField(
                value = globalQuery,
                onValueChange = { globalQuery = it },
                placeholder = { Text("Search across all $selectedType sources…", color = MiwayomiColors.Muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.AccentHi) },
                trailingIcon = {
                    if (globalQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            globalQuery = ""
                            globalResults = emptyList()
                            searchJob?.cancel()
                            globalSearching = false
                        }) {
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
                keyboardActions = KeyboardActions(onSearch = { runGlobalSearch() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        } else {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Filter sources…", color = MiwayomiColors.Muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.Muted) },
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { filterQuery = "" }) {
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }

        if (langs.size > 2) {
            Spacer(Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(langs) { lang ->
                    FilterChip(
                        selected = selectedLang == lang,
                        onClick = { selectedLang = lang },
                        label = { Text(if (lang == "all") "All" else lang.uppercase()) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MiwayomiColors.AccentDim,
                            selectedLabelColor = MiwayomiColors.AccentHi,
                            containerColor = MiwayomiColors.Panel2,
                            labelColor = MiwayomiColors.Muted,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (globalSearchMode) {
            if (globalSearching && globalResults.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MiwayomiColors.Accent)
                        Spacer(Modifier.height(10.dp))
                        Text("Searching sources…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (globalResults.isEmpty()) {
                EmptyState(
                    title = if (globalQuery.isBlank()) "Search every enabled source" else "No matches found",
                    subtitle = if (globalQuery.isBlank()) "Type a title and press Search to query all active $selectedType sources at once." else "Try a different keyword or language filter.",
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (globalSearching) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(color = MiwayomiColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Still checking remaining sources…", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    items(globalResults, key = { it.source.id }) { grp ->
                        Column {
                            SectionHeader(
                                title = "${grp.source.name} (${grp.hits.size})",
                                modifier = Modifier.padding(horizontal = 16.dp),
                                actionLabel = "Open",
                                onAction = { onOpenSource(selectedType, grp.source.id, grp.source.name) },
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(grp.hits.take(15), key = { "${grp.source.id}|${it.url}" }) { hit ->
                                    MediaCard(
                                        title = hit.title,
                                        proxiedThumb = viewModel.api.proxyUrl(grp.source.id, hit.thumb),
                                        cardWidth = 116.dp,
                                        onClick = {
                                            if (selectedType == "anime") {
                                                onOpenAnimeDetail(grp.source.id, hit.url, hit.title, hit.thumb)
                                            } else {
                                                onOpenMangaDetail(grp.source.id, hit.url, hit.title, hit.thumb)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    refreshing = true
                    viewModel.loadSources()
                    refreshing = false
                },
                modifier = Modifier.weight(1f),
            ) {
                if (filtered.isEmpty()) {
                    EmptyState(
                        title = "No $selectedType sources enabled",
                        subtitle = "Install or enable extensions directly in the Extensions screen.",
                        actionLabel = "Open Extensions",
                        onAction = onOpenExtensions,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        grouped.forEach { (langCode, sources) ->
                            item(key = "hdr_$langCode") {
                                Text(
                                    text = langCode,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MiwayomiColors.AccentHi,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                )
                            }
                            items(sources, key = { it.id }) { src ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MiwayomiColors.Panel)
                                        .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                        .clickable { onOpenSource(selectedType, src.id, src.name) }
                                        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val srcIcon = src.pkg?.let { pkg ->
                                        extensionIcons[pkg] ?: viewModel.api.baseUrl.takeIf { it.isNotBlank() }?.let { base ->
                                            "${base.trimEnd('/')}/api/v1/extensions/icon?pkg=${URLEncoder.encode(pkg, "UTF-8")}"
                                        }
                                    }
                                    ExtensionIcon(
                                        iconUrl = srcIcon,
                                        name = src.name,
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(src.name, style = MaterialTheme.typography.titleMedium)
                                        Text(src.lang.uppercase(), style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(onClick = { prefsTarget = src }) {
                                        Icon(Icons.Rounded.Settings, contentDescription = "Source settings", tint = MiwayomiColors.Muted)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MiwayomiColors.Muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    prefsTarget?.let { src ->
        SourcePrefsDialog(
            viewModel = viewModel,
            sourceId = src.id,
            sourceName = src.name,
            onDismiss = { prefsTarget = null },
        )
    }
}
