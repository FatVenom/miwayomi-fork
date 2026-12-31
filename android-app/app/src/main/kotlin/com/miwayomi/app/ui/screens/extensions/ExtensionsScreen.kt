package com.miwayomi.app.ui.screens.extensions

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.RepoEntryDto
import com.miwayomi.app.data.model.ReposDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.EmptyState
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.components.ExtensionIcon
import com.miwayomi.app.ui.components.FullScreenLoading
import com.miwayomi.app.ui.components.SourcePrefsDialog
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.net.URLEncoder

private fun resolveExtensionIcon(
    entry: RepoEntryDto,
    serverBaseUrl: String,
    repoUrl: String? = null,
    iconCache: Map<String, String> = emptyMap(),
    isInstalledTab: Boolean = false,
): String? {
    val raw = entry.icon.trim()
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    if (raw.startsWith("/") && serverBaseUrl.isNotBlank()) {
        return "${serverBaseUrl.trimEnd('/')}$raw"
    }
    if (raw.isNotEmpty() && !repoUrl.isNullOrBlank()) {
        return "${repoUrl.substringBeforeLast('/')}/${raw.trimStart('/')}"
    }
    val cached = iconCache[entry.pkg]
    if (!cached.isNullOrBlank()) return cached
    if (!repoUrl.isNullOrBlank() && entry.pkg.isNotBlank()) {
        return "${repoUrl.substringBeforeLast('/')}/icon/${entry.pkg}.png"
    }
    if (isInstalledTab && entry.pkg.isNotBlank() && serverBaseUrl.isNotBlank()) {
        val enc = URLEncoder.encode(entry.pkg, "UTF-8")
        return "${serverBaseUrl.trimEnd('/')}/api/v1/extensions/icon?pkg=$enc&v=${entry.versionCode}"
    }
    return null
}

private fun compareVersions(a: String, b: String): Int {
    val pa = a.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
    val pb = b.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
    val n = maxOf(pa.size, pb.size)
    for (i in 0 until n) {
        val va = pa.getOrElse(i) { 0 }
        val vb = pb.getOrElse(i) { 0 }
        if (va != vb) return va.compareTo(vb)
    }
    return 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var tab by remember { mutableStateOf("installed") }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var installedError by remember { mutableStateOf<String?>(null) }
    var repoError by remember { mutableStateOf<String?>(null) }

    var installed by remember { mutableStateOf<List<RepoEntryDto>>(emptyList()) }
    var repos by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeRepoUrl by remember { mutableStateOf<String?>(null) }
    var repoEntries by remember { mutableStateOf<List<RepoEntryDto>>(emptyList()) }
    var loadingRepo by remember { mutableStateOf(false) }
    var iconByPkg by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    var installedQuery by remember { mutableStateOf("") }
    var installedTypeFilter by remember { mutableStateOf("all") } // "all", "anime", "manga"

    var repoQuery by remember { mutableStateOf("") }
    var repoFilter by remember { mutableStateOf("all") } // "all", "available", "updates", "installed"
    var hideNsfw by remember { mutableStateOf(false) }

    var expandedPkg by remember { mutableStateOf<String?>(null) }
    var newRepoUrl by remember { mutableStateOf("") }
    var showAddRepo by remember { mutableStateOf(false) }
    var installingApk by remember { mutableStateOf<String?>(null) }
    var confirmUninstall by remember { mutableStateOf<RepoEntryDto?>(null) }
    var prefsTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun loadRepo(url: String, isPull: Boolean = false) {
        scope.launch {
            activeRepoUrl = url
            if (isPull) refreshing = true else loadingRepo = true
            repoError = null
            val installedPkgs = installed.mapNotNull { it.pkg.takeIf { p -> p.isNotBlank() } }.toSet()
            runCatching { viewModel.api.extensionsRepoList(url, installedPkgs) }
                .onSuccess { res ->
                    val list = res.extensions.distinctBy { "${it.pkg}|${it.apk}|${it.name}" }
                    repoEntries = list
                    val base = url.substringBeforeLast('/')
                    val newIcons = buildMap {
                        putAll(iconByPkg)
                        list.forEach { e ->
                            if (e.pkg.isNotBlank()) {
                                val resolved = resolveExtensionIcon(e, viewModel.api.baseUrl, url)
                                    ?: "$base/icon/${e.pkg}.png"
                                putIfAbsent(e.pkg, resolved)
                            }
                        }
                    }
                    iconByPkg = newIcons
                }
                .onFailure {
                    if (it is UnauthorizedException) viewModel.handleUnauthorized()
                    else repoError = it.message ?: "Failed to load repo"
                }
            loadingRepo = false
            refreshing = false
        }
    }

    fun loadBase(isPull: Boolean = false) {
        scope.launch {
            if (isPull) refreshing = true else loading = true
            installedError = null
            try {
                val instDef = async { runCatching { viewModel.api.extensionsInstalled() } }
                val repDef = async { runCatching { viewModel.api.extensionsRepos() } }
                val instRes = instDef.await()
                val repRes = repDef.await()
                listOf(instRes, repRes).firstNotNullOfOrNull { it.exceptionOrNull() as? UnauthorizedException }?.let {
                    viewModel.handleUnauthorized()
                    return@launch
                }
                installed = instRes.getOrThrow().extensions.distinctBy { it.pkg.ifBlank { it.apk } }
                repos = repRes.getOrDefault(ReposDto()).repos
                if (activeRepoUrl == null && repos.isNotEmpty() && tab == "repos") {
                    loadRepo(repos.first())
                }
                // Warm icon map in background when server doesn't include local icons
                if (repos.isNotEmpty() && installed.any { it.icon.isBlank() && it.pkg !in iconByPkg }) {
                    val installedPkgs = installed.mapNotNull { it.pkg.takeIf { p -> p.isNotBlank() } }.toSet()
                    repos.forEach { rUrl ->
                        launch {
                            runCatching { viewModel.api.extensionsRepoList(rUrl, installedPkgs) }.onSuccess { res ->
                                val base = rUrl.substringBeforeLast('/')
                                val merged = buildMap {
                                    putAll(iconByPkg)
                                    res.extensions.forEach { e ->
                                        if (e.pkg.isNotBlank()) {
                                            val resolved = resolveExtensionIcon(e, viewModel.api.baseUrl, rUrl)
                                                ?: "$base/icon/${e.pkg}.png"
                                            putIfAbsent(e.pkg, resolved)
                                        }
                                    }
                                }
                                iconByPkg = merged
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                installedError = e.message ?: "Failed to load extensions"
            } finally {
                loading = false
                if (tab == "installed") refreshing = false
            }
        }
    }

    LaunchedEffect(Unit) { loadBase() }

    val installedByPkg = remember(installed) {
        installed.filter { it.pkg.isNotBlank() }.associateBy { it.pkg }
    }

    fun hasUpdate(entry: RepoEntryDto): Boolean {
        val inst = installedByPkg[entry.pkg] ?: return false
        return if (entry.versionCode > 0 && inst.versionCode > 0) {
            entry.versionCode > inst.versionCode
        } else {
            compareVersions(entry.version, inst.version) > 0
        }
    }

    val filteredInstalled = remember(installed, installedQuery, installedTypeFilter) {
        installed
            .filter {
                when (installedTypeFilter) {
                    "anime" -> it.isAnime
                    "manga" -> !it.isAnime
                    else -> true
                }
            }
            .filter {
                installedQuery.isBlank() ||
                    it.name.contains(installedQuery, ignoreCase = true) ||
                    it.sources.any { s -> s.name.contains(installedQuery, ignoreCase = true) }
            }
    }

    val updatesCount = remember(repoEntries, installedByPkg) {
        repoEntries.count { it.installed && hasUpdate(it) }
    }

    val filteredRepo = remember(repoEntries, repoQuery, repoFilter, hideNsfw, installedByPkg) {
        repoEntries
            .filter { !hideNsfw || !it.nsfw }
            .filter {
                when (repoFilter) {
                    "available" -> !it.installed
                    "updates" -> it.installed && hasUpdate(it)
                    "installed" -> it.installed
                    else -> true
                }
            }
            .filter {
                repoQuery.isBlank() ||
                    it.name.contains(repoQuery, ignoreCase = true) ||
                    it.lang.contains(repoQuery, ignoreCase = true) ||
                    it.pkg.contains(repoQuery, ignoreCase = true)
            }
    }

    val currentQuery = if (tab == "installed") installedQuery else repoQuery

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
            Text("Extensions", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (tab == "repos") {
                IconButton(onClick = { showAddRepo = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add repository", tint = MiwayomiColors.AccentHi)
                }
            }
            IconButton(onClick = {
                loadBase()
                if (tab == "repos" && activeRepoUrl != null) loadRepo(activeRepoUrl!!)
            }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = MiwayomiColors.AccentHi)
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            SegmentedButton(
                selected = tab == "installed",
                onClick = { tab = "installed" },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) { Text("Installed (${installed.size})", fontWeight = FontWeight.SemiBold) }
            SegmentedButton(
                selected = tab == "repos",
                onClick = {
                    tab = "repos"
                    if (activeRepoUrl == null && repos.isNotEmpty()) loadRepo(repos.first())
                },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MiwayomiColors.Accent,
                    activeContentColor = Color(0xFF140900),
                    inactiveContainerColor = MiwayomiColors.Panel2,
                    inactiveContentColor = MiwayomiColors.Text,
                ),
            ) { Text("Repositories (${repos.size})", fontWeight = FontWeight.SemiBold) }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = currentQuery,
            onValueChange = {
                if (tab == "installed") installedQuery = it else repoQuery = it
            },
            placeholder = { Text(if (tab == "installed") "Search installed…" else "Search repo extensions…", color = MiwayomiColors.Muted) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MiwayomiColors.Muted) },
            trailingIcon = {
                if (currentQuery.isNotEmpty()) {
                    IconButton(onClick = {
                        if (tab == "installed") installedQuery = "" else repoQuery = ""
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (tab == "installed") {
                listOf("all" to "All", "anime" to "Anime", "manga" to "Manga").forEach { (id, label) ->
                    item {
                        FilterChip(
                            selected = installedTypeFilter == id,
                            onClick = { installedTypeFilter = id },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MiwayomiColors.AccentDim,
                                selectedLabelColor = MiwayomiColors.AccentHi,
                            ),
                        )
                    }
                }
            } else {
                listOf(
                    "all" to "All",
                    "updates" to "Updates ($updatesCount)",
                    "available" to "Not Installed",
                    "installed" to "Installed",
                ).forEach { (id, label) ->
                    item {
                        FilterChip(
                            selected = repoFilter == id,
                            onClick = { repoFilter = id },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MiwayomiColors.AccentDim,
                                selectedLabelColor = MiwayomiColors.AccentHi,
                            ),
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = hideNsfw,
                        onClick = { hideNsfw = !hideNsfw },
                        label = { Text("Hide NSFW") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MiwayomiColors.Accent,
                            selectedLabelColor = Color(0xFF140900),
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                if (tab == "repos" && activeRepoUrl != null) {
                    loadRepo(activeRepoUrl!!, isPull = true)
                    loadBase()
                } else {
                    loadBase(isPull = true)
                }
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                loading -> FullScreenLoading("Loading extensions…")
                installedError != null && tab == "installed" -> ErrorState(installedError!!, onRetry = { loadBase() })
                tab == "installed" -> {
                    if (filteredInstalled.isEmpty()) {
                        EmptyState("No matching installed extensions", "Switch to Repositories to add a repo and install extensions.")
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filteredInstalled, key = { it.pkg.ifBlank { it.apk } }) { ext ->
                                val isExpanded = expandedPkg == ext.pkg
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MiwayomiColors.Panel)
                                        .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                        .padding(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedPkg = if (isExpanded) null else ext.pkg },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ExtensionIcon(
                                            iconUrl = resolveExtensionIcon(
                                                entry = ext,
                                                serverBaseUrl = viewModel.api.baseUrl,
                                                iconCache = iconByPkg,
                                                isInstalledTab = true,
                                            ),
                                            name = ext.name,
                                            modifier = Modifier.size(40.dp),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    ext.name,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    if (ext.isAnime) "ANIME" else "MANGA",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF140900),
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MiwayomiColors.Accent)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            Text(
                                                "v${ext.version} · ${ext.lang.uppercase().ifBlank { "ALL" }} · ${ext.sources.size} source(s)",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                        IconButton(onClick = { confirmUninstall = ext }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Uninstall", tint = MiwayomiColors.Danger)
                                        }
                                        Icon(
                                            if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = MiwayomiColors.Muted,
                                        )
                                    }

                                    AnimatedVisibility(visible = isExpanded) {
                                        Column(
                                            modifier = Modifier.padding(top = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ext.sources.forEach { src ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MiwayomiColors.Panel2)
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(src.name, style = MaterialTheme.typography.bodyLarge)
                                                        Text(src.lang.uppercase(), style = MaterialTheme.typography.labelSmall)
                                                    }
                                                    if (src.configurable && src.id.isNotBlank()) {
                                                        IconButton(onClick = { prefsTarget = src.id to src.name }) {
                                                            Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = MiwayomiColors.AccentHi)
                                                        }
                                                    }
                                                    Switch(
                                                        checked = src.enabled,
                                                        onCheckedChange = { on ->
                                                            scope.launch {
                                                                runCatching { viewModel.api.sourceToggle(listOf(src.id), on) }
                                                                    .onSuccess {
                                                                        installed = installed.map { e ->
                                                                            if (e.pkg == ext.pkg) {
                                                                                e.copy(sources = e.sources.map { s -> if (s.id == src.id) s.copy(enabled = on) else s })
                                                                            } else e
                                                                        }
                                                                        viewModel.loadSources()
                                                                    }
                                                            }
                                                        },
                                                        colors = SwitchDefaults.colors(checkedTrackColor = MiwayomiColors.Accent),
                                                    )
                                                }
                                            }
                                        }
                                    }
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
                        if (repos.isEmpty()) {
                            item {
                                EmptyState(
                                    "No repositories saved",
                                    "Tap + above to add a Tachiyomi/Aniyomi index.min.json or index.pb repository URL.",
                                    actionLabel = "Add Repository",
                                    onAction = { showAddRepo = true },
                                )
                            }
                        } else {
                            items(repos, key = { it }) { repoUrl ->
                                val selected = repoUrl == activeRepoUrl
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) MiwayomiColors.AccentDim else MiwayomiColors.Panel)
                                        .border(
                                            1.dp,
                                            if (selected) MiwayomiColors.Accent else MiwayomiColors.Border.copy(alpha = 0.6f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { loadRepo(repoUrl) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        repoUrl,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = {
                                        scope.launch {
                                            val updated = repos.filterNot { it == repoUrl }
                                            runCatching { viewModel.api.extensionsSaveRepos(updated) }
                                                .onSuccess {
                                                    repos = updated
                                                    if (activeRepoUrl == repoUrl) {
                                                        activeRepoUrl = updated.firstOrNull()
                                                        repoEntries = emptyList()
                                                        repoError = null
                                                    }
                                                }
                                        }
                                    }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Remove repo", tint = MiwayomiColors.Muted)
                                    }
                                }
                            }
                        }

                        if (loadingRepo) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MiwayomiColors.Accent)
                                }
                            }
                        } else if (repoError != null && activeRepoUrl != null) {
                            item { ErrorState(repoError!!, onRetry = { loadRepo(activeRepoUrl!!) }) }
                        } else if (activeRepoUrl != null) {
                            item {
                                Text(
                                    "Available (${filteredRepo.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MiwayomiColors.AccentHi,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            val isOutdatedPlaceholder = repoEntries.size == 1 &&
                                repoEntries.first().name.contains("outdated", ignoreCase = true) &&
                                activeRepoUrl!!.endsWith("index.min.json", ignoreCase = true)
                            if (isOutdatedPlaceholder) {
                                item {
                                    val pbUrl = activeRepoUrl!!.replace(Regex("index\\.min\\.json$", RegexOption.IGNORE_CASE), "index.pb")
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MiwayomiColors.Panel2)
                                            .border(1.dp, MiwayomiColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            "This repository stopped serving index.min.json and now uses index.pb (supported by miwayomi).",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MiwayomiColors.Text,
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val old = activeRepoUrl!!
                                                scope.launch {
                                                    val updated = repos.map { if (it == old) pbUrl else it }.distinct()
                                                    runCatching { viewModel.api.extensionsSaveRepos(updated) }
                                                        .onSuccess {
                                                            repos = updated
                                                            loadRepo(pbUrl)
                                                        }
                                                }
                                            },
                                        ) {
                                            Text("Switch to index.pb", color = MiwayomiColors.AccentHi, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            itemsIndexed(filteredRepo, key = { idx, it -> "${idx}_${it.pkg}_${it.apk}" }) { _, entry ->
                                val isBusy = installingApk == entry.apk
                                val inst = installedByPkg[entry.pkg]
                                val canUpdate = entry.installed && inst != null && hasUpdate(entry)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MiwayomiColors.Panel)
                                        .border(
                                            1.dp,
                                            if (canUpdate) MiwayomiColors.Accent.copy(alpha = 0.55f) else MiwayomiColors.Border.copy(alpha = 0.6f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ExtensionIcon(
                                        iconUrl = resolveExtensionIcon(
                                            entry = entry,
                                            serverBaseUrl = viewModel.api.baseUrl,
                                            repoUrl = activeRepoUrl,
                                            iconCache = iconByPkg,
                                        ),
                                        name = entry.name,
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                        val versionText = if (canUpdate) {
                                            "v${inst.version} → v${entry.version}"
                                        } else {
                                            "v${entry.version}"
                                        }
                                        Text(
                                            "$versionText · ${entry.lang.uppercase()}${if (entry.nsfw) " · NSFW" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (canUpdate) MiwayomiColors.AccentHi else MiwayomiColors.Muted,
                                        )
                                    }
                                    when {
                                        isBusy -> CircularProgressIndicator(
                                            color = MiwayomiColors.Accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        canUpdate -> IconButton(
                                            onClick = {
                                                val repo = activeRepoUrl ?: return@IconButton
                                                scope.launch {
                                                    installingApk = entry.apk
                                                    runCatching { viewModel.api.extensionInstall(repo, entry.apk) }
                                                        .onSuccess { res ->
                                                            if (res.ok) {
                                                                Toast.makeText(context, "Updated ${res.name ?: entry.name}", Toast.LENGTH_SHORT).show()
                                                                viewModel.loadSources()
                                                                loadBase()
                                                            } else {
                                                                Toast.makeText(context, res.error ?: "Update failed", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                        .onFailure {
                                                            Toast.makeText(context, it.message ?: "Update failed", Toast.LENGTH_LONG).show()
                                                        }
                                                    installingApk = null
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = "Update", tint = MiwayomiColors.AccentHi)
                                        }
                                        entry.installed -> Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Installed",
                                            tint = MiwayomiColors.Success,
                                        )
                                        else -> IconButton(
                                            onClick = {
                                                val repo = activeRepoUrl ?: return@IconButton
                                                scope.launch {
                                                    installingApk = entry.apk
                                                    runCatching { viewModel.api.extensionInstall(repo, entry.apk) }
                                                        .onSuccess { res ->
                                                            if (res.ok) {
                                                                Toast.makeText(context, "Installed ${res.name ?: entry.name}", Toast.LENGTH_SHORT).show()
                                                                repoEntries = repoEntries.map { if (it.apk == entry.apk) it.copy(installed = true) else it }
                                                                viewModel.loadSources()
                                                                loadBase()
                                                            } else {
                                                                Toast.makeText(context, res.error ?: "Install failed", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                        .onFailure {
                                                            Toast.makeText(context, it.message ?: "Install failed", Toast.LENGTH_LONG).show()
                                                        }
                                                    installingApk = null
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Rounded.Download, contentDescription = "Install", tint = MiwayomiColors.AccentHi)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRepo) {
        AlertDialog(
            onDismissRequest = { showAddRepo = false },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Add Repository", color = MiwayomiColors.Text) },
            text = {
                OutlinedTextField(
                    value = newRepoUrl,
                    onValueChange = { newRepoUrl = it },
                    placeholder = { Text("https://…/index.min.json or index.pb") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newRepoUrl.trim()
                        if (trimmed.startsWith("http")) {
                            scope.launch {
                                val updated = (repos + trimmed).distinct()
                                runCatching { viewModel.api.extensionsSaveRepos(updated) }
                                    .onSuccess {
                                        repos = updated
                                        newRepoUrl = ""
                                        showAddRepo = false
                                        loadRepo(trimmed)
                                    }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddRepo = false }) { Text("Cancel", color = MiwayomiColors.Muted) }
            },
        )
    }

    confirmUninstall?.let { ext ->
        AlertDialog(
            onDismissRequest = { confirmUninstall = null },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Uninstall ${ext.name}?", color = MiwayomiColors.Text) },
            text = { Text("This removes the extension from your miwayomi server.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(
                    onClick = {
                        val target = ext
                        confirmUninstall = null
                        scope.launch {
                            runCatching { viewModel.api.extensionUninstall(target.pkg) }
                                .onSuccess {
                                    installed = installed.filterNot { it.pkg == target.pkg }
                                    repoEntries = repoEntries.map { if (it.pkg == target.pkg) it.copy(installed = false) else it }
                                    viewModel.loadSources()
                                    Toast.makeText(context, "Uninstalled ${target.name}", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "Uninstall failed", Toast.LENGTH_LONG).show() }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Danger),
                ) { Text("Uninstall", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstall = null }) { Text("Cancel", color = MiwayomiColors.Muted) }
            },
        )
    }

    prefsTarget?.let { (id, name) ->
        SourcePrefsDialog(
            viewModel = viewModel,
            sourceId = id,
            sourceName = name,
            onDismiss = { prefsTarget = null },
        )
    }
}
