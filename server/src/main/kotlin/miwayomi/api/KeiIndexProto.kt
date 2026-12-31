package miwayomi.api

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

data class KeiProtoResult(
    val extensionListUrl: String? = null,
    val entries: List<RepoEntryDto> = emptyList(),
)

private class ProtoReader(
    private val data: ByteArray,
    private var pos: Int = 0,
    private val end: Int = data.size,
) {
    fun hasRemaining(): Boolean = pos < end

    fun readTag(): Pair<Int, Int>? {
        if (pos >= end) return null
        val tag = readVarint().toInt()
        if (tag == 0) return null
        return (tag ushr 3) to (tag and 0x7)
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (pos < end && shift < 64) {
            val b = data[pos++].toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("Truncated or oversized varint in protobuf index")
    }

    fun readBytesSlice(): Pair<Int, Int> {
        val len = readVarint().toInt()
        if (len < 0 || pos + len > end) {
            throw IllegalArgumentException("Invalid length-delimited field ($len) in protobuf index")
        }
        val start = pos
        pos += len
        return start to pos
    }

    fun readString(): String {
        val (start, stop) = readBytesSlice()
        return data.decodeToString(start, stop)
    }

    fun skipField(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> {
                if (pos + 8 > end) throw IllegalArgumentException("Truncated fixed64 in protobuf index")
                pos += 8
            }
            2 -> readBytesSlice()
            5 -> {
                if (pos + 4 > end) throw IllegalArgumentException("Truncated fixed32 in protobuf index")
                pos += 4
            }
            else -> throw IllegalArgumentException("Unsupported protobuf wire type $wireType")
        }
    }
}

private fun parseKeiSource(data: ByteArray, start: Int, end: Int): RepoSourceDto {
    val reader = ProtoReader(data, start, end)
    var id = 0L
    var name = ""
    var lang = ""
    while (reader.hasRemaining()) {
        val (field, wire) = reader.readTag() ?: break
        when {
            field == 1 && wire == 0 -> id = reader.readVarint()
            field == 2 && wire == 2 -> name = reader.readString()
            field == 3 && wire == 2 -> lang = reader.readString()
            else -> reader.skipField(wire)
        }
    }
    return RepoSourceDto(
        name = name,
        lang = lang,
        id = if (id != 0L) id.toString() else "",
    )
}

private data class ParsedApkInfo(
    val url: String = "",
    val icon: String = "",
    val jarUrl: String = "",
)

private fun parseKeiApk(data: ByteArray, start: Int, end: Int): ParsedApkInfo {
    val reader = ProtoReader(data, start, end)
    var url = ""
    var icon = ""
    var jarUrl = ""
    while (reader.hasRemaining()) {
        val (field, wire) = reader.readTag() ?: break
        when {
            field == 1 && wire == 2 -> url = reader.readString()
            field == 2 && wire == 2 -> icon = reader.readString()
            field == 501 && wire == 2 -> jarUrl = reader.readString()
            else -> reader.skipField(wire)
        }
    }
    return ParsedApkInfo(url = url, icon = icon, jarUrl = jarUrl)
}

private fun parseKeiExtension(data: ByteArray, start: Int, end: Int): RepoEntryDto {
    val reader = ProtoReader(data, start, end)
    var name = ""
    var pkg = ""
    var apk = ParsedApkInfo()
    var versionCode = 0L
    var versionName = ""
    var contentWarning = 0L
    val sources = mutableListOf<RepoSourceDto>()

    while (reader.hasRemaining()) {
        val (field, wire) = reader.readTag() ?: break
        when {
            field == 1 && wire == 2 -> name = reader.readString()
            field == 2 && wire == 2 -> pkg = reader.readString()
            field == 3 && wire == 2 -> {
                val (s, e) = reader.readBytesSlice()
                apk = parseKeiApk(data, s, e)
            }
            field == 5 && wire == 0 -> versionCode = reader.readVarint()
            field == 6 && wire == 2 -> versionName = reader.readString()
            field == 7 && wire == 0 -> contentWarning = reader.readVarint()
            // Mihon manga schema places repeated Source at field 8 (SIZE_DELIMITED),
            // whereas Animiru/Aniyomi schema places isTorrent (VARINT) at 8 and Source at 9.
            field == 8 && wire == 2 -> {
                val (s, e) = reader.readBytesSlice()
                sources.add(parseKeiSource(data, s, e))
            }
            field == 9 && wire == 2 -> {
                val (s, e) = reader.readBytesSlice()
                sources.add(parseKeiSource(data, s, e))
            }
            else -> reader.skipField(wire)
        }
    }

    val distinctLangs = sources.map { it.lang }.filter { it.isNotBlank() }.distinct()
    val extLang = when {
        distinctLangs.size == 1 -> distinctLangs.first()
        distinctLangs.size > 1 -> "all"
        else -> ""
    }

    return RepoEntryDto(
        name = name,
        pkg = pkg,
        lang = extLang,
        nsfw = contentWarning == 3L,
        apk = apk.url,
        version = versionName,
        installed = false,
        sources = sources,
        versionCode = versionCode,
        icon = apk.icon,
        jar = apk.jarUrl,
    )
}

fun isKeiProto(url: String, bytes: ByteArray): Boolean =
    url.substringBefore('?').lowercase().endsWith(".pb") ||
        (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())

fun parseKeiProto(bytes: ByteArray): List<RepoEntryDto> =
    parseKeiProtoStore(bytes).entries

fun parseKeiProtoStore(bytes: ByteArray): KeiProtoResult {
    val raw = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    } else {
        bytes
    }
    val reader = ProtoReader(raw)
    var extListUrl: String? = null
    val entries = mutableListOf<RepoEntryDto>()

    while (reader.hasRemaining()) {
        val (field, wire) = reader.readTag() ?: break
        when {
            field == 101 && wire == 2 -> {
                val (listStart, listEnd) = reader.readBytesSlice()
                val listReader = ProtoReader(raw, listStart, listEnd)
                while (listReader.hasRemaining()) {
                    val (lf, lw) = listReader.readTag() ?: break
                    if (lf == 1 && lw == 2) {
                        val (es, ee) = listReader.readBytesSlice()
                        entries.add(parseKeiExtension(raw, es, ee))
                    } else {
                        listReader.skipField(lw)
                    }
                }
            }
            field == 102 && wire == 2 -> extListUrl = reader.readString()
            else -> reader.skipField(wire)
        }
    }
    return KeiProtoResult(extensionListUrl = extListUrl, entries = entries)
}
