package com.miwayomi.app.ui.navigation

import android.util.Base64

fun encodeArg(value: String): String =
    if (value.isEmpty()) "_"
    else Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

fun decodeArg(value: String): String =
    if (value == "_") ""
    else runCatching {
        String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    }.getOrDefault("")

object Routes {
    const val CONNECT = "connect"
    const val LIBRARY = "library"
    const val BROWSE = "browse"
    const val FAVORITES = "favorites"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val EXTENSIONS = "extensions"

    const val SOURCE_CATALOG = "catalog/{type}/{sourceId}/{sourceName}"
    fun sourceCatalog(type: String, sourceId: String, sourceName: String): String =
        "catalog/$type/${encodeArg(sourceId)}/${encodeArg(sourceName)}"

    const val MANGA_DETAIL = "manga/{sourceId}/{url}/{title}/{thumb}"
    fun mangaDetail(sourceId: String, url: String, title: String, thumb: String?): String =
        "manga/${encodeArg(sourceId)}/${encodeArg(url)}/${encodeArg(title)}/${encodeArg(thumb.orEmpty())}"

    const val ANIME_DETAIL = "anime/{sourceId}/{url}/{title}/{thumb}"
    fun animeDetail(sourceId: String, url: String, title: String, thumb: String?): String =
        "anime/${encodeArg(sourceId)}/${encodeArg(url)}/${encodeArg(title)}/${encodeArg(thumb.orEmpty())}"

    const val MANGA_READER = "reader/{sourceId}/{mangaUrl}/{mangaTitle}/{thumb}/{chapterUrl}/{chapterName}"
    fun mangaReader(
        sourceId: String,
        mangaUrl: String,
        mangaTitle: String,
        thumb: String?,
        chapterUrl: String,
        chapterName: String,
    ): String =
        "reader/${encodeArg(sourceId)}/${encodeArg(mangaUrl)}/${encodeArg(mangaTitle)}/${encodeArg(thumb.orEmpty())}/${encodeArg(chapterUrl)}/${encodeArg(chapterName)}"

    const val ANIME_PLAYER = "player/{sourceId}/{animeUrl}/{animeTitle}/{thumb}/{epUrl}/{epName}/{epNum}"
    fun animePlayer(
        sourceId: String,
        animeUrl: String,
        animeTitle: String,
        thumb: String?,
        epUrl: String,
        epName: String,
        epNum: Int?,
    ): String =
        "player/${encodeArg(sourceId)}/${encodeArg(animeUrl)}/${encodeArg(animeTitle)}/${encodeArg(thumb.orEmpty())}/${encodeArg(epUrl)}/${encodeArg(epName)}/${epNum ?: -1}"
}
