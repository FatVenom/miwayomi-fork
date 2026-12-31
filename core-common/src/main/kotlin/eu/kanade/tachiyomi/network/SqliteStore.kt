package eu.kanade.tachiyomi.network

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap

class SqliteStore(
    dbFile: File,
    private val isSharedInstance: Boolean = false,
) : AutoCloseable {

    companion object {
        private val sharedInstances = ConcurrentHashMap<String, SqliteStore>()

        fun shared(dbFile: File): SqliteStore {
            val key = runCatching { dbFile.canonicalPath }.getOrDefault(dbFile.absolutePath)
            return sharedInstances.computeIfAbsent(key) {
                SqliteStore(File(key), isSharedInstance = true)
            }
        }
    }

    private val connection: Connection = run {
        dbFile.parentFile?.mkdirs()
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
    }

    init {
        connection.createStatement().use { st ->
            st.executeUpdate("PRAGMA journal_mode=WAL;")
            st.executeUpdate("PRAGMA busy_timeout=3000;")
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS kv_store (
                    key   TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS cookies (
                    host       TEXT NOT NULL,
                    name       TEXT NOT NULL,
                    value      TEXT NOT NULL,
                    domain     TEXT NOT NULL,
                    path       TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    secure     INTEGER NOT NULL,
                    http_only  INTEGER NOT NULL,
                    host_only  INTEGER NOT NULL,
                    PRIMARY KEY (host, name)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS users (
                    id            INTEGER PRIMARY KEY AUTOINCREMENT,
                    username      TEXT NOT NULL UNIQUE,
                    password_hash TEXT NOT NULL,
                    role          TEXT NOT NULL DEFAULT 'user',
                    token_version INTEGER NOT NULL DEFAULT 1,
                    created_at    INTEGER NOT NULL
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS favorites (
                    user_id         INTEGER NOT NULL DEFAULT 1,
                    source_id       TEXT NOT NULL,
                    url             TEXT NOT NULL,
                    title           TEXT NOT NULL,
                    thumbnail_url   TEXT,
                    type            TEXT NOT NULL,
                    added_at        INTEGER NOT NULL,
                    last_read_url   TEXT,
                    last_read_name  TEXT,
                    PRIMARY KEY (user_id, source_id, url)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS watch_history (
                    user_id          INTEGER NOT NULL DEFAULT 1,
                    source_id        TEXT NOT NULL,
                    anime_url        TEXT NOT NULL,
                    ep_url           TEXT NOT NULL,
                    anime_title      TEXT NOT NULL,
                    ep_name          TEXT NOT NULL,
                    thumb            TEXT,
                    time_seconds     REAL NOT NULL,
                    duration_seconds REAL NOT NULL,
                    updated_at       INTEGER NOT NULL,
                    completed        INTEGER NOT NULL DEFAULT 0,
                    episode_number   INTEGER,
                    PRIMARY KEY (user_id, source_id, anime_url, ep_url)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS extensions (
                    pkg          TEXT PRIMARY KEY,
                    name         TEXT NOT NULL,
                    version_name TEXT NOT NULL,
                    version_code INTEGER NOT NULL,
                    is_nsfw      INTEGER NOT NULL,
                    is_anime     INTEGER NOT NULL,
                    apk_file     TEXT,
                    jar_file     TEXT,
                    source_count INTEGER NOT NULL DEFAULT 0,
                    installed_at INTEGER NOT NULL
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS categories (
                    id         INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id    INTEGER NOT NULL DEFAULT 1,
                    type       TEXT NOT NULL,
                    name       TEXT NOT NULL,
                    sort_order INTEGER NOT NULL DEFAULT 0
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS favorite_categories (
                    user_id     INTEGER NOT NULL DEFAULT 1,
                    source_id   TEXT NOT NULL,
                    url         TEXT NOT NULL,
                    category_id INTEGER NOT NULL,
                    PRIMARY KEY (user_id, source_id, url, category_id)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS library (
                    user_id         INTEGER NOT NULL DEFAULT 1,
                    source_id       TEXT NOT NULL,
                    url             TEXT NOT NULL,
                    title           TEXT NOT NULL,
                    thumbnail_url   TEXT,
                    type            TEXT NOT NULL,
                    added_at        INTEGER NOT NULL,
                    last_read_url   TEXT,
                    last_read_name  TEXT,
                    PRIMARY KEY (user_id, source_id, url)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS library_categories (
                    user_id     INTEGER NOT NULL DEFAULT 1,
                    source_id   TEXT NOT NULL,
                    url         TEXT NOT NULL,
                    category_id INTEGER NOT NULL,
                    PRIMARY KEY (user_id, source_id, url, category_id)
                )""",
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS read_history (
                    user_id      INTEGER NOT NULL DEFAULT 1,
                    source_id    TEXT NOT NULL,
                    manga_url    TEXT NOT NULL,
                    chapter_url  TEXT NOT NULL,
                    manga_title  TEXT NOT NULL,
                    chapter_name TEXT NOT NULL,
                    thumb        TEXT,
                    updated_at   INTEGER NOT NULL,
                    PRIMARY KEY (user_id, source_id, manga_url, chapter_url)
                )""",
            )
        }
        migratePerUserTables()
    }

    private fun hasColumn(table: String, col: String): Boolean =
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($table)").use { rs ->
                while (rs.next()) {
                    if (rs.getString("name").equals(col, ignoreCase = true)) return@use true
                }
                false
            }
        }

    private fun migrateTableAddUserId(table: String, createSql: String, copyCols: String) {
        if (hasColumn(table, "user_id")) return
        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            connection.createStatement().use { st ->
                st.executeUpdate("DROP TABLE IF EXISTS ${table}_v1")
                st.executeUpdate("ALTER TABLE $table RENAME TO ${table}_v1")
                st.executeUpdate(createSql)
                st.executeUpdate("INSERT INTO $table (user_id, $copyCols) SELECT 1, $copyCols FROM ${table}_v1")
                st.executeUpdate("DROP TABLE ${table}_v1")
            }
            connection.commit()
        } catch (e: Throwable) {
            runCatching { connection.rollback() }
            throw e
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    private fun migratePerUserTables() {
        migrateTableAddUserId(
            "favorites",
            """CREATE TABLE favorites (
                user_id         INTEGER NOT NULL DEFAULT 1,
                source_id       TEXT NOT NULL,
                url             TEXT NOT NULL,
                title           TEXT NOT NULL,
                thumbnail_url   TEXT,
                type            TEXT NOT NULL,
                added_at        INTEGER NOT NULL,
                last_read_url   TEXT,
                last_read_name  TEXT,
                PRIMARY KEY (user_id, source_id, url)
            )""",
            "source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name",
        )
        migrateTableAddUserId(
            "watch_history",
            """CREATE TABLE watch_history (
                user_id          INTEGER NOT NULL DEFAULT 1,
                source_id        TEXT NOT NULL,
                anime_url        TEXT NOT NULL,
                ep_url           TEXT NOT NULL,
                anime_title      TEXT NOT NULL,
                ep_name          TEXT NOT NULL,
                thumb            TEXT,
                time_seconds     REAL NOT NULL,
                duration_seconds REAL NOT NULL,
                updated_at       INTEGER NOT NULL,
                completed        INTEGER NOT NULL DEFAULT 0,
                episode_number   INTEGER,
                PRIMARY KEY (user_id, source_id, anime_url, ep_url)
            )""",
            "source_id, anime_url, ep_url, anime_title, ep_name, thumb, time_seconds, duration_seconds, updated_at, completed, episode_number",
        )
        migrateTableAddUserId(
            "categories",
            """CREATE TABLE categories (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id    INTEGER NOT NULL DEFAULT 1,
                type       TEXT NOT NULL,
                name       TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )""",
            "id, type, name, sort_order",
        )
        migrateTableAddUserId(
            "favorite_categories",
            """CREATE TABLE favorite_categories (
                user_id     INTEGER NOT NULL DEFAULT 1,
                source_id   TEXT NOT NULL,
                url         TEXT NOT NULL,
                category_id INTEGER NOT NULL,
                PRIMARY KEY (user_id, source_id, url, category_id)
            )""",
            "source_id, url, category_id",
        )
        migrateTableAddUserId(
            "library",
            """CREATE TABLE library (
                user_id         INTEGER NOT NULL DEFAULT 1,
                source_id       TEXT NOT NULL,
                url             TEXT NOT NULL,
                title           TEXT NOT NULL,
                thumbnail_url   TEXT,
                type            TEXT NOT NULL,
                added_at        INTEGER NOT NULL,
                last_read_url   TEXT,
                last_read_name  TEXT,
                PRIMARY KEY (user_id, source_id, url)
            )""",
            "source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name",
        )
        migrateTableAddUserId(
            "library_categories",
            """CREATE TABLE library_categories (
                user_id     INTEGER NOT NULL DEFAULT 1,
                source_id   TEXT NOT NULL,
                url         TEXT NOT NULL,
                category_id INTEGER NOT NULL,
                PRIMARY KEY (user_id, source_id, url, category_id)
            )""",
            "source_id, url, category_id",
        )
        migrateTableAddUserId(
            "read_history",
            """CREATE TABLE read_history (
                user_id      INTEGER NOT NULL DEFAULT 1,
                source_id    TEXT NOT NULL,
                manga_url    TEXT NOT NULL,
                chapter_url  TEXT NOT NULL,
                manga_title  TEXT NOT NULL,
                chapter_name TEXT NOT NULL,
                thumb        TEXT,
                updated_at   INTEGER NOT NULL,
                PRIMARY KEY (user_id, source_id, manga_url, chapter_url)
            )""",
            "source_id, manga_url, chapter_url, manga_title, chapter_name, thumb, updated_at",
        )
    }

    @Synchronized
    fun kvGet(key: String): String? =
        connection.prepareStatement("SELECT value FROM kv_store WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }

    @Synchronized
    fun kvSet(key: String, value: String) {
        connection.prepareStatement("INSERT OR REPLACE INTO kv_store (key, value) VALUES (?, ?)").use { ps ->
            ps.setString(1, key)
            ps.setString(2, value)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun kvDelete(key: String) {
        connection.prepareStatement("DELETE FROM kv_store WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun kvAll(prefix: String = ""): List<Pair<String, String>> =
        connection.prepareStatement("SELECT key, value FROM kv_store WHERE key LIKE ?").use { ps ->
            ps.setString(1, "$prefix%")
            ps.executeQuery().use { rs ->
                val out = mutableListOf<Pair<String, String>>()
                while (rs.next()) out.add(rs.getString(1) to rs.getString(2))
                out
            }
        }

    @Synchronized
    fun cookieAll(): List<StoredCookie> =
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT host, name, value, domain, path, expires_at, secure, http_only, host_only FROM cookies",
            ).use { rs ->
                val out = mutableListOf<StoredCookie>()
                while (rs.next()) {
                    out.add(
                        StoredCookie(
                            host = rs.getString(1),
                            name = rs.getString(2),
                            value = rs.getString(3),
                            domain = rs.getString(4),
                            path = rs.getString(5),
                            expiresAt = rs.getLong(6),
                            secure = rs.getInt(7) != 0,
                            httpOnly = rs.getInt(8) != 0,
                            hostOnly = rs.getInt(9) != 0,
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun cookieUpsert(c: StoredCookie) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO cookies (host, name, value, domain, path, expires_at, secure, http_only, host_only)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setString(1, c.host)
            ps.setString(2, c.name)
            ps.setString(3, c.value)
            ps.setString(4, c.domain)
            ps.setString(5, c.path)
            ps.setLong(6, c.expiresAt)
            ps.setInt(7, if (c.secure) 1 else 0)
            ps.setInt(8, if (c.httpOnly) 1 else 0)
            ps.setInt(9, if (c.hostOnly) 1 else 0)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun cookieDelete(host: String, name: String) {
        connection.prepareStatement("DELETE FROM cookies WHERE host = ? AND name = ?").use { ps ->
            ps.setString(1, host)
            ps.setString(2, name)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun cookieDeleteAll() {
        connection.createStatement().use { it.executeUpdate("DELETE FROM cookies") }
    }

    @Synchronized
    fun userCount(): Int =
        connection.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM users").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

    @Synchronized
    fun userAll(): List<UserRecord> =
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT id, username, password_hash, role, token_version, created_at FROM users ORDER BY id ASC",
            ).use { rs ->
                val out = mutableListOf<UserRecord>()
                while (rs.next()) {
                    out.add(
                        UserRecord(
                            id = rs.getLong(1),
                            username = rs.getString(2),
                            passwordHash = rs.getString(3),
                            role = rs.getString(4),
                            tokenVersion = rs.getInt(5),
                            createdAt = rs.getLong(6),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun userGetById(id: Long): UserRecord? =
        connection.prepareStatement(
            "SELECT id, username, password_hash, role, token_version, created_at FROM users WHERE id = ?",
        ).use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else UserRecord(
                    id = rs.getLong(1),
                    username = rs.getString(2),
                    passwordHash = rs.getString(3),
                    role = rs.getString(4),
                    tokenVersion = rs.getInt(5),
                    createdAt = rs.getLong(6),
                )
            }
        }

    @Synchronized
    fun userGetByUsername(username: String): UserRecord? =
        connection.prepareStatement(
            "SELECT id, username, password_hash, role, token_version, created_at FROM users WHERE username = ?",
        ).use { ps ->
            ps.setString(1, username)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else UserRecord(
                    id = rs.getLong(1),
                    username = rs.getString(2),
                    passwordHash = rs.getString(3),
                    role = rs.getString(4),
                    tokenVersion = rs.getInt(5),
                    createdAt = rs.getLong(6),
                )
            }
        }

    @Synchronized
    fun userCreate(username: String, passwordHash: String, role: String = "user", tokenVersion: Int = 1, explicitId: Long? = null): UserRecord {
        val now = System.currentTimeMillis()
        val id = if (explicitId != null) {
            connection.prepareStatement(
                "INSERT INTO users (id, username, password_hash, role, token_version, created_at) VALUES (?, ?, ?, ?, ?, ?)",
            ).use { ps ->
                ps.setLong(1, explicitId)
                ps.setString(2, username)
                ps.setString(3, passwordHash)
                ps.setString(4, role)
                ps.setInt(5, tokenVersion)
                ps.setLong(6, now)
                ps.executeUpdate()
            }
            explicitId
        } else {
            connection.prepareStatement(
                "INSERT INTO users (username, password_hash, role, token_version, created_at) VALUES (?, ?, ?, ?, ?)",
                java.sql.Statement.RETURN_GENERATED_KEYS,
            ).use { ps ->
                ps.setString(1, username)
                ps.setString(2, passwordHash)
                ps.setString(3, role)
                ps.setInt(4, tokenVersion)
                ps.setLong(5, now)
                ps.executeUpdate()
                ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
            }
        }
        return UserRecord(id, username, passwordHash, role, tokenVersion, now)
    }

    @Synchronized
    fun userUpdatePassword(id: Long, passwordHash: String): Int {
        val nextVer = (userGetById(id)?.tokenVersion ?: 1) + 1
        connection.prepareStatement("UPDATE users SET password_hash = ?, token_version = ? WHERE id = ?").use { ps ->
            ps.setString(1, passwordHash)
            ps.setInt(2, nextVer)
            ps.setLong(3, id)
            ps.executeUpdate()
        }
        return nextVer
    }

    @Synchronized
    fun userUpdateRole(id: Long, role: String): Boolean {
        connection.prepareStatement("UPDATE users SET role = ? WHERE id = ?").use { ps ->
            ps.setString(1, role)
            ps.setLong(2, id)
            return ps.executeUpdate() > 0
        }
    }

    @Synchronized
    fun userDelete(id: Long): Boolean {
        val tables = listOf("favorites", "favorite_categories", "library", "library_categories", "categories", "watch_history", "read_history")
        for (t in tables) {
            connection.prepareStatement("DELETE FROM $t WHERE user_id = ?").use { ps ->
                ps.setLong(1, id)
                ps.executeUpdate()
            }
        }
        connection.prepareStatement("DELETE FROM users WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            return ps.executeUpdate() > 0
        }
    }

    @Synchronized
    fun favoriteAll(userId: Long): List<Favorite> =
        connection.prepareStatement(
            "SELECT source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name FROM favorites WHERE user_id = ?",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<Favorite>()
                while (rs.next()) {
                    out.add(
                        Favorite(
                            sourceId = rs.getString(1),
                            url = rs.getString(2),
                            title = rs.getString(3),
                            thumbnailUrl = rs.getString(4),
                            type = rs.getString(5),
                            addedAt = rs.getLong(6),
                            lastReadUrl = rs.getString(7),
                            lastReadName = rs.getString(8),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun favoriteGet(userId: Long, sourceId: String, url: String): Favorite? =
        connection.prepareStatement(
            "SELECT source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name FROM favorites WHERE user_id = ? AND source_id = ? AND url = ?",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else Favorite(
                    sourceId = rs.getString(1),
                    url = rs.getString(2),
                    title = rs.getString(3),
                    thumbnailUrl = rs.getString(4),
                    type = rs.getString(5),
                    addedAt = rs.getLong(6),
                    lastReadUrl = rs.getString(7),
                    lastReadName = rs.getString(8),
                )
            }
        }

    @Synchronized
    fun favoriteUpsert(userId: Long, f: Favorite) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO favorites (user_id, source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, f.sourceId)
            ps.setString(3, f.url)
            ps.setString(4, f.title)
            ps.setString(5, f.thumbnailUrl)
            ps.setString(6, f.type)
            ps.setLong(7, f.addedAt)
            ps.setString(8, f.lastReadUrl)
            ps.setString(9, f.lastReadName)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun favoriteDelete(userId: Long, sourceId: String, url: String) {
        connection.prepareStatement("DELETE FROM favorites WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun favoriteSetProgress(userId: Long, sourceId: String, url: String, lastReadUrl: String?, lastReadName: String?) {
        connection.prepareStatement("UPDATE favorites SET last_read_url = ?, last_read_name = ? WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setString(1, lastReadUrl)
            ps.setString(2, lastReadName)
            ps.setLong(3, userId)
            ps.setString(4, sourceId)
            ps.setString(5, url)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun watchAll(userId: Long): List<WatchEntry> =
        connection.prepareStatement(
            "SELECT source_id, anime_url, ep_url, anime_title, ep_name, thumb, time_seconds, duration_seconds, updated_at, completed, episode_number FROM watch_history WHERE user_id = ? ORDER BY updated_at DESC",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<WatchEntry>()
                while (rs.next()) {
                    val epNum = rs.getInt(11)
                    out.add(
                        WatchEntry(
                            sourceId = rs.getString(1),
                            animeUrl = rs.getString(2),
                            epUrl = rs.getString(3),
                            animeTitle = rs.getString(4),
                            epName = rs.getString(5),
                            thumb = rs.getString(6),
                            timeSeconds = rs.getDouble(7),
                            durationSeconds = rs.getDouble(8),
                            updatedAt = rs.getLong(9),
                            completed = rs.getInt(10) != 0,
                            episodeNumber = if (rs.wasNull()) null else epNum,
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun watchUpsert(userId: Long, w: WatchEntry) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO watch_history (user_id, source_id, anime_url, ep_url, anime_title, ep_name, thumb, time_seconds, duration_seconds, updated_at, completed, episode_number)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, w.sourceId)
            ps.setString(3, w.animeUrl)
            ps.setString(4, w.epUrl)
            ps.setString(5, w.animeTitle)
            ps.setString(6, w.epName)
            ps.setString(7, w.thumb)
            ps.setDouble(8, w.timeSeconds)
            ps.setDouble(9, w.durationSeconds)
            ps.setLong(10, w.updatedAt)
            ps.setInt(11, if (w.completed) 1 else 0)
            if (w.episodeNumber != null) ps.setInt(12, w.episodeNumber) else ps.setNull(12, java.sql.Types.INTEGER)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun watchDelete(userId: Long, sourceId: String, animeUrl: String, epUrl: String) {
        connection.prepareStatement("DELETE FROM watch_history WHERE user_id = ? AND source_id = ? AND anime_url = ? AND ep_url = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, animeUrl)
            ps.setString(4, epUrl)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun extensionAll(): List<StoredExtension> =
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT pkg, name, version_name, version_code, is_nsfw, is_anime, apk_file, jar_file, source_count, installed_at FROM extensions",
            ).use { rs ->
                val out = mutableListOf<StoredExtension>()
                while (rs.next()) {
                    out.add(
                        StoredExtension(
                            pkg = rs.getString(1),
                            name = rs.getString(2),
                            versionName = rs.getString(3),
                            versionCode = rs.getLong(4),
                            isNsfw = rs.getInt(5) != 0,
                            isAnime = rs.getInt(6) != 0,
                            apkFile = rs.getString(7),
                            jarFile = rs.getString(8),
                            sourceCount = rs.getInt(9),
                            installedAt = rs.getLong(10),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun extensionUpsert(e: StoredExtension) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO extensions
               (pkg, name, version_name, version_code, is_nsfw, is_anime, apk_file, jar_file, source_count, installed_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setString(1, e.pkg)
            ps.setString(2, e.name)
            ps.setString(3, e.versionName)
            ps.setLong(4, e.versionCode)
            ps.setInt(5, if (e.isNsfw) 1 else 0)
            ps.setInt(6, if (e.isAnime) 1 else 0)
            ps.setString(7, e.apkFile)
            ps.setString(8, e.jarFile)
            ps.setInt(9, e.sourceCount)
            ps.setLong(10, e.installedAt)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun extensionDelete(pkg: String) {
        connection.prepareStatement("DELETE FROM extensions WHERE pkg = ?").use { ps ->
            ps.setString(1, pkg)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun reposGet(): List<String> {
        val raw = kvGet("user_repos") ?: return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    @Synchronized
    fun reposSet(repos: List<String>) {
        val filtered = repos.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (filtered.isEmpty()) {
            kvDelete("user_repos")
        } else {
            kvSet("user_repos", filtered.joinToString("\n"))
        }
    }

    @Synchronized
    fun disabledSourcesGet(): Set<String> {
        val raw = kvGet("disabled_sources") ?: return emptySet()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    @Synchronized
    fun setSourceEnabled(sourceId: String, enabled: Boolean) =
        setSourcesEnabled(listOf(sourceId), enabled)

    @Synchronized
    fun setSourcesEnabled(sourceIds: List<String>, enabled: Boolean) {
        val ids = sourceIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return
        val cur = disabledSourcesGet().toMutableSet()
        if (enabled) cur.removeAll(ids.toSet()) else cur.addAll(ids)
        if (cur.isEmpty()) {
            kvDelete("disabled_sources")
        } else {
            kvSet("disabled_sources", cur.sorted().joinToString("\n"))
        }
    }

    @Synchronized
    fun categoriesAll(userId: Long): List<Category> =
        connection.prepareStatement(
            "SELECT id, type, name, sort_order FROM categories WHERE user_id = ? ORDER BY type, sort_order, id",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<Category>()
                while (rs.next()) {
                    out.add(
                        Category(
                            id = rs.getLong(1),
                            type = rs.getString(2),
                            name = rs.getString(3),
                            sortOrder = rs.getInt(4),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun categoryCreate(userId: Long, type: String, name: String): Category {
        val cleanType = if (type == "anime") "anime" else "manga"
        val nextOrder = connection.prepareStatement("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM categories WHERE user_id = ? AND type = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, cleanType)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
        val id = connection.prepareStatement(
            "INSERT INTO categories (user_id, type, name, sort_order) VALUES (?, ?, ?, ?)",
            java.sql.Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, cleanType)
            ps.setString(3, name.trim())
            ps.setInt(4, nextOrder)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
        return Category(id = id, type = cleanType, name = name.trim(), sortOrder = nextOrder)
    }

    @Synchronized
    fun categoryRename(userId: Long, id: Long, name: String): Boolean {
        connection.prepareStatement("UPDATE categories SET name = ? WHERE id = ? AND user_id = ?").use { ps ->
            ps.setString(1, name.trim())
            ps.setLong(2, id)
            ps.setLong(3, userId)
            return ps.executeUpdate() > 0
        }
    }

    @Synchronized
    fun categoryDelete(userId: Long, id: Long) {
        val deleted = connection.prepareStatement("DELETE FROM categories WHERE id = ? AND user_id = ?").use { ps ->
            ps.setLong(1, id)
            ps.setLong(2, userId)
            ps.executeUpdate() > 0
        }
        if (!deleted) return
        connection.prepareStatement("DELETE FROM favorite_categories WHERE user_id = ? AND category_id = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setLong(2, id)
            ps.executeUpdate()
        }
        connection.prepareStatement("DELETE FROM library_categories WHERE user_id = ? AND category_id = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setLong(2, id)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun favoriteCategoriesMap(userId: Long): Map<Pair<String, String>, List<Long>> =
        connection.prepareStatement("SELECT source_id, url, category_id FROM favorite_categories WHERE user_id = ?").use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableMapOf<Pair<String, String>, MutableList<Long>>()
                while (rs.next()) {
                    val key = rs.getString(1) to rs.getString(2)
                    out.getOrPut(key) { mutableListOf() }.add(rs.getLong(3))
                }
                out
            }
        }

    @Synchronized
    fun favoriteCategoriesSet(userId: Long, sourceId: String, url: String, categoryIds: List<Long>) {
        connection.prepareStatement("DELETE FROM favorite_categories WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeUpdate()
        }
        if (categoryIds.isNotEmpty()) {
            connection.prepareStatement(
                "INSERT OR IGNORE INTO favorite_categories (user_id, source_id, url, category_id) SELECT ?, ?, ?, id FROM categories WHERE id = ? AND user_id = ?",
            ).use { ps ->
                for (cid in categoryIds.distinct()) {
                    ps.setLong(1, userId)
                    ps.setString(2, sourceId)
                    ps.setString(3, url)
                    ps.setLong(4, cid)
                    ps.setLong(5, userId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    @Synchronized
    fun libraryAll(userId: Long): List<Favorite> =
        connection.prepareStatement(
            "SELECT source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name FROM library WHERE user_id = ?",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<Favorite>()
                while (rs.next()) {
                    out.add(
                        Favorite(
                            sourceId = rs.getString(1),
                            url = rs.getString(2),
                            title = rs.getString(3),
                            thumbnailUrl = rs.getString(4),
                            type = rs.getString(5),
                            addedAt = rs.getLong(6),
                            lastReadUrl = rs.getString(7),
                            lastReadName = rs.getString(8),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun libraryGet(userId: Long, sourceId: String, url: String): Favorite? =
        connection.prepareStatement(
            "SELECT source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name FROM library WHERE user_id = ? AND source_id = ? AND url = ?",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else Favorite(
                    sourceId = rs.getString(1),
                    url = rs.getString(2),
                    title = rs.getString(3),
                    thumbnailUrl = rs.getString(4),
                    type = rs.getString(5),
                    addedAt = rs.getLong(6),
                    lastReadUrl = rs.getString(7),
                    lastReadName = rs.getString(8),
                )
            }
        }

    @Synchronized
    fun libraryUpsert(userId: Long, f: Favorite) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO library (user_id, source_id, url, title, thumbnail_url, type, added_at, last_read_url, last_read_name)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, f.sourceId)
            ps.setString(3, f.url)
            ps.setString(4, f.title)
            ps.setString(5, f.thumbnailUrl)
            ps.setString(6, f.type)
            ps.setLong(7, f.addedAt)
            ps.setString(8, f.lastReadUrl)
            ps.setString(9, f.lastReadName)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun libraryDelete(userId: Long, sourceId: String, url: String) {
        connection.prepareStatement("DELETE FROM library WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun librarySetProgress(userId: Long, sourceId: String, url: String, lastReadUrl: String?, lastReadName: String?) {
        connection.prepareStatement("UPDATE library SET last_read_url = ?, last_read_name = ? WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setString(1, lastReadUrl)
            ps.setString(2, lastReadName)
            ps.setLong(3, userId)
            ps.setString(4, sourceId)
            ps.setString(5, url)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun libraryCategoriesMap(userId: Long): Map<Pair<String, String>, List<Long>> =
        connection.prepareStatement("SELECT source_id, url, category_id FROM library_categories WHERE user_id = ?").use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableMapOf<Pair<String, String>, MutableList<Long>>()
                while (rs.next()) {
                    val key = rs.getString(1) to rs.getString(2)
                    out.getOrPut(key) { mutableListOf() }.add(rs.getLong(3))
                }
                out
            }
        }

    @Synchronized
    fun libraryCategoriesSet(userId: Long, sourceId: String, url: String, categoryIds: List<Long>) {
        connection.prepareStatement("DELETE FROM library_categories WHERE user_id = ? AND source_id = ? AND url = ?").use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, url)
            ps.executeUpdate()
        }
        if (categoryIds.isNotEmpty()) {
            connection.prepareStatement(
                "INSERT OR IGNORE INTO library_categories (user_id, source_id, url, category_id) SELECT ?, ?, ?, id FROM categories WHERE id = ? AND user_id = ?",
            ).use { ps ->
                for (cid in categoryIds.distinct()) {
                    ps.setLong(1, userId)
                    ps.setString(2, sourceId)
                    ps.setString(3, url)
                    ps.setLong(4, cid)
                    ps.setLong(5, userId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    @Synchronized
    fun readHistoryAll(userId: Long): List<ReadHistoryEntry> =
        connection.prepareStatement(
            "SELECT source_id, manga_url, chapter_url, manga_title, chapter_name, thumb, updated_at FROM read_history WHERE user_id = ? ORDER BY updated_at DESC",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<ReadHistoryEntry>()
                while (rs.next()) {
                    out.add(
                        ReadHistoryEntry(
                            sourceId = rs.getString(1),
                            mangaUrl = rs.getString(2),
                            chapterUrl = rs.getString(3),
                            mangaTitle = rs.getString(4),
                            chapterName = rs.getString(5),
                            thumb = rs.getString(6),
                            updatedAt = rs.getLong(7),
                        ),
                    )
                }
                out
            }
        }

    @Synchronized
    fun readHistoryUpsert(userId: Long, r: ReadHistoryEntry) {
        connection.prepareStatement(
            """INSERT OR REPLACE INTO read_history (user_id, source_id, manga_url, chapter_url, manga_title, chapter_name, thumb, updated_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, r.sourceId)
            ps.setString(3, r.mangaUrl)
            ps.setString(4, r.chapterUrl)
            ps.setString(5, r.mangaTitle)
            ps.setString(6, r.chapterName)
            ps.setString(7, r.thumb)
            ps.setLong(8, r.updatedAt)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun readHistoryDelete(userId: Long, sourceId: String, mangaUrl: String, chapterUrl: String) {
        connection.prepareStatement(
            "DELETE FROM read_history WHERE user_id = ? AND source_id = ? AND manga_url = ? AND chapter_url = ?",
        ).use { ps ->
            ps.setLong(1, userId)
            ps.setString(2, sourceId)
            ps.setString(3, mangaUrl)
            ps.setString(4, chapterUrl)
            ps.executeUpdate()
        }
    }

    override fun close() {
        if (!isSharedInstance) {
            runCatching { connection.close() }
        }
    }
}
