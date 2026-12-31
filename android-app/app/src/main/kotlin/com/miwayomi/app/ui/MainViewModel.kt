package com.miwayomi.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.miwayomi.app.data.model.AuthStatusDto
import com.miwayomi.app.data.model.HealthDto
import com.miwayomi.app.data.model.SourceDto
import com.miwayomi.app.data.storage.AppPrefs
import com.miwayomi.app.data.storage.SessionStore
import com.miwayomi.app.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.URI

sealed interface ConnectionState {
    data object Booting : ConnectionState
    data object NeedsConnect : ConnectionState
    data class Ready(val serverUrl: String, val authStatus: AuthStatusDto, val health: HealthDto?) : ConnectionState
}

class MainViewModel(val container: AppContainer) : ViewModel() {
    val api = container.api
    val sessionStore = container.sessionStore

    val prefs: StateFlow<AppPrefs> = sessionStore.prefsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPrefs())

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Booting)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _mangaSources = MutableStateFlow<List<SourceDto>>(emptyList())
    val mangaSources: StateFlow<List<SourceDto>> = _mangaSources.asStateFlow()

    private val _animeSources = MutableStateFlow<List<SourceDto>>(emptyList())
    val animeSources: StateFlow<List<SourceDto>> = _animeSources.asStateFlow()

    private val _extensionIcons = MutableStateFlow<Map<String, String>>(emptyMap())
    val extensionIcons: StateFlow<Map<String, String>> = _extensionIcons.asStateFlow()

    private val _refreshTick = MutableStateFlow(0)
    val refreshTick: StateFlow<Int> = _refreshTick.asStateFlow()

    init {
        bootstrap()
    }

    fun bootstrap() {
        viewModelScope.launch {
            _connectionState.value = ConnectionState.Booting
            val saved = sessionStore.current()
            if (saved.serverUrl.isBlank()) {
                _connectionState.value = ConnectionState.NeedsConnect
                return@launch
            }
            val normalized = SessionStore.normalizeServerUrl(saved.serverUrl)
            api.setServerUrl(normalized)
            if (saved.sessionHost.isNotBlank() && saved.sessionCookie.isNotBlank()) {
                api.cookieJar.hydrate(saved.sessionHost, saved.sessionCookie)
            }
            val status = runCatching { api.authStatus(normalized) }.getOrNull()
            if (status == null) {
                _connectionState.value = ConnectionState.NeedsConnect
                return@launch
            }
            if (status.enabled && !status.authenticated) {
                _connectionState.value = ConnectionState.NeedsConnect
                return@launch
            }
            val health = runCatching { api.health(normalized) }.getOrNull()
            _connectionState.value = ConnectionState.Ready(normalized, status, health)
            loadSources()
        }
    }

    fun onConnected(serverUrl: String, authStatus: AuthStatusDto, health: HealthDto?) {
        viewModelScope.launch {
            val normalized = SessionStore.normalizeServerUrl(serverUrl)
            sessionStore.setServerUrl(normalized)
            api.setServerUrl(normalized)
            authStatus.username?.let { sessionStore.setUsername(it) }
            _connectionState.value = ConnectionState.Ready(normalized, authStatus, health)
            loadSources()
        }
    }

    fun loadSources() {
        viewModelScope.launch {
            runCatching { api.sources() }.onSuccess { list ->
                _mangaSources.value = list.manga
                _animeSources.value = list.anime
            }
            loadExtensionIcons()
        }
    }

    fun mergeExtensionIcons(updates: Map<String, String>) {
        if (updates.isEmpty()) return
        _extensionIcons.value = _extensionIcons.value + updates
    }

    fun loadExtensionIcons() {
        viewModelScope.launch {
            val base = api.baseUrl.trimEnd('/')
            val installed = runCatching { api.extensionsInstalled().extensions }.getOrDefault(emptyList())
            val map = _extensionIcons.value.toMutableMap()
            installed.forEach { ext ->
                if (ext.pkg.isNotBlank()) {
                    val raw = ext.icon.trim()
                    when {
                        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> map[ext.pkg] = raw
                        raw.startsWith("/") && base.isNotBlank() -> map[ext.pkg] = "$base$raw"
                    }
                }
            }
            if (map.isNotEmpty()) _extensionIcons.value = map

            // If any installed extension still lacks an icon URL, resolve from saved repos
            if (installed.any { it.pkg.isNotBlank() && it.pkg !in map }) {
                val installedPkgs = installed.mapNotNull { it.pkg.takeIf(String::isNotBlank) }.toSet()
                val repos = runCatching { api.extensionsRepos().repos }.getOrDefault(emptyList())
                repos.forEach { rUrl ->
                    launch {
                        runCatching { api.extensionsRepoList(rUrl, installedPkgs) }.onSuccess { res ->
                            val rBase = rUrl.substringBeforeLast('/')
                            val additions = mutableMapOf<String, String>()
                            res.extensions.forEach { e ->
                                if (e.pkg.isNotBlank() && e.pkg !in _extensionIcons.value) {
                                    val raw = e.icon.trim()
                                    val url = when {
                                        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                                        raw.startsWith("/") && base.isNotBlank() -> "$base$raw"
                                        raw.isNotEmpty() -> "$rBase/${raw.trimStart('/')}"
                                        else -> "$rBase/icon/${e.pkg}.png"
                                    }
                                    additions[e.pkg] = url
                                }
                            }
                            mergeExtensionIcons(additions)
                        }
                    }
                }
            }
        }
    }

    fun notifyDataChanged() {
        _refreshTick.value += 1
    }

    fun signOut() {
        viewModelScope.launch {
            runCatching { api.logout() }
            api.cookieJar.clear()
            _mangaSources.value = emptyList()
            _animeSources.value = emptyList()
            _connectionState.value = ConnectionState.NeedsConnect
        }
    }

    fun switchServer() {
        viewModelScope.launch {
            api.cookieJar.clear()
            sessionStore.clearAllConnection()
            api.setServerUrl("")
            _mangaSources.value = emptyList()
            _animeSources.value = emptyList()
            _connectionState.value = ConnectionState.NeedsConnect
        }
    }

    fun handleUnauthorized() {
        api.cookieJar.clear()
        _connectionState.value = ConnectionState.NeedsConnect
    }

    fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
}
