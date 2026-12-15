package miwayomi.auth

import android.compat.CompatRuntime
import eu.kanade.tachiyomi.network.SqliteStore
import io.ktor.http.Cookie
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import miwayomi.di.ConfigHolder
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class AuthManager(
    private val store: SqliteStore = SqliteStore(File(CompatRuntime.cacheDir, "miwayomi.db")),
) {
    companion object {
        const val SESSION_COOKIE = "miwayomi_session"
        private const val KV_USER = "auth_username"
        private const val KV_HASH = "auth_password_hash"
        private const val KV_SECRET = "auth_hmac_secret"
        private const val KV_VERSION = "auth_token_version"

        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_KEY_BITS = 256
        private const val SESSION_TTL_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX_ATTEMPTS = 8
        private const val WINDOW_MS = 5L * 60 * 1000
    }

    private data class AttemptBucket(var count: Int, var resetAt: Long)

    private val random = SecureRandom()
    private val b64Enc = Base64.getUrlEncoder().withoutPadding()
    private val b64Dec = Base64.getUrlDecoder()
    private val attempts = ConcurrentHashMap<String, AttemptBucket>()

    @Volatile
    private var cachedSecret: ByteArray? = null

    @Volatile
    private var cachedVersion: Int? = null

    val isEnabled: Boolean
        get() = ConfigHolder.config.authEnabled

    val isLockedByEnv: Boolean
        get() = ConfigHolder.config.authPass != null

    val isConfigured: Boolean
        get() = isLockedByEnv || (store.kvGet(KV_USER) != null && store.kvGet(KV_HASH) != null)

    fun configuredUsername(): String? =
        if (isLockedByEnv) (ConfigHolder.config.authUser ?: "admin")
        else store.kvGet(KV_USER)

    @Synchronized
    fun setup(username: String, password: String): String? {
        if (!isEnabled) return "authentication is disabled"
        if (isLockedByEnv) return "credentials are managed via environment/CLI"
        if (isConfigured) return "account is already configured"
        val user = username.trim()
        if (user.length !in 1..64) return "username must be 1 to 64 characters"
        if (password.length < 4) return "password must be at least 4 characters"

        store.kvSet(KV_USER, user)
        store.kvSet(KV_HASH, hashPassword(password))
        ensureSecret()
        if (store.kvGet(KV_VERSION) == null) {
            store.kvSet(KV_VERSION, "1")
            cachedVersion = 1
        }
        return null
    }

    enum class LoginResult { OK, INVALID, RATE_LIMITED, NOT_CONFIGURED }

    fun login(username: String, password: String, clientIp: String): LoginResult {
        if (!isConfigured) return LoginResult.NOT_CONFIGURED
        if (isRateLimited(clientIp)) return LoginResult.RATE_LIMITED

        val ok = verifyCredentials(username.trim(), password)
        if (ok) {
            attempts.remove(clientIp)
            return LoginResult.OK
        }
        recordFailure(clientIp)
        return LoginResult.INVALID
    }

    @Synchronized
    fun changePassword(currentPassword: String, newPassword: String): String? {
        if (isLockedByEnv) return "credentials are managed via environment/CLI"
        val user = configuredUsername() ?: return "account not configured"
        if (!verifyCredentials(user, currentPassword)) return "current password is incorrect"
        if (newPassword.length < 4) return "new password must be at least 4 characters"

        store.kvSet(KV_HASH, hashPassword(newPassword))
        val nextVer = tokenVersion() + 1
        store.kvSet(KV_VERSION, nextVer.toString())
        cachedVersion = nextVer
        return null
    }

    fun isAuthenticated(call: ApplicationCall): Boolean {
        if (!isEnabled) return true
        if (!isConfigured) return false

        val cookieToken = call.request.cookies[SESSION_COOKIE]
        if (cookieToken != null && verifyToken(cookieToken) != null) {
            return true
        }

        val authHeader = call.request.headers["Authorization"]
        if (authHeader != null && authHeader.startsWith("Basic ", ignoreCase = true)) {
            val raw = runCatching {
                String(Base64.getDecoder().decode(authHeader.substring(6).trim()), Charsets.UTF_8)
            }.getOrNull()
            if (raw != null) {
                val sep = raw.indexOf(':')
                if (sep > 0) {
                    val u = raw.substring(0, sep)
                    val p = raw.substring(sep + 1)
                    if (verifyCredentials(u, p)) return true
                }
            }
        }
        return false
    }

    fun sessionUsername(call: ApplicationCall): String? {
        if (!isEnabled) return null
        call.request.cookies[SESSION_COOKIE]?.let { tok ->
            verifyToken(tok)?.let { return it }
        }
        return configuredUsername()
    }

    fun issueSessionCookie(call: ApplicationCall, username: String, rememberMe: Boolean) {
        val token = createToken(username)
        val isHttps = call.request.headers["X-Forwarded-Proto"]?.equals("https", ignoreCase = true) == true ||
            call.request.origin.scheme.equals("https", ignoreCase = true)
        call.response.cookies.append(
            Cookie(
                name = SESSION_COOKIE,
                value = token,
                maxAge = if (rememberMe) (SESSION_TTL_MS / 1000).toInt() else null,
                path = "/",
                secure = isHttps,
                httpOnly = true,
                extensions = mapOf("SameSite" to "Lax"),
            ),
        )
    }

    fun clearSessionCookie(call: ApplicationCall) {
        call.response.cookies.append(
            Cookie(
                name = SESSION_COOKIE,
                value = "",
                maxAge = 0,
                path = "/",
                httpOnly = true,
                extensions = mapOf("SameSite" to "Lax"),
            ),
        )
    }

    private fun verifyCredentials(username: String, password: String): Boolean {
        val expectedUser = configuredUsername() ?: return false
        val userOk = constantTimeEquals(username.toByteArray(Charsets.UTF_8), expectedUser.toByteArray(Charsets.UTF_8))
        val passOk = if (isLockedByEnv) {
            val expectedPass = ConfigHolder.config.authPass ?: return false
            val a = sha256(password.toByteArray(Charsets.UTF_8))
            val b = sha256(expectedPass.toByteArray(Charsets.UTF_8))
            MessageDigest.isEqual(a, b)
        } else {
            val stored = store.kvGet(KV_HASH) ?: return false
            verifyPbkdf2(password, stored)
        }
        return userOk && passOk
    }

    private fun hashPassword(password: String): String {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val hash = pbkdf2(password, salt, PBKDF2_ITERATIONS)
        return listOf("pbkdf2", PBKDF2_ITERATIONS, b64Enc.encodeToString(salt), b64Enc.encodeToString(hash))
            .joinToString("$")
    }

    private fun verifyPbkdf2(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = runCatching { b64Dec.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { b64Dec.decode(parts[3]) }.getOrNull() ?: return false
        val actual = pbkdf2(password, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, PBKDF2_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun createToken(username: String): String {
        val userB64 = b64Enc.encodeToString(username.toByteArray(Charsets.UTF_8))
        val exp = System.currentTimeMillis() + SESSION_TTL_MS
        val ver = tokenVersion()
        val payload = "$userB64.$exp.$ver"
        val sig = hmac(payload)
        return "$payload.${b64Enc.encodeToString(sig)}"
    }

    private fun verifyToken(token: String): String? {
        val parts = token.split('.')
        if (parts.size != 4) return null
        val payload = "${parts[0]}.${parts[1]}.${parts[2]}"
        val actualSig = hmac(payload)
        val givenSig = runCatching { b64Dec.decode(parts[3]) }.getOrNull() ?: return null
        if (!MessageDigest.isEqual(actualSig, givenSig)) return null

        val exp = parts[1].toLongOrNull() ?: return null
        if (System.currentTimeMillis() > exp) return null
        val ver = parts[2].toIntOrNull() ?: return null
        if (ver != tokenVersion()) return null

        val user = runCatching { String(b64Dec.decode(parts[0]), Charsets.UTF_8) }.getOrNull() ?: return null
        if (user != configuredUsername()) return null
        return user
    }

    private fun ensureSecret(): ByteArray {
        cachedSecret?.let { return it }
        synchronized(this) {
            cachedSecret?.let { return it }
            val existing = store.kvGet(KV_SECRET)?.let { runCatching { b64Dec.decode(it) }.getOrNull() }
            val secret = if (existing != null && existing.size == 32) {
                existing
            } else {
                ByteArray(32).also { random.nextBytes(it) }.also {
                    store.kvSet(KV_SECRET, b64Enc.encodeToString(it))
                }
            }
            cachedSecret = secret
            return secret
        }
    }

    private fun tokenVersion(): Int {
        cachedVersion?.let { return it }
        val v = store.kvGet(KV_VERSION)?.toIntOrNull() ?: 1
        cachedVersion = v
        return v
    }

    private fun hmac(data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ensureSecret(), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean =
        MessageDigest.isEqual(sha256(a), sha256(b))

    private fun isRateLimited(ip: String): Boolean {
        val now = System.currentTimeMillis()
        val bucket = attempts[ip] ?: return false
        if (now > bucket.resetAt) {
            attempts.remove(ip)
            return false
        }
        return bucket.count >= MAX_ATTEMPTS
    }

    private fun recordFailure(ip: String) {
        val now = System.currentTimeMillis()
        attempts.compute(ip) { _, prev ->
            if (prev == null || now > prev.resetAt) AttemptBucket(1, now + WINDOW_MS)
            else prev.apply { count++ }
        }
    }
}
