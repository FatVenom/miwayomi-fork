package miwayomi.api

import android.compat.CompatRuntime
import eu.kanade.tachiyomi.network.ReadHistoryEntry
import eu.kanade.tachiyomi.network.SqliteStore
import eu.kanade.tachiyomi.network.WatchEntry
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class WatchEntryDto(
    val sourceId: String,
    val animeUrl: String,
    val epUrl: String,
    val animeTitle: String,
    val epName: String,
    val thumb: String? = null,
    val timeSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val updatedAt: Long,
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
data class WatchResultDto(val ok: Boolean, val error: String? = null)

@Serializable
data class ReadHistoryDto(
    val sourceId: String,
    val mangaUrl: String,
    val chapterUrl: String,
    val mangaTitle: String,
    val chapterName: String,
    val thumb: String? = null,
    val updatedAt: Long,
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

fun ReadHistoryEntry.toDto() = ReadHistoryDto(
    sourceId = sourceId,
    mangaUrl = mangaUrl,
    chapterUrl = chapterUrl,
    mangaTitle = mangaTitle,
    chapterName = chapterName,
    thumb = thumb,
    updatedAt = updatedAt,
)

fun WatchEntry.toDto() = WatchEntryDto(
    sourceId = sourceId,
    animeUrl = animeUrl,
    epUrl = epUrl,
    animeTitle = animeTitle,
    epName = epName,
    thumb = thumb,
    timeSeconds = timeSeconds,
    durationSeconds = durationSeconds,
    updatedAt = updatedAt,
    completed = completed,
    episodeNumber = episodeNumber,
)

fun Application.registerWatchApi() {
    val store = SqliteStore.shared(File(CompatRuntime.cacheDir, "miwayomi.db"))

    routing {
        get("/api/v1/watch") {
            val uid = call.currentUserId()
            call.respond(store.watchAll(uid).map { it.toDto() })
        }

        post("/api/v1/watch") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<WatchReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.animeUrl.isBlank() || req.epUrl.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "sourceId, animeUrl and epUrl are required"))
            }
            store.watchUpsert(
                uid,
                WatchEntry(
                    sourceId = req.sourceId,
                    animeUrl = req.animeUrl,
                    epUrl = req.epUrl,
                    animeTitle = req.animeTitle,
                    epName = req.epName,
                    thumb = req.thumb,
                    timeSeconds = req.timeSeconds,
                    durationSeconds = req.durationSeconds,
                    updatedAt = System.currentTimeMillis(),
                    completed = req.completed,
                    episodeNumber = req.episodeNumber,
                ),
            )
            call.respond(WatchResultDto(true))
        }

        delete("/api/v1/watch") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val animeUrl = call.request.queryParameters["animeUrl"]
            val epUrl = call.request.queryParameters["epUrl"]
            if (sourceId.isNullOrBlank() || animeUrl.isNullOrBlank() || epUrl.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "sourceId, animeUrl and epUrl are required"))
            }
            store.watchDelete(uid, sourceId, animeUrl, epUrl)
            call.respond(WatchResultDto(true))
        }

        get("/api/v1/history/read") {
            val uid = call.currentUserId()
            call.respond(store.readHistoryAll(uid).map { it.toDto() })
        }

        post("/api/v1/history/read") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<ReadHistoryReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.mangaUrl.isBlank() || req.chapterUrl.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "sourceId, mangaUrl and chapterUrl are required"))
            }
            store.readHistoryUpsert(
                uid,
                ReadHistoryEntry(
                    sourceId = req.sourceId,
                    mangaUrl = req.mangaUrl,
                    chapterUrl = req.chapterUrl,
                    mangaTitle = req.mangaTitle,
                    chapterName = req.chapterName,
                    thumb = req.thumb,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            call.respond(WatchResultDto(true))
        }

        delete("/api/v1/history/read") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val mangaUrl = call.request.queryParameters["mangaUrl"]
            val chapterUrl = call.request.queryParameters["chapterUrl"]
            if (sourceId.isNullOrBlank() || mangaUrl.isNullOrBlank() || chapterUrl.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, WatchResultDto(false, "sourceId, mangaUrl and chapterUrl are required"))
            }
            store.readHistoryDelete(uid, sourceId, mangaUrl, chapterUrl)
            call.respond(WatchResultDto(true))
        }
    }
}
