package miwayomi.api

import android.compat.CompatRuntime
import eu.kanade.tachiyomi.network.Category
import eu.kanade.tachiyomi.network.Favorite
import eu.kanade.tachiyomi.network.SqliteStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class FavoriteDto(
    val sourceId: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val type: String,
    val addedAt: Long,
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
data class CategoryDto(
    val id: Long,
    val type: String,
    val name: String,
    val sortOrder: Int = 0,
)

@Serializable
data class CategoriesRespDto(
    val anime: List<CategoryDto>,
    val manga: List<CategoryDto>,
)

@Serializable
data class CategoryReqDto(val type: String = "manga", val name: String)

@Serializable
data class CategoryRenameDto(val name: String)

@Serializable
data class CategoryResultDto(val ok: Boolean, val category: CategoryDto? = null, val error: String? = null)

@Serializable
data class FavCategoriesReqDto(val sourceId: String, val url: String, val categoryIds: List<Long> = emptyList())

@Serializable
data class FavoriteResultDto(
    val ok: Boolean,
    val error: String? = null,
    val favorite: FavoriteDto? = null,
)

@Serializable
data class ProgressReqDto(
    val sourceId: String,
    val url: String,
    val lastReadUrl: String? = null,
    val lastReadName: String? = null,
)

fun Favorite.toDto(categories: List<Long> = emptyList()) = FavoriteDto(
    sourceId = sourceId,
    url = url,
    title = title,
    thumbnailUrl = thumbnailUrl,
    type = type,
    addedAt = addedAt,
    lastReadUrl = lastReadUrl,
    lastReadName = lastReadName,
    categories = categories,
)

fun Category.toDto() = CategoryDto(id = id, type = type, name = name, sortOrder = sortOrder)

fun Application.registerFavoritesApi() {
    val store = SqliteStore(File(CompatRuntime.cacheDir, "miwayomi.db"))

    routing {
        get("/api/v1/favorites") {
            val catMap = store.favoriteCategoriesMap()
            call.respond(store.favoriteAll().map { it.toDto(catMap[it.sourceId to it.url] ?: emptyList()) })
        }

        get("/api/v1/favorites/check") {
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@get call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            val fav = store.favoriteGet(sourceId, url)
            val cats = if (fav != null) store.favoriteCategoriesMap()[sourceId to url] ?: emptyList() else emptyList()
            call.respond(FavoriteResultDto(ok = fav != null, favorite = fav?.toDto(cats)))
        }

        post("/api/v1/favorites") {
            val req = runCatching { call.receive<FavoriteReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteUpsert(
                Favorite(
                    sourceId = req.sourceId,
                    url = req.url,
                    title = req.title,
                    thumbnailUrl = req.thumbnailUrl,
                    type = req.type,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            if (req.categoryIds.isNotEmpty()) {
                store.favoriteCategoriesSet(req.sourceId, req.url, req.categoryIds)
            }
            val cats = store.favoriteCategoriesMap()[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = store.favoriteGet(req.sourceId, req.url)?.toDto(cats)))
        }

        delete("/api/v1/favorites") {
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteDelete(sourceId, url)
            store.favoriteCategoriesSet(sourceId, url, emptyList())
            call.respond(FavoriteResultDto(true))
        }

        post("/api/v1/favorites/categories") {
            val req = runCatching { call.receive<FavCategoriesReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteCategoriesSet(req.sourceId, req.url, req.categoryIds)
            val fav = store.favoriteGet(req.sourceId, req.url)
            call.respond(FavoriteResultDto(true, favorite = fav?.toDto(req.categoryIds)))
        }

        get("/api/v1/categories") {
            val all = store.categoriesAll().map { it.toDto() }
            call.respond(
                CategoriesRespDto(
                    anime = all.filter { it.type == "anime" },
                    manga = all.filter { it.type == "manga" },
                ),
            )
        }

        post("/api/v1/categories") {
            val req = runCatching { call.receive<CategoryReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid body"))
            if (req.name.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "name is required"))
            }
            val created = store.categoryCreate(req.type, req.name)
            call.respond(CategoryResultDto(true, category = created.toDto()))
        }

        put("/api/v1/categories/{id}") {
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid id"))
            val req = runCatching { call.receive<CategoryRenameDto>() }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid body"))
            if (req.name.isBlank()) {
                return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "name is required"))
            }
            val ok = store.categoryRename(id, req.name)
            call.respond(CategoryResultDto(ok))
        }

        delete("/api/v1/categories/{id}") {
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid id"))
            store.categoryDelete(id)
            call.respond(CategoryResultDto(true))
        }

        post("/api/v1/favorites/progress") {
            val req = runCatching { call.receive<ProgressReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            store.favoriteSetProgress(req.sourceId, req.url, req.lastReadUrl, req.lastReadName)
            call.respond(FavoriteResultDto(true))
        }

        get("/api/v1/library") {
            val catMap = store.libraryCategoriesMap()
            call.respond(store.libraryAll().map { it.toDto(catMap[it.sourceId to it.url] ?: emptyList()) })
        }

        get("/api/v1/library/check") {
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@get call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            val item = store.libraryGet(sourceId, url)
            val cats = if (item != null) store.libraryCategoriesMap()[sourceId to url] ?: emptyList() else emptyList()
            call.respond(FavoriteResultDto(ok = item != null, favorite = item?.toDto(cats)))
        }

        post("/api/v1/library") {
            val req = runCatching { call.receive<FavoriteReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryUpsert(
                Favorite(
                    sourceId = req.sourceId,
                    url = req.url,
                    title = req.title,
                    thumbnailUrl = req.thumbnailUrl,
                    type = req.type,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            store.libraryCategoriesSet(req.sourceId, req.url, req.categoryIds)
            val cats = store.libraryCategoriesMap()[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = store.libraryGet(req.sourceId, req.url)?.toDto(cats)))
        }

        delete("/api/v1/library") {
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryDelete(sourceId, url)
            store.libraryCategoriesSet(sourceId, url, emptyList())
            call.respond(FavoriteResultDto(true))
        }

        post("/api/v1/library/categories") {
            val req = runCatching { call.receive<FavCategoriesReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryCategoriesSet(req.sourceId, req.url, req.categoryIds)
            val item = store.libraryGet(req.sourceId, req.url)
            call.respond(FavoriteResultDto(true, favorite = item?.toDto(req.categoryIds)))
        }

        post("/api/v1/library/progress") {
            val req = runCatching { call.receive<ProgressReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            store.librarySetProgress(req.sourceId, req.url, req.lastReadUrl, req.lastReadName)
            call.respond(FavoriteResultDto(true))
        }
    }
}
