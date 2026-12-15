package miwayomi.api

import java.net.URI
import java.net.URLEncoder

fun proxyBase(scheme: String, host: String, port: Int): String {
    val portStr = if (port == 80 || port == 443 || port < 0) "" else ":$port"
    return "$scheme://$host$portStr"
}

private val URI_ATTR_REGEX = Regex("""URI="([^"]*)"""")
private val DASH_ATTR_REGEX = Regex("""(media|initialization)="([^"]*)"""")

internal fun resolve(base: String, uri: String): String {
    if (uri.startsWith("http://") || uri.startsWith("https://")) return uri
    return try {
        URI(base).resolve(uri).toString()
    } catch (_: Exception) {
        val cleanBase = base.substringBefore('#').substringBefore('?')
        if (uri.startsWith("/")) {
            val b = runCatching { URI(cleanBase) }.getOrNull()
            if (b != null) "${b.scheme}://${b.authority}$uri" else cleanBase + uri
        } else {
            cleanBase.substringBeforeLast('/') + "/" + uri
        }
    }
}

fun rewritePlaylist(
    text: String,
    sourceId: Long?,
    currentUrl: String,
    headersParam: String,
    proxyBase: String,
): String {
    return text.lineSequence().joinToString("\n") { line ->
        val trimmed = line.trim()
        when {
            trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                proxyUrlFor(resolve(currentUrl, trimmed), sourceId, headersParam, proxyBase)
            }
            else -> {
                URI_ATTR_REGEX.replace(line) { match ->
                    val uri = match.groupValues[1]
                    if (uri.isBlank()) {
                        match.value
                    } else {
                        val newUri = proxyUrlFor(resolve(currentUrl, uri), sourceId, headersParam, proxyBase)
                        """URI="$newUri""""
                    }
                }
            }
        }
    }
}

private fun proxyUrlFor(url: String, sourceId: Long?, headersParam: String, proxyBase: String): String {
    val sb = StringBuilder("$proxyBase/api/v1/hls?url=")
        .append(URLEncoder.encode(url, "UTF-8"))
    if (sourceId != null) sb.append("&sourceId=").append(sourceId)
    if (headersParam.isNotBlank()) sb.append("&headers=").append(URLEncoder.encode(headersParam, "UTF-8"))
    return sb.toString()
}

fun rewriteDashManifest(
    text: String,
    sourceId: Long?,
    currentUrl: String,
    headersParam: String,
    proxyBase: String,
): String {
    val cleanUrl = currentUrl.substringBefore('#').substringBefore('?')
    val baseDir = cleanUrl.substringBeforeLast('/') + "/"

    return DASH_ATTR_REGEX.replace(text) { m ->
        val attr = m.groupValues[1]
        val raw = m.groupValues[2]
        if (raw.isBlank() || raw.startsWith("http://") || raw.startsWith("https://")) {
            m.value
        } else {
            val proxied = dashSegUrl(baseDir, raw, sourceId, headersParam, proxyBase)
            """$attr="$proxied""""
        }
    }
}

private fun dashSegUrl(
    baseDir: String,
    rel: String,
    sourceId: Long?,
    headersParam: String,
    proxyBase: String,
): String {
    val sb = StringBuilder("$proxyBase/api/v1/dashseg?base=")
        .append(URLEncoder.encode(baseDir, "UTF-8"))
        .append("&rel=")
        .append(rel)
    if (sourceId != null) sb.append("&sourceId=").append(sourceId)
    if (headersParam.isNotBlank()) sb.append("&headers=").append(URLEncoder.encode(headersParam, "UTF-8"))
    return sb.toString()
}
