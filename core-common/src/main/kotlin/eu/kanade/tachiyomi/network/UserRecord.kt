package eu.kanade.tachiyomi.network

data class UserRecord(
    val id: Long,
    val username: String,
    val passwordHash: String,
    val role: String,
    val tokenVersion: Int,
    val createdAt: Long,
)
