package com.miwayomi.app.data.network

import com.miwayomi.app.data.model.AnimesPageDto
import com.miwayomi.app.data.model.AuthLoginReqDto
import com.miwayomi.app.data.model.AuthPasswordReqDto
import com.miwayomi.app.data.model.AuthResultDto
import com.miwayomi.app.data.model.AuthStatusDto
import com.miwayomi.app.data.model.CategoriesRespDto
import com.miwayomi.app.data.model.CategoryRenameDto
import com.miwayomi.app.data.model.CategoryReqDto
import com.miwayomi.app.data.model.CategoryResultDto
import com.miwayomi.app.data.model.ChaptersDto
import com.miwayomi.app.data.model.EpisodesDto
import com.miwayomi.app.data.model.ErrorDto
import com.miwayomi.app.data.model.FavCategoriesReqDto
import com.miwayomi.app.data.model.FavoriteDto
import com.miwayomi.app.data.model.FavoriteReqDto
import com.miwayomi.app.data.model.FavoriteResultDto
import com.miwayomi.app.data.model.HealthDto
import com.miwayomi.app.data.model.InstallRequestDto
import com.miwayomi.app.data.model.InstallResultDto
import com.miwayomi.app.data.model.MangaDto
import com.miwayomi.app.data.model.MangasPageDto
import com.miwayomi.app.data.model.PagesDto
import com.miwayomi.app.data.model.ProgressReqDto
import com.miwayomi.app.data.model.ReadHistoryDto
import com.miwayomi.app.data.model.ReadHistoryReqDto
import com.miwayomi.app.data.model.RepoListDto
import com.miwayomi.app.data.model.ReposDto
import com.miwayomi.app.data.model.ReposResultDto
import com.miwayomi.app.data.model.ReposSaveDto
import com.miwayomi.app.data.model.SeasonsDto
import com.miwayomi.app.data.model.SourcePrefsListDto
import com.miwayomi.app.data.model.SourcePrefsSetDto
import com.miwayomi.app.data.model.SourceToggleReqDto
import com.miwayomi.app.data.model.SourceToggleResDto
import com.miwayomi.app.data.model.SourcesListDto
import com.miwayomi.app.data.model.UninstallRequestDto
import com.miwayomi.app.data.model.UninstallResultDto
import com.miwayomi.app.data.model.UpdateInfoDto
import com.miwayomi.app.data.model.VideoDto
import com.miwayomi.app.data.model.VideosDto
import com.miwayomi.app.data.model.WatchEntryDto
import com.miwayomi.app.data.model.WatchReqDto
import com.miwayomi.app.data.model.WatchResultDto
import com.miwayomi.app.data.model.AnimeDto
import com.miwayomi.app.data.storage.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder

class MiwayomiApiException(
    val statusCode: Int,
    override val message: String,
    val challengeUrl: String? = null,
) : IOException(message)

class UnauthorizedException(message: String = "Authentication required") :
    IOException(message)

class MiwayomiApi(
    val okHttpClient: OkHttpClient,
    val cookieJar: PersistentCookieJar,
) {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Volatile
    var baseUrl: String = ""
        private set

    fun setServerUrl(raw: String) {
        baseUrl = SessionStore.normalizeServerUrl(raw)
    }

    private fun requireBase(): String {
        val b = baseUrl
        if (b.isBlank()) throw IOException("Server URL is not configured")
        return b
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun formatHeaders(headers: Map<String, String>?): String {
        if (headers.isNullOrEmpty()) return ""
        return headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }
    }

    fun proxyUrl(sourceId: String?, url: String?, headers: Map<String, String>? = null): String? {
        if (url.isNullOrBlank()) return null
        if (baseUrl.isBlank()) return url
        val sb = StringBuilder("$baseUrl/api/v1/proxy?url=").append(encode(url))
        if (!sourceId.isNullOrBlank()) sb.append("&sourceId=").append(encode(sourceId))
        val h = formatHeaders(headers)
        if (h.isNotBlank()) sb.append("&headers=").append(encode(h))
        return sb.toString()
    }

    fun streamUrlFor(sourceId: String, video: VideoDto): String {
        val raw = video.videoUrl
        val lower = raw.lowercase().substringBefore('?')
        val endpoint = when {
            lower.endsWith(".m3u8") || raw.contains(".m3u8", ignoreCase = true) -> "/api/v1/hls"
            lower.endsWith(".mpd") || raw.contains(".mpd", ignoreCase = true) -> "/api/v1/dash"
            else -> "/api/v1/proxy"
        }
        val sb = StringBuilder("$baseUrl$endpoint?sourceId=")
            .append(encode(sourceId))
            .append("&url=")
            .append(encode(raw))
        val h = formatHeaders(video.headers)
        if (h.isNotBlank()) sb.append("&headers=").append(encode(h))
        return sb.toString()
    }

    fun isHlsUrl(url: String): Boolean = url.contains(".m3u8", ignoreCase = true)
    fun isDashUrl(url: String): Boolean = url.contains(".mpd", ignoreCase = true)

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend inline fun <reified T> getJson(path: String, overrideBase: String? = null): T =
        withContext(Dispatchers.IO) {
            val base = overrideBase?.let { SessionStore.normalizeServerUrl(it) } ?: requireBase()
            val req = Request.Builder().url("$base$path").get().build()
            executeAndDecode(req)
        }

    private suspend inline fun <reified Req, reified Res> postJson(path: String, body: Req, overrideBase: String? = null): Res =
        withContext(Dispatchers.IO) {
            val base = overrideBase?.let { SessionStore.normalizeServerUrl(it) } ?: requireBase()
            val payload = json.encodeToString(body).toRequestBody(jsonMediaType)
            val req = Request.Builder().url("$base$path").post(payload).build()
            executeAndDecode(req)
        }

    private suspend inline fun <reified Req, reified Res> putJson(path: String, body: Req): Res =
        withContext(Dispatchers.IO) {
            val payload = json.encodeToString(body).toRequestBody(jsonMediaType)
            val req = Request.Builder().url("${requireBase()}$path").put(payload).build()
            executeAndDecode(req)
        }

    private suspend inline fun <reified Res> deleteJson(path: String): Res =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${requireBase()}$path").delete().build()
            executeAndDecode(req)
        }

    private inline fun <reified T> executeAndDecode(request: Request): T {
        okHttpClient.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401 && !request.url.encodedPath.contains("/api/v1/auth/")) {
                throw UnauthorizedException("Session expired. Please sign in again.")
            }
            if (!resp.isSuccessful) {
                val err = runCatching { json.decodeFromString<ErrorDto>(raw) }.getOrNull()
                if (err != null) {
                    throw MiwayomiApiException(resp.code, err.error, err.challengeUrl)
                }
                val authErr = runCatching { json.decodeFromString<AuthResultDto>(raw) }.getOrNull()
                if (authErr?.error != null) {
                    throw MiwayomiApiException(resp.code, authErr.error)
                }
                throw MiwayomiApiException(resp.code, "HTTP ${resp.code}: ${raw.take(200)}")
            }
            return json.decodeFromString(raw)
        }
    }

    // ---- Health & Auth ----
    suspend fun health(overrideBase: String? = null): HealthDto = getJson("/api/v1/health", overrideBase)
    suspend fun authStatus(overrideBase: String? = null): AuthStatusDto = getJson("/api/v1/auth/status", overrideBase)
    suspend fun login(username: String, password: String, rememberMe: Boolean = true, overrideBase: String? = null): AuthResultDto =
        postJson("/api/v1/auth/login", AuthLoginReqDto(username, password, rememberMe), overrideBase)

    suspend fun setup(username: String, password: String, rememberMe: Boolean = true, overrideBase: String? = null): AuthResultDto =
        postJson("/api/v1/auth/setup", AuthLoginReqDto(username, password, rememberMe), overrideBase)

    suspend fun logout(): AuthResultDto =
        postJson("/api/v1/auth/logout", emptyMap<String, String>())

    suspend fun updateInfo(): UpdateInfoDto = getJson("/api/v1/update")

    // ---- Sources ----
    suspend fun sources(): SourcesListDto = getJson("/api/v1/sources")

    // ---- Manga ----
    suspend fun mangaPopular(sourceId: String, page: Int = 1): MangasPageDto =
        getJson("/api/v1/manga/$sourceId/popular?page=$page")

    suspend fun mangaLatest(sourceId: String, page: Int = 1): MangasPageDto =
        getJson("/api/v1/manga/$sourceId/latest?page=$page")

    suspend fun mangaSearch(sourceId: String, query: String, page: Int = 1): MangasPageDto =
        getJson("/api/v1/manga/$sourceId/search?query=${encode(query)}&page=$page")

    suspend fun mangaDetails(sourceId: String, url: String): MangaDto =
        getJson("/api/v1/manga/$sourceId/details?url=${encode(url)}")

    suspend fun mangaChapters(sourceId: String, url: String): ChaptersDto =
        getJson("/api/v1/manga/$sourceId/chapters?url=${encode(url)}")

    suspend fun mangaPages(sourceId: String, chapterUrl: String): PagesDto =
        getJson("/api/v1/manga/$sourceId/pages?url=${encode(chapterUrl)}")

    // ---- Anime ----
    suspend fun animePopular(sourceId: String, page: Int = 1): AnimesPageDto =
        getJson("/api/v1/anime/$sourceId/popular?page=$page")

    suspend fun animeLatest(sourceId: String, page: Int = 1): AnimesPageDto =
        getJson("/api/v1/anime/$sourceId/latest?page=$page")

    suspend fun animeSearch(sourceId: String, query: String, page: Int = 1): AnimesPageDto =
        getJson("/api/v1/anime/$sourceId/search?query=${encode(query)}&page=$page")

    suspend fun animeDetails(sourceId: String, url: String): AnimeDto =
        getJson("/api/v1/anime/$sourceId/details?url=${encode(url)}")

    suspend fun animeEpisodes(sourceId: String, url: String): EpisodesDto =
        getJson("/api/v1/anime/$sourceId/episodes?url=${encode(url)}")

    suspend fun animeSeasons(sourceId: String, url: String): SeasonsDto =
        getJson("/api/v1/anime/$sourceId/seasons?url=${encode(url)}")

    suspend fun animeVideos(sourceId: String, episodeUrl: String): VideosDto =
        getJson("/api/v1/anime/$sourceId/videos?url=${encode(episodeUrl)}")

    // ---- Favorites ----
    suspend fun favorites(): List<FavoriteDto> = getJson("/api/v1/favorites")
    suspend fun favoriteCheck(sourceId: String, url: String): FavoriteResultDto =
        getJson("/api/v1/favorites/check?sourceId=${encode(sourceId)}&url=${encode(url)}")

    suspend fun favoriteAdd(req: FavoriteReqDto): FavoriteResultDto =
        postJson("/api/v1/favorites", req)

    suspend fun favoriteRemove(sourceId: String, url: String): FavoriteResultDto =
        deleteJson("/api/v1/favorites?sourceId=${encode(sourceId)}&url=${encode(url)}")

    suspend fun favoriteProgress(sourceId: String, url: String, lastReadUrl: String, lastReadName: String): FavoriteResultDto =
        postJson("/api/v1/favorites/progress", ProgressReqDto(sourceId, url, lastReadUrl, lastReadName))

    // ---- Library ----
    suspend fun library(): List<FavoriteDto> = getJson("/api/v1/library")
    suspend fun libraryCheck(sourceId: String, url: String): FavoriteResultDto =
        getJson("/api/v1/library/check?sourceId=${encode(sourceId)}&url=${encode(url)}")

    suspend fun libraryAdd(req: FavoriteReqDto): FavoriteResultDto =
        postJson("/api/v1/library", req)

    suspend fun libraryRemove(sourceId: String, url: String): FavoriteResultDto =
        deleteJson("/api/v1/library?sourceId=${encode(sourceId)}&url=${encode(url)}")

    suspend fun librarySetCategories(sourceId: String, url: String, categoryIds: List<Long>): FavoriteResultDto =
        postJson("/api/v1/library/categories", FavCategoriesReqDto(sourceId, url, categoryIds))

    suspend fun libraryProgress(sourceId: String, url: String, lastReadUrl: String, lastReadName: String): FavoriteResultDto =
        postJson("/api/v1/library/progress", ProgressReqDto(sourceId, url, lastReadUrl, lastReadName))

    // ---- Categories ----
    suspend fun categories(): CategoriesRespDto = getJson("/api/v1/categories")
    suspend fun categoryCreate(type: String, name: String): CategoryResultDto =
        postJson("/api/v1/categories", CategoryReqDto(type, name))

    suspend fun categoryRename(id: Long, name: String): CategoryResultDto =
        putJson("/api/v1/categories/$id", CategoryRenameDto(name))

    suspend fun categoryDelete(id: Long): CategoryResultDto =
        deleteJson("/api/v1/categories/$id")

    // ---- History ----
    suspend fun watchHistory(): List<WatchEntryDto> = getJson("/api/v1/watch")
    suspend fun watchSave(req: WatchReqDto): WatchResultDto = postJson("/api/v1/watch", req)
    suspend fun watchDelete(sourceId: String, animeUrl: String, epUrl: String): WatchResultDto =
        deleteJson("/api/v1/watch?sourceId=${encode(sourceId)}&animeUrl=${encode(animeUrl)}&epUrl=${encode(epUrl)}")

    suspend fun readHistory(): List<ReadHistoryDto> = getJson("/api/v1/history/read")
    suspend fun readHistorySave(req: ReadHistoryReqDto): WatchResultDto = postJson("/api/v1/history/read", req)
    suspend fun readHistoryDelete(sourceId: String, mangaUrl: String, chapterUrl: String): WatchResultDto =
        deleteJson("/api/v1/history/read?sourceId=${encode(sourceId)}&mangaUrl=${encode(mangaUrl)}&chapterUrl=${encode(chapterUrl)}")

    // ---- Account ----
    suspend fun changePassword(currentPassword: String, newPassword: String): AuthResultDto =
        postJson("/api/v1/auth/password", AuthPasswordReqDto(currentPassword, newPassword))

    // ---- Extensions & Source Prefs ----
    suspend fun extensionsInstalled(): RepoListDto = getJson("/api/v1/extensions/installed")
    suspend fun extensionsRepos(): ReposDto = getJson("/api/v1/extensions/repos")
    suspend fun extensionsSaveRepos(repos: List<String>): ReposResultDto =
        postJson("/api/v1/extensions/repos", ReposSaveDto(repos))

    suspend fun extensionsRepoList(url: String, installedPkgs: Set<String> = emptySet()): RepoListDto {
        return try {
            getJson("/api/v1/extensions/repo?url=${encode(url)}")
        } catch (e: MiwayomiApiException) {
            if (url.lowercase().endsWith(".pb") &&
                (e.message.contains("KeiMetadata", ignoreCase = true) || e.message.contains("invalid index", ignoreCase = true))
            ) {
                fetchRepoPbDirect(url, installedPkgs)
            } else {
                throw e
            }
        }
    }

    private suspend fun fetchRepoPbDirect(url: String, installedPkgs: Set<String>): RepoListDto =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw MiwayomiApiException(resp.code, "HTTP ${resp.code} fetching $url")
                val bytes = resp.body?.bytes() ?: throw IOException("Empty response from $url")
                val entries = KeiProtoDecoder.decode(bytes, installedPkgs)
                RepoListDto(
                    repo = url,
                    total = entries.size,
                    installed = entries.count { it.installed },
                    extensions = entries,
                )
            }
        }

    suspend fun extensionInstall(repoUrl: String, apk: String): InstallResultDto =
        postJson("/api/v1/extensions/install", InstallRequestDto(repoUrl, apk))

    suspend fun extensionUninstall(pkg: String): UninstallResultDto =
        postJson("/api/v1/extensions/uninstall", UninstallRequestDto(pkg))

    suspend fun sourceToggle(sourceIds: List<String>, enabled: Boolean): SourceToggleResDto =
        postJson("/api/v1/extensions/sources/toggle", SourceToggleReqDto(sourceIds = sourceIds, enabled = enabled))

    suspend fun sourcePrefs(sourceId: String): SourcePrefsListDto =
        getJson("/api/v1/sources/$sourceId/prefs")

    suspend fun saveSourcePrefs(sourceId: String, values: Map<String, JsonPrimitive>): SourcePrefsSetDto =
        postJson("/api/v1/sources/$sourceId/prefs", values)
}
