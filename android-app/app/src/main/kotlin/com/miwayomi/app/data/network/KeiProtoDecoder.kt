package com.miwayomi.app.data.network

import com.miwayomi.app.data.model.RepoEntryDto
import com.miwayomi.app.data.model.RepoSourceDto
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * Lightweight zero-dependency reader for Kei/Aniyomi `index.pb` (gzipped protobuf)
 * used as a client-side fallback when talking to a server build whose
 * `KeiIndexProto` has not yet been updated for field #8 (varint) / #9 (sources).
 */
object KeiProtoDecoder {
    fun decode(bytes: ByteArray, installedPkgs: Set<String>): List<RepoEntryDto> {
        val raw = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } else {
            bytes
        }
        val entries = mutableListOf<RepoEntryDto>()
        readMessage(raw, 0, raw.size) { field, wire, start, end, varint ->
            if (field == 101 && wire == 2) {
                readMessage(raw, start, end) { extListField, extListWire, elStart, elEnd, _ ->
                    if (extListField == 1 && extListWire == 2) {
                        parseExtension(raw, elStart, elEnd, installedPkgs)?.let { entries.add(it) }
                    }
                }
            }
        }
        return entries
    }

    private fun parseExtension(buf: ByteArray, start: Int, end: Int, installedPkgs: Set<String>): RepoEntryDto? {
        var name = ""
        var pkg = ""
        var apk = ""
        var icon = ""
        var versionCode = 0L
        var versionName = ""
        var nsfw = false
        val sources = mutableListOf<RepoSourceDto>()
        readMessage(buf, start, end) { field, wire, s, e, varint ->
            when {
                field == 1 && wire == 2 -> name = String(buf, s, e - s, Charsets.UTF_8)
                field == 2 && wire == 2 -> pkg = String(buf, s, e - s, Charsets.UTF_8)
                field == 3 && wire == 2 -> {
                    readMessage(buf, s, e) { af, aw, as_, ae, _ ->
                        when {
                            af == 1 && aw == 2 -> apk = String(buf, as_, ae - as_, Charsets.UTF_8)
                            af == 2 && aw == 2 -> icon = String(buf, as_, ae - as_, Charsets.UTF_8)
                        }
                    }
                }
                field == 5 && wire == 0 -> versionCode = varint
                field == 6 && wire == 2 -> versionName = String(buf, s, e - s, Charsets.UTF_8)
                field == 8 && wire == 0 -> nsfw = varint != 0L
                (field == 8 || field == 9) && wire == 2 -> {
                    var sId = ""
                    var sName = ""
                    var sLang = ""
                    readMessage(buf, s, e) { sf, sw, ss, se, sv ->
                        when {
                            sf == 1 && sw == 0 -> sId = sv.toString()
                            sf == 2 && sw == 2 -> sName = String(buf, ss, se - ss, Charsets.UTF_8)
                            sf == 3 && sw == 2 -> sLang = String(buf, ss, se - ss, Charsets.UTF_8)
                        }
                    }
                    sources.add(RepoSourceDto(name = sName, lang = sLang, id = sId))
                }
            }
        }
        if (name.isBlank() && pkg.isBlank()) return null
        return RepoEntryDto(
            name = name,
            pkg = pkg,
            lang = sources.firstOrNull()?.lang ?: "",
            nsfw = nsfw,
            apk = apk,
            version = versionName,
            installed = pkg.isNotBlank() && pkg in installedPkgs,
            sources = sources,
            versionCode = versionCode,
            icon = icon,
        )
    }

    private inline fun readMessage(
        buf: ByteArray,
        start: Int,
        end: Int,
        onField: (field: Int, wire: Int, s: Int, e: Int, varint: Long) -> Unit,
    ) {
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(buf, pos, end) ?: break
            val tag = tagRes.first
            pos = tagRes.second
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when (wire) {
                0 -> {
                    val v = readVarint(buf, pos, end) ?: break
                    pos = v.second
                    onField(field, wire, pos, pos, v.first)
                }
                1 -> {
                    if (pos + 8 > end) return
                    pos += 8
                }
                2 -> {
                    val lenRes = readVarint(buf, pos, end) ?: break
                    val len = lenRes.first.toInt()
                    pos = lenRes.second
                    if (len < 0 || pos + len > end) return
                    onField(field, wire, pos, pos + len, 0L)
                    pos += len
                }
                5 -> {
                    if (pos + 4 > end) return
                    pos += 4
                }
                else -> return
            }
        }
    }

    private fun readVarint(buf: ByteArray, start: Int, end: Int): Pair<Long, Int>? {
        var pos = start
        var result = 0L
        var shift = 0
        while (pos < end && shift < 70) {
            val b = buf[pos++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        return null
    }
}
