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
    val store = SqliteStore.shared(File(CompatRuntime.cacheDir, "miwayomi.db"))

    routing {
        get("/api/v1/favorites") {
            val uid = call.currentUserId()
            val catMap = store.favoriteCategoriesMap(uid)
            call.respond(store.favoriteAll(uid).map { it.toDto(catMap[it.sourceId to it.url] ?: emptyList()) })
        }

        get("/api/v1/favorites/check") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@get call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            val fav = store.favoriteGet(uid, sourceId, url)
            val cats = if (fav != null) store.favoriteCategoriesMap(uid)[sourceId to url] ?: emptyList() else emptyList()
            call.respond(FavoriteResultDto(ok = fav != null, favorite = fav?.toDto(cats)))
        }

        post("/api/v1/favorites") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<FavoriteReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteUpsert(
                uid,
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
                store.favoriteCategoriesSet(uid, req.sourceId, req.url, req.categoryIds)
            }
            val cats = store.favoriteCategoriesMap(uid)[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = store.favoriteGet(uid, req.sourceId, req.url)?.toDto(cats)))
        }

        delete("/api/v1/favorites") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteDelete(uid, sourceId, url)
            store.favoriteCategoriesSet(uid, sourceId, url, emptyList())
            call.respond(FavoriteResultDto(true))
        }

        post("/api/v1/favorites/categories") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<FavCategoriesReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.favoriteCategoriesSet(uid, req.sourceId, req.url, req.categoryIds)
            val fav = store.favoriteGet(uid, req.sourceId, req.url)
            val cats = store.favoriteCategoriesMap(uid)[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = fav?.toDto(cats)))
        }

        get("/api/v1/categories") {
            val uid = call.currentUserId()
            val all = store.categoriesAll(uid).map { it.toDto() }
            call.respond(
                CategoriesRespDto(
                    anime = all.filter { it.type == "anime" },
                    manga = all.filter { it.type == "manga" },
                ),
            )
        }

        post("/api/v1/categories") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<CategoryReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid body"))
            if (req.name.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "name is required"))
            }
            val created = store.categoryCreate(uid, req.type, req.name)
            call.respond(CategoryResultDto(true, category = created.toDto()))
        }

        put("/api/v1/categories/{id}") {
            val uid = call.currentUserId()
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid id"))
            val req = runCatching { call.receive<CategoryRenameDto>() }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid body"))
            if (req.name.isBlank()) {
                return@put call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "name is required"))
            }
            val ok = store.categoryRename(uid, id, req.name)
            call.respond(CategoryResultDto(ok))
        }

        delete("/api/v1/categories/{id}") {
            val uid = call.currentUserId()
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, CategoryResultDto(false, error = "invalid id"))
            store.categoryDelete(uid, id)
            call.respond(CategoryResultDto(true))
        }

        post("/api/v1/favorites/progress") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<ProgressReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            store.favoriteSetProgress(uid, req.sourceId, req.url, req.lastReadUrl, req.lastReadName)
            call.respond(FavoriteResultDto(true))
        }

        get("/api/v1/library") {
            val uid = call.currentUserId()
            val catMap = store.libraryCategoriesMap(uid)
            call.respond(store.libraryAll(uid).map { it.toDto(catMap[it.sourceId to it.url] ?: emptyList()) })
        }

        get("/api/v1/library/check") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@get call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            val item = store.libraryGet(uid, sourceId, url)
            val cats = if (item != null) store.libraryCategoriesMap(uid)[sourceId to url] ?: emptyList() else emptyList()
            call.respond(FavoriteResultDto(ok = item != null, favorite = item?.toDto(cats)))
        }

        post("/api/v1/library") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<FavoriteReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryUpsert(
                uid,
                Favorite(
                    sourceId = req.sourceId,
                    url = req.url,
                    title = req.title,
                    thumbnailUrl = req.thumbnailUrl,
                    type = req.type,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            store.libraryCategoriesSet(uid, req.sourceId, req.url, req.categoryIds)
            val cats = store.libraryCategoriesMap(uid)[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = store.libraryGet(uid, req.sourceId, req.url)?.toDto(cats)))
        }

        delete("/api/v1/library") {
            val uid = call.currentUserId()
            val sourceId = call.request.queryParameters["sourceId"]
            val url = call.request.queryParameters["url"]
            if (sourceId.isNullOrBlank() || url.isNullOrBlank()) {
                return@delete call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryDelete(uid, sourceId, url)
            store.libraryCategoriesSet(uid, sourceId, url, emptyList())
            call.respond(FavoriteResultDto(true))
        }

        post("/api/v1/library/categories") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<FavCategoriesReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            if (req.sourceId.isBlank() || req.url.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "sourceId and url are required"))
            }
            store.libraryCategoriesSet(uid, req.sourceId, req.url, req.categoryIds)
            val item = store.libraryGet(uid, req.sourceId, req.url)
            val cats = store.libraryCategoriesMap(uid)[req.sourceId to req.url] ?: emptyList()
            call.respond(FavoriteResultDto(true, favorite = item?.toDto(cats)))
        }

        post("/api/v1/library/progress") {
            val uid = call.currentUserId()
            val req = runCatching { call.receive<ProgressReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, FavoriteResultDto(false, "invalid body"))
            store.librarySetProgress(uid, req.sourceId, req.url, req.lastReadUrl, req.lastReadName)
            call.respond(FavoriteResultDto(true))
        }
    }
}
