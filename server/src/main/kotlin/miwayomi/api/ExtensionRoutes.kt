package miwayomi.api

import android.compat.CompatRuntime
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.SqliteStore
import eu.kanade.tachiyomi.network.StoredExtension
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.MangaSource
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import miwayomi.di.ConfigHolder
import miwayomi.extension.ExtensionManager
import miwayomi.extension.PackageTools
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists the currently loaded extensions in the SQLite registry and prunes
 * entries whose files no longer exist. Called once at startup so the installed
 * list survives restarts even when the release ships empty (no bundled apk/jar).
 */
fun syncExtensionRegistry(extensionManager: ExtensionManager) {
    val store = SqliteStore.shared(File(CompatRuntime.cacheDir, "miwayomi.db"))
    val now = System.currentTimeMillis()
    val loadedPkgs = extensionManager.loaded.map { it.meta.pkgName }.toSet()
    extensionManager.loaded.forEach { ext ->
        store.extensionUpsert(
            StoredExtension(
                pkg = ext.meta.pkgName,
                name = ext.meta.name,
                versionName = ext.meta.versionName,
                versionCode = ext.meta.versionCode,
                isNsfw = ext.meta.isNsfw,
                isAnime = ext.meta.isAnime,
                apkFile = ext.apk.name,
                jarFile = ext.jar.name,
                sourceCount = ext.manga + ext.anime,
                installedAt = now,
            ),
        )
    }
    store.extensionAll().forEach { stored ->
        if (stored.pkg !in loadedPkgs) store.extensionDelete(stored.pkg)
    }
}

@Serializable
data class RepoSourceDto(
    val name: String,
    val lang: String,
    val id: String = "",
    val type: String = "",
    val configurable: Boolean = false,
    val enabled: Boolean = true,
)

@Serializable
data class SourceToggleReqDto(
    val sourceId: String = "",
    val sourceIds: List<String> = emptyList(),
    val enabled: Boolean,
)

@Serializable
data class SourceToggleResDto(val ok: Boolean, val enabled: Boolean = true, val error: String? = null)

@Serializable
data class RepoEntryDto(
    val name: String,
    val pkg: String,
    val lang: String,
    val nsfw: Boolean,
    val apk: String,
    val version: String,
    val installed: Boolean,
    val sources: List<RepoSourceDto> = emptyList(),
    val versionCode: Long = 0,
    val isAnime: Boolean = false,
    val hasUpdate: Boolean = false,
    val installedVersion: String? = null,
    val icon: String = "",
    val jar: String = "",
)

private fun localExtensionIconUrl(pkg: String, versionCode: Long): String =
    "/api/v1/extensions/icon?pkg=${URLEncoder.encode(pkg, Charsets.UTF_8)}&v=$versionCode"

private fun resolveRepoIconUrl(raw: String?, pkg: String, repoUrl: String): String {
    val base = repoUrl.substringBeforeLast('/')
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    if (trimmed.isNotEmpty()) return "$base/${trimmed.trimStart('/')}"
    if (pkg.isNotEmpty() && base.isNotEmpty()) return "$base/icon/$pkg.png"
    return ""
}

private class CachedExtensionIcon(val mime: String, val bytes: ByteArray)

private fun parseJsonRepoEntries(
    text: String,
    repoUrl: String,
    json: Json,
    installedByPkg: Map<String, ExtensionManager.LoadedExtension>,
    extensionsDir: File,
): List<RepoEntryDto> =
    json.parseToJsonElement(text).jsonArray.map { el ->
        val o = el.jsonObject
        val apk = o["apk"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val pkg = o["pkg"]?.jsonPrimitive?.contentOrNull ?: ""
        val version = o["version"]?.jsonPrimitive?.contentOrNull ?: ""
        val versionCode = o["code"]?.jsonPrimitive?.longOrNull
            ?: o["versionCode"]?.jsonPrimitive?.longOrNull
            ?: 0L
        val inst = installedByPkg[pkg]
        val installed = apk.isNotEmpty() &&
            (inst != null || (!apk.startsWith("http") && File(extensionsDir, apk).exists()))
        val hasUpdate = inst != null && versionCode > inst.meta.versionCode && versionCode > 0
        val repoIcon = resolveRepoIconUrl(o["icon"]?.jsonPrimitive?.contentOrNull, pkg, repoUrl)
        RepoEntryDto(
            name = o["name"]?.jsonPrimitive?.contentOrNull ?: "",
            pkg = pkg,
            lang = o["lang"]?.jsonPrimitive?.contentOrNull ?: "",
            nsfw = (o["nsfw"]?.jsonPrimitive?.contentOrNull ?: "0") == "1",
            apk = apk,
            version = version,
            installed = installed,
            versionCode = versionCode,
            hasUpdate = hasUpdate,
            installedVersion = inst?.meta?.versionName,
            icon = if (inst != null) localExtensionIconUrl(inst.meta.pkgName, inst.meta.versionCode) else repoIcon,
            jar = o["jar"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sources = (o["sources"]?.jsonArray ?: emptyList()).mapNotNull { s ->
                val so = s.jsonObject
                RepoSourceDto(
                    name = so["name"]?.jsonPrimitive?.contentOrNull ?: "",
                    lang = so["lang"]?.jsonPrimitive?.contentOrNull ?: "",
                    id = so["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            },
        )
    }

@Serializable
data class RepoListDto(
    val repo: String,
    val total: Int,
    val installed: Int,
    val extensions: List<RepoEntryDto>,
)

@Serializable
data class InstallRequestDto(
    val repoUrl: String = "",
    val apk: String,
    val jar: String = "",
)

@Serializable
data class ReposDto(val repos: List<String>)

@Serializable
data class ReposSaveDto(val repos: List<String> = emptyList())

@Serializable
data class ReposResultDto(val ok: Boolean)

@Serializable
data class InstallResultDto(
    val ok: Boolean,
    val name: String? = null,
    val pkg: String? = null,
    val manga: Int = 0,
    val anime: Int = 0,
    val error: String? = null,
)

@Serializable
data class UninstallRequestDto(
    val pkg: String,
)

@Serializable
data class UninstallResultDto(
    val ok: Boolean,
    val name: String? = null,
    val pkg: String? = null,
    val error: String? = null,
)

fun Application.registerExtensionApi() {
    val json = Json { ignoreUnknownKeys = true }
    val extensionManager = Injekt.get<ExtensionManager>()
    val extensionsDir = ConfigHolder.config.extensionsDir
    val store = SqliteStore.shared(File(CompatRuntime.cacheDir, "miwayomi.db"))
    val iconCache = ConcurrentHashMap<String, CachedExtensionIcon>()
    val missingIcon = CachedExtensionIcon("", ByteArray(0))

    routing {
        get("/api/v1/extensions/repo") {
            val repo = call.request.queryParameters["url"]?.takeIf { it.isNotBlank() }
                ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorDto("url required"))
            val client = Injekt.get<NetworkHelper>().client

            val response = client.newCall(GET(repo)).execute()
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                return@get call.respond(HttpStatusCode.BadGateway, ErrorDto("error reading repo ($code)"))
            }
            val bytes = response.body.bytes()
            response.close()

            val installedByPkg = extensionManager.loaded.associateBy { it.meta.pkgName }
            val entries = try {
                val parsed = if (isKeiProto(repo, bytes)) {
                    val storeProto = parseKeiProtoStore(bytes)
                    if (storeProto.entries.isEmpty() && !storeProto.extensionListUrl.isNullOrBlank()) {
                        val subRes = client.newCall(GET(storeProto.extensionListUrl)).execute()
                        if (!subRes.isSuccessful) {
                            val code = subRes.code
                            subRes.close()
                            return@get call.respond(HttpStatusCode.BadGateway, ErrorDto("error reading repo ($code)"))
                        }
                        val subBytes = subRes.body.bytes()
                        subRes.close()
                        if (isKeiProto(storeProto.extensionListUrl, subBytes)) {
                            parseKeiProto(subBytes)
                        } else {
                            parseJsonRepoEntries(subBytes.toString(Charsets.UTF_8), storeProto.extensionListUrl, json, installedByPkg, extensionsDir)
                        }
                    } else {
                        storeProto.entries
                    }
                } else {
                    null
                }
                if (parsed != null) {
                    parsed.map { entry ->
                        val inst = installedByPkg[entry.pkg]
                        val hasUpdate = inst != null && entry.versionCode > inst.meta.versionCode && entry.versionCode > 0
                        val repoIcon = resolveRepoIconUrl(entry.icon, entry.pkg, repo)
                        entry.copy(
                            installed = inst != null,
                            hasUpdate = hasUpdate,
                            installedVersion = inst?.meta?.versionName,
                            icon = if (inst != null) localExtensionIconUrl(inst.meta.pkgName, inst.meta.versionCode) else repoIcon,
                        )
                    }
                } else {
                    parseJsonRepoEntries(bytes.toString(Charsets.UTF_8), repo, json, installedByPkg, extensionsDir)
                }
            } catch (e: Exception) {
                return@get call.respond(HttpStatusCode.BadGateway, ErrorDto("invalid index: ${e.message}"))
            }

            call.respond(RepoListDto(repo, entries.size, entries.count { it.installed }, entries))
        }

        // Locally installed extensions only — no remote repository involved.
        get("/api/v1/extensions/installed") {
            val disabled = store.disabledSourcesGet()
            val entries = extensionManager.loaded.map { ext ->
                val sourceDtos = ext.sources.mapNotNull { s ->
                    when (s) {
                        is MangaSource -> RepoSourceDto(
                            name = s.name,
                            lang = s.lang,
                            id = s.id.toString(),
                            type = "manga",
                            configurable = s is ConfigurableSource,
                            enabled = !disabled.contains(s.id.toString()),
                        )
                        is AnimeSource -> RepoSourceDto(
                            name = s.name,
                            lang = s.lang,
                            id = s.id.toString(),
                            type = "anime",
                            configurable = s is ConfigurableAnimeSource,
                            enabled = !disabled.contains(s.id.toString()),
                        )
                        else -> null
                    }
                }
                val distinctLangs = sourceDtos.map { it.lang }.filter { it.isNotBlank() }.distinct()
                val extLang = when {
                    distinctLangs.size == 1 -> distinctLangs.first()
                    distinctLangs.size > 1 -> "all"
                    else -> ""
                }
                RepoEntryDto(
                    name = ext.meta.name,
                    pkg = ext.meta.pkgName,
                    lang = extLang,
                    nsfw = ext.meta.isNsfw,
                    apk = ext.apk.name,
                    version = ext.meta.versionName,
                    installed = true,
                    sources = sourceDtos,
                    versionCode = ext.meta.versionCode,
                    isAnime = sourceDtos.any { it.type == "anime" },
                    icon = localExtensionIconUrl(ext.meta.pkgName, ext.meta.versionCode),
                )
            }
            call.respond(RepoListDto("installed", entries.size, entries.size, entries))
        }

        get("/api/v1/extensions/icon") {
            val pkg = call.request.queryParameters["pkg"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: call.request.queryParameters["sourceId"]?.toLongOrNull()?.let { extensionManager.pkgOf(it) }
                ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorDto("pkg or sourceId required"))
            val ext = extensionManager.loaded.firstOrNull { it.meta.pkgName == pkg }
                ?: return@get call.respond(HttpStatusCode.NotFound)
            val cacheKey = "${ext.meta.pkgName}:${ext.meta.versionCode}"
            val icon = iconCache.getOrPut(cacheKey) {
                PackageTools.extractIcon(ext.apk)?.let { (mime, bytes) -> CachedExtensionIcon(mime, bytes) }
                    ?: missingIcon
            }
            if (icon.bytes.isEmpty()) {
                return@get call.respond(HttpStatusCode.NotFound)
            }
            call.response.headers.append(HttpHeaders.CacheControl, "private, max-age=3600")
            call.respondBytes(icon.bytes, ContentType.parse(icon.mime))
        }

        post("/api/v1/extensions/sources/toggle") {
            val req = runCatching { call.receive<SourceToggleReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, SourceToggleResDto(false, error = "invalid body"))
            val ids = (req.sourceIds + listOfNotNull(req.sourceId.takeIf { it.isNotBlank() })).distinct()
            if (ids.isEmpty()) {
                return@post call.respond(HttpStatusCode.BadRequest, SourceToggleResDto(false, error = "sourceId or sourceIds is required"))
            }
            store.setSourcesEnabled(ids, req.enabled)
            call.respond(SourceToggleResDto(true, enabled = req.enabled))
        }

        // User-added repository URLs, persisted in the database so they don't
        // have to be re-entered every time (no default repo is loaded).
        get("/api/v1/extensions/repos") {
            call.respond(ReposDto(store.reposGet()))
        }

        post("/api/v1/extensions/repos") {
            val req = runCatching { call.receive<ReposSaveDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid body"))
            store.reposSet(req.repos)
            call.respond(ReposResultDto(ok = true))
        }

        post("/api/v1/extensions/install") {
            val req = call.receive<InstallRequestDto>()
            val apkName = req.apk

            val isAbsolute = apkName.startsWith("http://") || apkName.startsWith("https://")
            val repoBase = if (isAbsolute) null else req.repoUrl.substringBeforeLast('/')
            val url = if (isAbsolute) apkName else "$repoBase/apk/$apkName"
            val destName = url.substringAfterLast('/')
            if (!destName.endsWith(".apk", ignoreCase = true)) {
                return@post call.respond(HttpStatusCode.BadRequest, InstallResultDto(ok = false, error = "invalid apk name"))
            }

            val client = Injekt.get<NetworkHelper>().client
            val response = client.newCall(GET(url)).execute()
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                return@post call.respond(HttpStatusCode.BadGateway, InstallResultDto(ok = false, error = "download failed ($code)"))
            }
            val bytes = response.body.bytes()
            response.close()

            val dest = File(extensionsDir, destName)
            val tmp = File(extensionsDir, destName + ".part")
            runCatching { tmp.parentFile?.mkdirs() }
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(dest)) {
                dest.writeBytes(bytes)
                tmp.delete()
            }

            // Best-effort: some repos also publish a desktop JVM jar with the
            // same base name. Using it avoids the dex2jar DEX->JVM conversion,
            // which corrupts R8 output (bad `invokespecial <init>` owners) and
            // breaks the extension with a VerifyError. If the repo has no jar,
            // fall back to conversion.
            var downloadedJar: File? = null
            val jarName = destName.substringBeforeLast('.').plus(".jar")
            val explicitJar = req.jar.trim()
            val jarUrl = when {
                explicitJar.startsWith("http://") || explicitJar.startsWith("https://") -> explicitJar
                repoBase != null -> "$repoBase/jar/$jarName"
                url.contains("/apk/") -> "${url.substringBeforeLast("/apk/")}/jar/$jarName"
                url.endsWith(".apk", ignoreCase = true) -> "${url.substringBeforeLast('.')}.jar"
                else -> null
            }
            if (jarUrl != null) {
                val jarResponse = try {
                    client.newCall(GET(jarUrl)).execute()
                } catch (_: Throwable) {
                    null
                }
                if (jarResponse != null) {
                    if (jarResponse.isSuccessful) {
                        val jarBytes = jarResponse.body.bytes()
                        jarResponse.close()
                        val jarDest = File(extensionsDir, jarName)
                        val jarTmp = File(extensionsDir, jarName + ".part")
                        jarTmp.writeBytes(jarBytes)
                        if (!jarTmp.renameTo(jarDest)) {
                            jarDest.writeBytes(jarBytes)
                            jarTmp.delete()
                        }
                        downloadedJar = jarDest
                        println("[miwayomi] downloaded desktop jar $jarName for $destName")
                    } else {
                        jarResponse.close()
                    }
                }
            }

            val loaded = try {
                extensionManager.load(dest)
            } catch (e: Throwable) {
                runCatching { dest.delete() }
                runCatching { downloadedJar?.delete() }
                runCatching { File(extensionsDir, dest.nameWithoutExtension + ".jar").delete() }
                val root = generateSequence(e) { it.cause }.lastOrNull() ?: e
                return@post call.respond(HttpStatusCode.InternalServerError, InstallResultDto(ok = false, error = root.message ?: e.message ?: "error loading"))
            }

            iconCache.keys.removeIf { it.startsWith("${loaded.meta.pkgName}:") }
            store.extensionUpsert(
                StoredExtension(
                    pkg = loaded.meta.pkgName,
                    name = loaded.meta.name,
                    versionName = loaded.meta.versionName,
                    versionCode = loaded.meta.versionCode,
                    isNsfw = loaded.meta.isNsfw,
                    isAnime = loaded.meta.isAnime,
                    apkFile = loaded.apk.name,
                    jarFile = loaded.jar.name,
                    sourceCount = loaded.manga + loaded.anime,
                    installedAt = System.currentTimeMillis(),
                ),
            )

            call.respond(
                InstallResultDto(
                    ok = true,
                    name = loaded.meta.name,
                    pkg = loaded.meta.pkgName,
                    manga = loaded.manga,
                    anime = loaded.anime,
                ),
            )
        }

        post("/api/v1/extensions/uninstall") {
            val req = call.receive<UninstallRequestDto>()
            val pkg = req.pkg.trim()
            if (pkg.isEmpty()) {
                return@post call.respond(HttpStatusCode.BadRequest, UninstallResultDto(ok = false, error = "empty pkg"))
            }
            val removed = extensionManager.uninstall(pkg)
            if (removed == null) {
                return@post call.respond(HttpStatusCode.NotFound, UninstallResultDto(ok = false, error = "extension not installed"))
            }
            iconCache.keys.removeIf { it.startsWith("$pkg:") }
            store.extensionDelete(pkg)
            call.respond(UninstallResultDto(ok = true, name = removed.meta.name, pkg = pkg))
        }
    }
}
