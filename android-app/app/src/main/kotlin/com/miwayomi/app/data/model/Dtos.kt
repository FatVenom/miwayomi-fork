package com.miwayomi.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class HealthDto(
    val status: String = "ok",
    val service: String = "miwayomi",
    val mangaSources: Int = 0,
    val animeSources: Int = 0,
)

@Serializable
data class ErrorDto(
    val error: String = "error",
    val challengeUrl: String? = null,
    val challengeUserAgent: String? = null,
)

@Serializable
data class AuthStatusDto(
    val enabled: Boolean = false,
    val configured: Boolean = false,
    val authenticated: Boolean = false,
    val username: String? = null,
    val lockedByEnv: Boolean = false,
)

@Serializable
data class AuthLoginReqDto(
    val username: String = "",
    val password: String = "",
    val rememberMe: Boolean = true,
)

@Serializable
data class AuthResultDto(
    val ok: Boolean = false,
    val error: String? = null,
    val username: String? = null,
)

@Serializable
data class SourceDto(
    val id: String,
    val name: String,
    val lang: String,
    val type: String,
    val pkg: String? = null,
    val enabled: Boolean = true,
)

@Serializable
data class SourcesListDto(
    val manga: List<SourceDto> = emptyList(),
    val anime: List<SourceDto> = emptyList(),
)

@Serializable
data class MangaDto(
    val url: String,
    val title: String,
    val author: String? = null,
    val artist: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val status: Int = 0,
    val thumbnail_url: String? = null,
    val initialized: Boolean = false,
)

@Serializable
data class MangasPageDto(
    val hasNextPage: Boolean = false,
    val mangas: List<MangaDto> = emptyList(),
)

@Serializable
data class ChapterDto(
    val url: String,
    val name: String,
    val date_upload: Long = 0L,
    val chapter_number: Float = -1f,
    val scanlator: String? = null,
)

@Serializable
data class ChaptersDto(
    val chapters: List<ChapterDto> = emptyList(),
)

@Serializable
data class PageDto(
    val index: Int = 0,
    val number: Int = 0,
    val url: String = "",
    val imageUrl: String? = null,
)

@Serializable
data class PagesDto(
    val pages: List<PageDto> = emptyList(),
)

@Serializable
data class AnimeDto(
    val url: String,
    val title: String,
    val thumbnail_url: String? = null,
    val background_url: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: Int = 0,
    val description: String? = null,
    val genre: String? = null,
    val season_number: Double = -1.0,
    val initialized: Boolean = false,
)

@Serializable
data class AnimesPageDto(
    val hasNextPage: Boolean = false,
    val animes: List<AnimeDto> = emptyList(),
)

@Serializable
data class EpisodeDto(
    val url: String,
    val name: String,
    val episode_number: Float = -1f,
    val fillermark: Boolean = false,
    val scanlator: String? = null,
    val date_upload: Long = 0L,
    val summary: String? = null,
    val preview_url: String? = null,
)

@Serializable
data class EpisodesDto(
    val episodes: List<EpisodeDto> = emptyList(),
)

@Serializable
data class SeasonsDto(
    val seasons: List<AnimeDto> = emptyList(),
)

@Serializable
data class TrackDto(
    val url: String,
    val lang: String = "",
)

@Serializable
data class TimestampDto(
    val start: Double = 0.0,
    val end: Double = 0.0,
    val name: String = "",
    val type: String = "",
)

@Serializable
data class VideoDto(
    val videoUrl: String,
    val videoTitle: String = "",
    val resolution: Int? = null,
    val bitrate: Int? = null,
    val preferred: Boolean = false,
    val initialized: Boolean = false,
    val headers: Map<String, String>? = null,
    val subtitleTracks: List<TrackDto> = emptyList(),
    val audioTracks: List<TrackDto> = emptyList(),
    val timestamps: List<TimestampDto> = emptyList(),
)

@Serializable
data class VideosDto(
    val videos: List<VideoDto> = emptyList(),
)

@Serializable
data class FavoriteDto(
    val sourceId: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val type: String,
    val addedAt: Long = 0L,
    val lastReadUrl: String? = null,
    val lastReadName: String? = null,
    val categories: List<Long> = emptyList(),
)

@Serializable
data class FavoriteReqDto(
    val sourceId: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val type: String = "manga",
    val categoryIds: List<Long> = emptyList(),
)

@Serializable
data class FavoriteResultDto(
    val ok: Boolean = false,
    val error: String? = null,
    val favorite: FavoriteDto? = null,
)

@Serializable
data class CategoryDto(
    val id: Long,
    val type: String,
    val name: String,
    val sortOrder: Int = 0,
)

@Serializable
data class CategoriesRespDto(
    val anime: List<CategoryDto> = emptyList(),
    val manga: List<CategoryDto> = emptyList(),
)

@Serializable
data class CategoryReqDto(
    val type: String = "manga",
    val name: String,
)

@Serializable
data class CategoryRenameDto(
    val name: String,
)

@Serializable
data class CategoryResultDto(
    val ok: Boolean = false,
    val category: CategoryDto? = null,
    val error: String? = null,
)

@Serializable
data class FavCategoriesReqDto(
    val sourceId: String,
    val url: String,
    val categoryIds: List<Long> = emptyList(),
)

@Serializable
data class ProgressReqDto(
    val sourceId: String,
    val url: String,
    val lastReadUrl: String? = null,
    val lastReadName: String? = null,
)

@Serializable
data class WatchEntryDto(
    val sourceId: String,
    val animeUrl: String,
    val epUrl: String,
    val animeTitle: String = "",
    val epName: String = "",
    val thumb: String? = null,
    val timeSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val updatedAt: Long = 0L,
    val completed: Boolean = false,
    val episodeNumber: Int? = null,
)

@Serializable
data class WatchReqDto(
    val sourceId: String,
    val animeUrl: String,
    val epUrl: String,
    val animeTitle: String = "",
    val epName: String = "",
    val thumb: String? = null,
    val timeSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val completed: Boolean = false,
    val episodeNumber: Int? = null,
)

@Serializable
data class WatchResultDto(
    val ok: Boolean = false,
    val error: String? = null,
)

@Serializable
data class ReadHistoryDto(
    val sourceId: String,
    val mangaUrl: String,
    val chapterUrl: String,
    val mangaTitle: String = "",
    val chapterName: String = "",
    val thumb: String? = null,
    val updatedAt: Long = 0L,
)

@Serializable
data class ReadHistoryReqDto(
    val sourceId: String,
    val mangaUrl: String,
    val chapterUrl: String,
    val mangaTitle: String = "",
    val chapterName: String = "",
    val thumb: String? = null,
)

@Serializable
data class UpdateInfoDto(
    val currentVersion: String = "",
    val latestVersion: String? = null,
    val available: Boolean = false,
    val downloaded: Boolean = false,
    val url: String? = null,
    val applied: Boolean = false,
)

@Serializable
data class AuthPasswordReqDto(
    val currentPassword: String = "",
    val newPassword: String = "",
)

@Serializable
data class RepoSourceDto(
    val name: String = "",
    val lang: String = "",
    val id: String = "",
    val type: String = "",
    val configurable: Boolean = false,
    val enabled: Boolean = true,
)

@Serializable
data class RepoEntryDto(
    val name: String = "",
    val pkg: String = "",
    val lang: String = "",
    val nsfw: Boolean = false,
    val apk: String = "",
    val version: String = "",
    val installed: Boolean = false,
    val sources: List<RepoSourceDto> = emptyList(),
    val versionCode: Long = 0,
    val isAnime: Boolean = false,
    val hasUpdate: Boolean = false,
    val installedVersion: String? = null,
    val icon: String = "",
)

@Serializable
data class RepoListDto(
    val repo: String = "",
    val total: Int = 0,
    val installed: Int = 0,
    val extensions: List<RepoEntryDto> = emptyList(),
)

@Serializable
data class ReposDto(val repos: List<String> = emptyList())

@Serializable
data class ReposSaveDto(val repos: List<String> = emptyList())

@Serializable
data class ReposResultDto(val ok: Boolean = false)

@Serializable
data class InstallRequestDto(val repoUrl: String = "", val apk: String)

@Serializable
data class InstallResultDto(
    val ok: Boolean = false,
    val name: String? = null,
    val pkg: String? = null,
    val manga: Int = 0,
    val anime: Int = 0,
    val error: String? = null,
)

@Serializable
data class UninstallRequestDto(val pkg: String)

@Serializable
data class UninstallResultDto(
    val ok: Boolean = false,
    val name: String? = null,
    val pkg: String? = null,
    val error: String? = null,
)

@Serializable
data class SourceToggleReqDto(
    val sourceId: String = "",
    val sourceIds: List<String> = emptyList(),
    val enabled: Boolean,
)

@Serializable
data class SourceToggleResDto(val ok: Boolean = false, val enabled: Boolean = true, val error: String? = null)

@Serializable
data class SourcePrefDto(
    val key: String? = null,
    val title: String? = null,
    val summary: String? = null,
    val type: String = "unknown",
    val value: String? = null,
    val values: List<String>? = null,
    val labels: List<String>? = null,
)

@Serializable
data class SourcePrefsListDto(
    val sourceId: String = "",
    val name: String = "",
    val configurable: Boolean = false,
    val prefs: List<SourcePrefDto> = emptyList(),
    val error: String? = null,
)

@Serializable
data class SourcePrefsSetDto(val ok: Boolean = false, val error: String? = null)

fun statusLabel(status: Int): String = when (status) {
    1 -> "Ongoing"
    2 -> "Completed"
    3 -> "Licensed"
    4 -> "Publishing Finished"
    5 -> "Cancelled"
    6 -> "On Hiatus"
    else -> "Unknown"
}
