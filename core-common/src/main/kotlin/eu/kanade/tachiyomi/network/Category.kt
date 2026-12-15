package eu.kanade.tachiyomi.network

data class Category(
    val id: Long,
    val type: String,
    val name: String,
    val sortOrder: Int = 0,
)

data class ReadHistoryEntry(
    val sourceId: String,
    val mangaUrl: String,
    val chapterUrl: String,
    val mangaTitle: String,
    val chapterName: String,
    val thumb: String? = null,
    val updatedAt: Long,
)
