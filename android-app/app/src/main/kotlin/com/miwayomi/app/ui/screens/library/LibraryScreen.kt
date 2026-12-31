package com.miwayomi.app.ui.screens.library

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.CategoriesRespDto
import com.miwayomi.app.data.model.CategoryDto
import com.miwayomi.app.data.model.FavoriteDto
import com.miwayomi.app.data.model.FavoriteReqDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.data.storage.LibraryDisplayMode
import com.miwayomi.app.data.storage.LibraryGroupMode
import com.miwayomi.app.data.storage.LibrarySortMode
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.CategoryPickerDialog
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.MediaCard
import com.miwayomi.app.ui.components.MediaListRow
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.random.Random

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onOpenBrowse: () -> Unit,
    onOpenAnimeDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
    onOpenMangaDetail: (sourceId: String, url: String, title: String, thumb: String?) -> Unit,
) {
    val refreshTick by viewModel.refreshTick.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val animeSources by viewModel.animeSources.collectAsState()
    val mangaSources by viewModel.mangaSources.collectAsState()
    val scope = rememberCoroutineScope()

    val viewPrefs = prefs.libraryView
    var selectedCatId by remember { mutableLongStateOf(-1L) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(LibraryFilterState()) }
    var showSheet by remember { mutableStateOf(false) }
    var randomSeed by remember { mutableIntStateOf(42) }

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var libraryItems by remember { mutableStateOf<List<FavoriteDto>>(emptyList()) }
    var favoriteKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastSeenByItem by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var categories by remember { mutableStateOf(CategoriesRespDto()) }
    var showManageCats by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<FavoriteDto?>(null) }
    var catEditTarget by remember { mutableStateOf<FavoriteDto?>(null) }

    val sourceById = remember(animeSources, mangaSources) {
        (animeSources + mangaSources).associateBy { it.id }
    }

    fun load(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            error = null
            try {
                val libDef = async { runCatching { viewModel.api.library() } }
                val favDef = async { runCatching { viewModel.api.favorites() } }
                val catDef = async { runCatching { viewModel.api.categories() } }
                val watchDef = async { runCatching { viewModel.api.watchHistory() } }
                val readDef = async { runCatching { viewModel.api.readHistory() } }

                val libRes = libDef.await()
                val favRes = favDef.await()
                val catRes = catDef.await()
                val watchRes = watchDef.await()
                val readRes = readDef.await()

                listOf(libRes, favRes, catRes).firstNotNullOfOrNull { it.exceptionOrNull() as? UnauthorizedException }?.let {
                    viewModel.handleUnauthorized()
                    return@launch
                }

                libraryItems = libRes.getOrThrow()
                favoriteKeys = favRes.getOrDefault(emptyList())
                    .map { "${it.sourceId}|${it.url}" }
                    .toSet()
                categories = catRes.getOrDefault(CategoriesRespDto())

                val seen = mutableMapOf<String, Long>()
                watchRes.getOrDefault(emptyList()).forEach { w ->
                    val k = "${w.sourceId}|${w.animeUrl}"
                    if ((seen[k] ?: 0L) < w.updatedAt) seen[k] = w.updatedAt
                }
                readRes.getOrDefault(emptyList()).forEach { r ->
                    val k = "${r.sourceId}|${r.mangaUrl}"
                    if ((seen[k] ?: 0L) < r.updatedAt) seen[k] = r.updatedAt
                }
                lastSeenByItem = seen
            } catch (e: Exception) {
                error = e.message ?: "Failed to load library"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(refreshTick) { load() }

    val allCategories = remember(categories) { categories.anime + categories.manga }
    val categoryById = remember(allCategories) { allCategories.associateBy { it.id } }
    val duplicateNames = remember(allCategories) {
        allCategories.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
    }

    val shown = remember(selectedCatId, libraryItems, searchQuery, filters, viewPrefs.sortMode, viewPrefs.sortAscending, favoriteKeys, lastSeenByItem, sourceById, randomSeed) {
        val base = libraryItems
            .filter { selectedCatId == -1L || selectedCatId in it.categories }
            .filter { searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true) }
            .filter { !filters.favoritedOnly || "${it.sourceId}|${it.url}" in favoriteKeys }
            .filter {
                !filters.startedOnly ||
                    !it.lastReadUrl.isNullOrBlank() ||
                    "${it.sourceId}|${it.url}" in lastSeenByItem
            }
            .filter { !filters.animeOnly || it.type == "anime" }
            .filter { !filters.mangaOnly || it.type != "anime" }

        when (viewPrefs.sortMode) {
            LibrarySortMode.ALPHABETICAL -> {
                if (viewPrefs.sortAscending) base.sortedBy { it.title.lowercase() }
                else base.sortedByDescending { it.title.lowercase() }
            }
            LibrarySortMode.DATE_ADDED -> {
                if (viewPrefs.sortAscending) base.sortedBy { it.addedAt }
                else base.sortedByDescending { it.addedAt }
            }
            LibrarySortMode.LAST_SEEN -> {
                val selector: (FavoriteDto) -> Long = { lastSeenByItem["${it.sourceId}|${it.url}"] ?: 0L }
                if (viewPrefs.sortAscending) base.sortedBy(selector)
                else base.sortedByDescending(selector)
            }
            LibrarySortMode.SOURCE -> {
                val selector: (FavoriteDto) -> String = { sourceById[it.sourceId]?.name?.lowercase() ?: it.sourceId }
                if (viewPrefs.sortAscending) base.sortedBy(selector)
                else base.sortedByDescending(selector)
            }
            LibrarySortMode.RANDOM -> base.shuffled(Random(randomSeed))
        }
    }

    val groupedSections: List<Pair<String?, List<FavoriteDto>>> = remember(shown, viewPrefs.groupMode, categoryById, sourceById) {
        when (viewPrefs.groupMode) {
            LibraryGroupMode.UNGROUPED -> listOf(null to shown)
            LibraryGroupMode.TYPE -> buildList {
                val anime = shown.filter { it.type == "anime" }
                val manga = shown.filter { it.type != "anime" }
                if (anime.isNotEmpty()) add("Anime" to anime)
                if (manga.isNotEmpty()) add("Manga" to manga)
            }
            LibraryGroupMode.CATEGORIES -> {
                val buckets = linkedMapOf<String, MutableList<FavoriteDto>>()
                shown.forEach { item ->
                    if (item.categories.isEmpty()) {
                        buckets.getOrPut("Uncategorized") { mutableListOf() }.add(item)
                    } else {
                        item.categories.forEach { cid ->
                            val cname = categoryById[cid]?.name ?: "Category #$cid"
                            buckets.getOrPut(cname) { mutableListOf() }.add(item)
                        }
                    }
                }
                buckets.entries.map { it.key to it.value.toList() }
            }
            LibraryGroupMode.SOURCES -> {
                shown.groupBy { sourceById[it.sourceId]?.name ?: "Source ${it.sourceId}" }
                    .entries
                    .sortedBy { it.key.lowercase() }
                    .map { it.key to it.value }
            }
        }
    }

    fun openItem(item: FavoriteDto) {
        if (item.type == "anime") {
            onOpenAnimeDetail(item.sourceId, item.url, item.title, item.thumbnailUrl)
        } else {
            onOpenMangaDetail(item.sourceId, item.url, item.title, item.thumbnailUrl)
        }
    }

    val hasActiveFilterOrGroup = filters.isActive || viewPrefs.groupMode != LibraryGroupMode.UNGROUPED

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
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text("Library", style = MaterialTheme.typography.headlineMedium)
                if (viewPrefs.showItemCount) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${shown.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MiwayomiColors.Text,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MiwayomiColors.Panel2)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Row {
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "Search library",
                        tint = if (searchOpen) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                    )
                }
                IconButton(onClick = { showSheet = true }) {
                    Icon(
                        Icons.Rounded.FilterList,
                        contentDescription = "Filter, Sort, Display & Group",
                        tint = if (hasActiveFilterOrGroup) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                    )
                }
                IconButton(onClick = { showManageCats = true }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Label,
                        contentDescription = "Manage Categories",
                        tint = MiwayomiColors.Text,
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
                placeholder = { Text("Filter library…", color = MiwayomiColors.Muted) },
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

        if (viewPrefs.showCategoryTabs) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    val allCount = if (viewPrefs.showItemCount) " ${libraryItems.size}" else ""
                    FilterChip(
                        selected = selectedCatId == -1L,
                        onClick = { selectedCatId = -1L },
                        label = { Text("All$allCount") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MiwayomiColors.Accent,
                            selectedLabelColor = Color(0xFF140900),
                        ),
                    )
                }
                items(allCategories, key = { it.id }) { cat ->
                    val baseLabel = if (cat.name.lowercase() in duplicateNames) {
                        "${cat.name} (${cat.type.take(1).uppercase()})"
                    } else {
                        cat.name
                    }
                    val countSuffix = if (viewPrefs.showItemCount) {
                        " ${libraryItems.count { cat.id in it.categories }}"
                    } else ""
                    FilterChip(
                        selected = selectedCatId == cat.id,
                        onClick = { selectedCatId = if (selectedCatId == cat.id) -1L else cat.id },
                        label = { Text("$baseLabel$countSuffix") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MiwayomiColors.Accent,
                            selectedLabelColor = Color(0xFF140900),
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { load(isPull = true) },
            modifier = Modifier.weight(1f),
        ) {
            when {
                loading -> FullScreenLoading("Loading library…")
                error != null -> ErrorState(error!!, onRetry = { load() })
                shown.isEmpty() -> {
                    val isFiltered = selectedCatId != -1L || searchQuery.isNotBlank() || filters.isActive
                    EmptyState(
                        title = if (!isFiltered) "Your library is empty" else "No matching entries",
                        subtitle = "Browse your anime and manga sources and tap Library on any title to save it here.",
                        actionLabel = if (!isFiltered) "Browse Sources" else "Clear Filters",
                        onAction = {
                            if (!isFiltered) onOpenBrowse()
                            else {
                                selectedCatId = -1L
                                searchQuery = ""
                                filters = LibraryFilterState()
                            }
                        },
                    )
                }
                viewPrefs.displayMode == LibraryDisplayMode.LIST -> {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        groupedSections.forEach { (header, sectionItems) ->
                            if (header != null) {
                                item(key = "lhdr_$header") {
                                    Text(
                                        text = if (viewPrefs.showItemCount) "$header (${sectionItems.size})" else header,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MiwayomiColors.AccentHi,
                                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                    )
                                }
                            }
                            items(sectionItems, key = { "${header.orEmpty()}|${it.sourceId}|${it.url}" }) { item ->
                                MediaListRow(
                                    title = item.title,
                                    proxiedThumb = viewModel.api.proxyUrl(item.sourceId, item.thumbnailUrl),
                                    subtitle = if (viewPrefs.showSubtitle) item.lastReadName else null,
                                    badge = if (viewPrefs.showTypeBadge) (if (item.type == "anime") "ANIME" else "MANGA") else null,
                                    langBadge = if (viewPrefs.showLanguage) sourceById[item.sourceId]?.lang else null,
                                    isFavorite = viewPrefs.showFavoriteHeart && "${item.sourceId}|${item.url}" in favoriteKeys,
                                    onClick = { openItem(item) },
                                    onLongClick = { actionTarget = item },
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(viewPrefs.itemsPerRow.coerceIn(2, 6)),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        groupedSections.forEach { (header, sectionItems) ->
                            if (header != null) {
                                item(key = "ghdr_$header", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = if (viewPrefs.showItemCount) "$header (${sectionItems.size})" else header,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MiwayomiColors.AccentHi,
                                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                    )
                                }
                            }
                            items(sectionItems, key = { "${header.orEmpty()}|${it.sourceId}|${it.url}" }) { item ->
                                MediaCard(
                                    title = item.title,
                                    proxiedThumb = viewModel.api.proxyUrl(item.sourceId, item.thumbnailUrl),
                                    subtitle = if (viewPrefs.showSubtitle) item.lastReadName else null,
                                    badge = if (viewPrefs.showTypeBadge) (if (item.type == "anime") "ANIME" else "MANGA") else null,
                                    langBadge = if (viewPrefs.showLanguage) sourceById[item.sourceId]?.lang else null,
                                    isFavorite = viewPrefs.showFavoriteHeart && "${item.sourceId}|${item.url}" in favoriteKeys,
                                    compactTitleOverlay = viewPrefs.displayMode == LibraryDisplayMode.COMPACT_GRID,
                                    coverOnly = viewPrefs.displayMode == LibraryDisplayMode.COVER_ONLY_GRID,
                                    onClick = { openItem(item) },
                                    onLongClick = { actionTarget = item },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSheet) {
        LibrarySettingsSheet(
            filters = filters,
            viewPrefs = viewPrefs,
            onFiltersChange = { filters = it },
            onViewPrefsChange = { next ->
                scope.launch { viewModel.sessionStore.updateLibraryView(next) }
            },
            onShuffleRandom = { randomSeed = Random.nextInt() },
            onDismiss = { showSheet = false },
        )
    }

    actionTarget?.let { item ->
        val key = "${item.sourceId}|${item.url}"
        val isFav = key in favoriteKeys
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            containerColor = MiwayomiColors.Panel,
            title = { Text(item.title, color = MiwayomiColors.Text, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                actionTarget = null
                                catEditTarget = item
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = null, tint = MiwayomiColors.AccentHi)
                        Spacer(Modifier.width(12.dp))
                        Text("Assign categories", color = MiwayomiColors.Text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                actionTarget = null
                                scope.launch {
                                    if (isFav) {
                                        runCatching { viewModel.api.favoriteRemove(item.sourceId, item.url) }
                                        favoriteKeys = favoriteKeys - key
                                    } else {
                                        runCatching {
                                            viewModel.api.favoriteAdd(
                                                FavoriteReqDto(item.sourceId, item.url, item.title, item.thumbnailUrl, item.type),
                                            )
                                        }
                                        favoriteKeys = favoriteKeys + key
                                    }
                                    viewModel.notifyDataChanged()
                                }
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = MiwayomiColors.Fav,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(if (isFav) "Remove from Favorites" else "Add to Favorites", color = MiwayomiColors.Text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                actionTarget = null
                                scope.launch {
                                    runCatching { viewModel.api.libraryRemove(item.sourceId, item.url) }
                                    libraryItems = libraryItems.filterNot { it.sourceId == item.sourceId && it.url == item.url }
                                    viewModel.notifyDataChanged()
                                }
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.BookmarkRemove, contentDescription = null, tint = MiwayomiColors.Danger)
                        Spacer(Modifier.width(12.dp))
                        Text("Remove from Library", color = MiwayomiColors.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionTarget = null }) { Text("Close", color = MiwayomiColors.Muted) }
            },
        )
    }

    catEditTarget?.let { item ->
        val cats = if (item.type == "anime") categories.anime else categories.manga
        CategoryPickerDialog(
            title = "Categories · ${item.title}",
            categories = cats,
            selectedIds = item.categories,
            onDismiss = { catEditTarget = null },
            onConfirm = { picked ->
                catEditTarget = null
                scope.launch {
                    runCatching { viewModel.api.librarySetCategories(item.sourceId, item.url, picked) }
                    libraryItems = libraryItems.map {
                        if (it.sourceId == item.sourceId && it.url == item.url) it.copy(categories = picked) else it
                    }
                    viewModel.notifyDataChanged()
                }
            },
        )
    }

    if (showManageCats) {
        ManageCategoriesDialog(
            categories = categories,
            onDismiss = { showManageCats = false },
            onCreate = { type, name ->
                scope.launch {
                    runCatching { viewModel.api.categoryCreate(type, name) }
                    load()
                }
            },
            onRename = { id, newName ->
                scope.launch {
                    runCatching { viewModel.api.categoryRename(id, newName) }
                    load()
                }
            },
            onDelete = { id ->
                scope.launch {
                    runCatching { viewModel.api.categoryDelete(id) }
                    if (selectedCatId == id) selectedCatId = -1L
                    load()
                }
            },
        )
    }
}

@Composable
private fun ManageCategoriesDialog(
    categories: CategoriesRespDto,
    onDismiss: () -> Unit,
    onCreate: (type: String, name: String) -> Unit,
    onRename: (id: Long, newName: String) -> Unit,
    onDelete: (id: Long) -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf("anime") }
    var renamingCat by remember { mutableStateOf<CategoryDto?>(null) }
    var renameText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MiwayomiColors.Panel,
        title = { Text("Manage Categories", color = MiwayomiColors.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = newType == "anime", onClick = { newType = "anime" }, label = { Text("Anime") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = newType == "manga", onClick = { newType = "manga" }, label = { Text("Manga") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onCreate(newType, newName.trim())
                                newName = ""
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add", tint = MiwayomiColors.AccentHi)
                    }
                }
                val list = categories.anime + categories.manga
                if (list.isEmpty()) {
                    Text("No custom categories yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(list, key = { it.id }) { cat ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${cat.name} (${cat.type})",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = {
                                    renamingCat = cat
                                    renameText = cat.name
                                }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = MiwayomiColors.Muted)
                                }
                                IconButton(onClick = { onDelete(cat.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MiwayomiColors.Danger)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
            ) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MiwayomiColors.Muted) }
        },
    )

    renamingCat?.let { cat ->
        AlertDialog(
            onDismissRequest = { renamingCat = null },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Rename Category", color = MiwayomiColors.Text) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameText.isNotBlank()) onRename(cat.id, renameText.trim())
                        renamingCat = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingCat = null }) { Text("Cancel", color = MiwayomiColors.Muted) }
            },
        )
    }
}
