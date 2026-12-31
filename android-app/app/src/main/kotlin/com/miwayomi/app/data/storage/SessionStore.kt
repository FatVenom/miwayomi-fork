package com.miwayomi.app.data.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "miwayomi_prefs")

enum class ReaderMode(val label: String) {
    VERTICAL("Vertical (Webtoon)"),
    LTR("Left to Right"),
    RTL("Right to Left"),
}

enum class LibraryDisplayMode(val label: String) {
    COMPACT_GRID("Compact grid"),
    COMFORTABLE_GRID("Comfortable grid"),
    COVER_ONLY_GRID("Cover-only grid"),
    LIST("List"),
}

enum class LibrarySortMode(val label: String) {
    ALPHABETICAL("Alphabetically"),
    DATE_ADDED("Date added"),
    LAST_SEEN("Last seen / read"),
    SOURCE("Source"),
    RANDOM("Random"),
}

enum class LibraryGroupMode(val label: String) {
    UNGROUPED("Ungrouped"),
    TYPE("Anime / Manga"),
    CATEGORIES("Categories"),
    SOURCES("Sources"),
}

data class LibraryViewPrefs(
    val displayMode: LibraryDisplayMode = LibraryDisplayMode.COMFORTABLE_GRID,
    val itemsPerRow: Int = 3,
    val sortMode: LibrarySortMode = LibrarySortMode.DATE_ADDED,
    val sortAscending: Boolean = false,
    val groupMode: LibraryGroupMode = LibraryGroupMode.UNGROUPED,
    val showTypeBadge: Boolean = true,
    val showFavoriteHeart: Boolean = true,
    val showLanguage: Boolean = false,
    val showSubtitle: Boolean = true,
    val showCategoryTabs: Boolean = true,
    val showItemCount: Boolean = true,
)

data class AppPrefs(
    val serverUrl: String = "",
    val username: String = "",
    val readerMode: ReaderMode = ReaderMode.VERTICAL,
    val autoPlayNext: Boolean = true,
    val preferHighestQuality: Boolean = true,
    val splitLibraryByType: Boolean = false,
    val volumeKeyPaging: Boolean = true,
    val libraryView: LibraryViewPrefs = LibraryViewPrefs(),
    val sessionCookie: String = "",
    val sessionHost: String = "",
)

class SessionStore(private val context: Context) {
    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val USERNAME = stringPreferencesKey("username")
        val READER_MODE = stringPreferencesKey("reader_mode")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val PREFER_HIGHEST_QUALITY = booleanPreferencesKey("prefer_highest_quality")
        val SPLIT_LIBRARY_BY_TYPE = booleanPreferencesKey("split_library_by_type")
        val VOLUME_KEY_PAGING = booleanPreferencesKey("volume_key_paging")
        val LIB_DISPLAY_MODE = stringPreferencesKey("lib_display_mode")
        val LIB_ITEMS_PER_ROW = intPreferencesKey("lib_items_per_row")
        val LIB_SORT_MODE = stringPreferencesKey("lib_sort_mode")
        val LIB_SORT_ASC = booleanPreferencesKey("lib_sort_asc")
        val LIB_GROUP_MODE = stringPreferencesKey("lib_group_mode")
        val LIB_SHOW_BADGE = booleanPreferencesKey("lib_show_badge")
        val LIB_SHOW_HEART = booleanPreferencesKey("lib_show_heart")
        val LIB_SHOW_LANG = booleanPreferencesKey("lib_show_lang")
        val LIB_SHOW_SUBTITLE = booleanPreferencesKey("lib_show_subtitle")
        val LIB_SHOW_CAT_TABS = booleanPreferencesKey("lib_show_cat_tabs")
        val LIB_SHOW_COUNT = booleanPreferencesKey("lib_show_count")
        val SESSION_COOKIE = stringPreferencesKey("session_cookie")
        val SESSION_HOST = stringPreferencesKey("session_host")
    }

    val prefsFlow: Flow<AppPrefs> = context.dataStore.data.map { p ->
        val modeName = p[Keys.READER_MODE] ?: ReaderMode.VERTICAL.name
        val splitLegacy = p[Keys.SPLIT_LIBRARY_BY_TYPE] ?: false
        val displayMode = runCatching {
            LibraryDisplayMode.valueOf(p[Keys.LIB_DISPLAY_MODE] ?: LibraryDisplayMode.COMFORTABLE_GRID.name)
        }.getOrDefault(LibraryDisplayMode.COMFORTABLE_GRID)
        val sortMode = runCatching {
            LibrarySortMode.valueOf(p[Keys.LIB_SORT_MODE] ?: LibrarySortMode.DATE_ADDED.name)
        }.getOrDefault(LibrarySortMode.DATE_ADDED)
        val groupModeRaw = p[Keys.LIB_GROUP_MODE]
        val groupMode = if (groupModeRaw != null) {
            runCatching { LibraryGroupMode.valueOf(groupModeRaw) }.getOrDefault(LibraryGroupMode.UNGROUPED)
        } else if (splitLegacy) {
            LibraryGroupMode.TYPE
        } else {
            LibraryGroupMode.UNGROUPED
        }
        AppPrefs(
            serverUrl = p[Keys.SERVER_URL].orEmpty(),
            username = p[Keys.USERNAME].orEmpty(),
            readerMode = runCatching { ReaderMode.valueOf(modeName) }.getOrDefault(ReaderMode.VERTICAL),
            autoPlayNext = p[Keys.AUTO_PLAY_NEXT] ?: true,
            preferHighestQuality = p[Keys.PREFER_HIGHEST_QUALITY] ?: true,
            splitLibraryByType = splitLegacy,
            volumeKeyPaging = p[Keys.VOLUME_KEY_PAGING] ?: true,
            libraryView = LibraryViewPrefs(
                displayMode = displayMode,
                itemsPerRow = (p[Keys.LIB_ITEMS_PER_ROW] ?: 3).coerceIn(2, 6),
                sortMode = sortMode,
                sortAscending = p[Keys.LIB_SORT_ASC] ?: false,
                groupMode = groupMode,
                showTypeBadge = p[Keys.LIB_SHOW_BADGE] ?: true,
                showFavoriteHeart = p[Keys.LIB_SHOW_HEART] ?: true,
                showLanguage = p[Keys.LIB_SHOW_LANG] ?: false,
                showSubtitle = p[Keys.LIB_SHOW_SUBTITLE] ?: true,
                showCategoryTabs = p[Keys.LIB_SHOW_CAT_TABS] ?: true,
                showItemCount = p[Keys.LIB_SHOW_COUNT] ?: true,
            ),
            sessionCookie = p[Keys.SESSION_COOKIE].orEmpty(),
            sessionHost = p[Keys.SESSION_HOST].orEmpty(),
        )
    }

    suspend fun current(): AppPrefs = prefsFlow.first()

    suspend fun setServerUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        context.dataStore.edit { p ->
            val old = p[Keys.SERVER_URL].orEmpty()
            p[Keys.SERVER_URL] = normalized
            if (old != normalized) {
                p[Keys.SESSION_COOKIE] = ""
                p[Keys.SESSION_HOST] = ""
            }
        }
    }

    suspend fun setUsername(username: String) {
        context.dataStore.edit { it[Keys.USERNAME] = username }
    }

    suspend fun setReaderMode(mode: ReaderMode) {
        context.dataStore.edit { it[Keys.READER_MODE] = mode.name }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setPreferHighestQuality(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PREFER_HIGHEST_QUALITY] = enabled }
    }

    suspend fun setSplitLibraryByType(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SPLIT_LIBRARY_BY_TYPE] = enabled }
    }

    suspend fun setVolumeKeyPaging(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOLUME_KEY_PAGING] = enabled }
    }

    suspend fun updateLibraryView(v: LibraryViewPrefs) {
        context.dataStore.edit {
            it[Keys.LIB_DISPLAY_MODE] = v.displayMode.name
            it[Keys.LIB_ITEMS_PER_ROW] = v.itemsPerRow.coerceIn(2, 6)
            it[Keys.LIB_SORT_MODE] = v.sortMode.name
            it[Keys.LIB_SORT_ASC] = v.sortAscending
            it[Keys.LIB_GROUP_MODE] = v.groupMode.name
            it[Keys.SPLIT_LIBRARY_BY_TYPE] = (v.groupMode == LibraryGroupMode.TYPE)
            it[Keys.LIB_SHOW_BADGE] = v.showTypeBadge
            it[Keys.LIB_SHOW_HEART] = v.showFavoriteHeart
            it[Keys.LIB_SHOW_LANG] = v.showLanguage
            it[Keys.LIB_SHOW_SUBTITLE] = v.showSubtitle
            it[Keys.LIB_SHOW_CAT_TABS] = v.showCategoryTabs
            it[Keys.LIB_SHOW_COUNT] = v.showItemCount
        }
    }

    suspend fun saveSessionCookie(host: String, value: String) {
        context.dataStore.edit {
            it[Keys.SESSION_HOST] = host
            it[Keys.SESSION_COOKIE] = value
        }
    }

    suspend fun clearSessionCookie() {
        context.dataStore.edit {
            it[Keys.SESSION_HOST] = ""
            it[Keys.SESSION_COOKIE] = ""
        }
    }

    suspend fun clearAllConnection() {
        context.dataStore.edit {
            it[Keys.SERVER_URL] = ""
            it[Keys.USERNAME] = ""
            it[Keys.SESSION_HOST] = ""
            it[Keys.SESSION_COOKIE] = ""
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
                s = "http://$s"
            }
            return s.trimEnd('/')
        }
    }
}
