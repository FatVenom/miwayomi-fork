package miwayomi.auth

import android.compat.CompatRuntime
import android.compat.UserContextHolder
import eu.kanade.tachiyomi.network.SqliteStore
import eu.kanade.tachiyomi.network.UserRecord
import io.ktor.http.Cookie
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import kotlinx.coroutines.ThreadContextElement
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
import kotlin.coroutines.CoroutineContext

data class AuthUser(
    val id: Long,
    val username: String,
    val role: String,
)

class UserCoroutineContext(
    private val userKey: String?,
) : ThreadContextElement<String?> {
    companion object Key : CoroutineContext.Key<UserCoroutineContext>
    override val key: CoroutineContext.Key<*> get() = Key

    override fun updateThreadContext(context: CoroutineContext): String? {
        val prev = UserContextHolder.get()
        UserContextHolder.set(userKey)
        return prev
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: String?) {
        UserContextHolder.set(oldState)
    }
}

class AuthManager(
    private val store: SqliteStore = SqliteStore.shared(File(CompatRuntime.cacheDir, "miwayomi.db")),
) {
    companion object {
        const val SESSION_COOKIE = "miwayomi_session"
        private const val KV_USER = "auth_username"
        private const val KV_HASH = "auth_password_hash"
        private const val KV_SECRET = "auth_hmac_secret"
        private const val KV_VERSION = "auth_token_version"
        private const val KV_ALLOW_SIGNUP = "auth_allow_signup"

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

    init {
        migrateLegacyAccount()
    }

    @Synchronized
    private fun migrateLegacyAccount() {
        if (store.userCount() == 0) {
            val legacyUser = store.kvGet(KV_USER)
            val legacyHash = store.kvGet(KV_HASH)
            val legacyVer = store.kvGet(KV_VERSION)?.toIntOrNull() ?: 1
            if (!legacyUser.isNullOrBlank() && !legacyHash.isNullOrBlank()) {
                store.userCreate(
                    username = legacyUser.trim(),
                    passwordHash = legacyHash,
                    role = "admin",
                    tokenVersion = legacyVer,
                    explicitId = 1L,
                )
                CompatRuntime.migrateLegacySourcePrefsToUser("u1")
            } else if (isLockedByEnv) {
                val envUser = (ConfigHolder.config.authUser ?: "admin").trim().ifEmpty { "admin" }
                store.userCreate(
                    username = envUser,
                    passwordHash = hashPassword(ConfigHolder.config.authPass ?: "admin"),
                    role = "admin",
                    tokenVersion = 1,
                    explicitId = 1L,
                )
                CompatRuntime.migrateLegacySourcePrefsToUser("u1")
            }
        }
        ensureSecret()
    }

    val isEnabled: Boolean
        get() = ConfigHolder.config.authEnabled

    val isLockedByEnv: Boolean
        get() = ConfigHolder.config.authPass != null

    val isConfigured: Boolean
        get() = isLockedByEnv || store.userCount() > 0

    fun allowSignup(): Boolean = store.kvGet(KV_ALLOW_SIGNUP) == "true"

    @Synchronized
    fun setAllowSignup(allow: Boolean) {
        store.kvSet(KV_ALLOW_SIGNUP, if (allow) "true" else "false")
    }

    @Synchronized
    fun setup(username: String, password: String): Pair<String?, AuthUser?> {
        if (!isEnabled) return "authentication is disabled" to null
        if (isLockedByEnv) return "credentials are managed via environment/CLI" to null
        if (store.userCount() > 0) return "account is already configured" to null
        val user = username.trim()
        if (user.length !in 1..64) return "username must be 1 to 64 characters" to null
        if (password.length < 4) return "password must be at least 4 characters" to null

        val created = store.userCreate(user, hashPassword(password), role = "admin", explicitId = 1L)
        CompatRuntime.migrateLegacySourcePrefsToUser("u${created.id}")
        ensureSecret()
        return null to AuthUser(created.id, created.username, created.role)
    }

    @Synchronized
    fun createUser(username: String, password: String, role: String = "user"): Pair<String?, UserRecord?> {
        val user = username.trim()
        if (user.length !in 1..64) return "username must be 1 to 64 characters" to null
        if (password.length < 4) return "password must be at least 4 characters" to null
        if (store.userGetByUsername(user) != null) return "username already exists" to null
        val cleanRole = if (role == "admin") "admin" else "user"
        val created = store.userCreate(user, hashPassword(password), role = cleanRole)
        return null to created
    }

    enum class LoginResult { OK, INVALID, RATE_LIMITED, NOT_CONFIGURED }

    data class LoginOutcome(val result: LoginResult, val user: AuthUser? = null)

    fun login(username: String, password: String, clientIp: String): LoginOutcome {
        if (!isConfigured) return LoginOutcome(LoginResult.NOT_CONFIGURED)
        if (isRateLimited(clientIp)) return LoginOutcome(LoginResult.RATE_LIMITED)

        val user = verifyCredentials(username.trim(), password)
        if (user != null) {
            attempts.remove(clientIp)
            return LoginOutcome(LoginResult.OK, user)
        }
        recordFailure(clientIp)
        return LoginOutcome(LoginResult.INVALID)
    }

    fun isSignupRateLimited(clientIp: String): Boolean = isRateLimited("signup:$clientIp")

    fun recordSignupAttempt(clientIp: String) = recordFailure("signup:$clientIp")

    @Synchronized
    fun changeOwnPassword(userId: Long, currentPassword: String, newPassword: String): String? {
        val rec = store.userGetById(userId) ?: return "account not found"
        if (isLockedByEnv && rec.id == 1L) return "admin credentials are managed via environment/CLI"
        if (!verifyPbkdf2(currentPassword, rec.passwordHash)) return "current password is incorrect"
        if (newPassword.length < 4) return "new password must be at least 4 characters"
        store.userUpdatePassword(userId, hashPassword(newPassword))
        return null
    }

    @Synchronized
    fun adminResetPassword(targetUserId: Long, newPassword: String): String? {
        val rec = store.userGetById(targetUserId) ?: return "user not found"
        if (isLockedByEnv && rec.id == 1L) return "admin credentials are managed via environment/CLI"
        if (newPassword.length < 4) return "new password must be at least 4 characters"
        store.userUpdatePassword(targetUserId, hashPassword(newPassword))
        return null
    }

    @Synchronized
    fun adminUpdateRole(actingUserId: Long, targetUserId: Long, newRole: String): String? {
        if (newRole != "admin" && newRole != "user") return "invalid role"
        val rec = store.userGetById(targetUserId) ?: return "user not found"
        if (rec.id == actingUserId && newRole != "admin") return "cannot remove your own admin role"
        if (rec.role == "admin" && newRole != "admin") {
            val adminCount = store.userAll().count { it.role == "admin" }
            if (adminCount <= 1) return "cannot demote the last admin"
        }
        store.userUpdateRole(targetUserId, newRole)
        return null
    }

    @Synchronized
    fun adminDeleteUser(actingUserId: Long, targetUserId: Long): String? {
        if (targetUserId == actingUserId) return "cannot delete your own account"
        val rec = store.userGetById(targetUserId) ?: return "user not found"
        if (rec.role == "admin") {
            val adminCount = store.userAll().count { it.role == "admin" }
            if (adminCount <= 1) return "cannot delete the last admin"
        }
        store.userDelete(targetUserId)
        CompatRuntime.deleteUserPrefs("u$targetUserId")
        return null
    }

    fun listUsers(): List<UserRecord> = store.userAll()

    fun authenticate(call: ApplicationCall): AuthUser? {
        if (!isEnabled) {
            val first = store.userGetById(1L) ?: store.userAll().firstOrNull()
            return AuthUser(first?.id ?: 1L, first?.username ?: "admin", "admin")
        }
        if (!isConfigured) return null

        val cookieToken = call.request.cookies[SESSION_COOKIE]
        if (cookieToken != null) {
            verifyToken(cookieToken)?.let { return it }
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
                    verifyCredentials(u.trim(), p)?.let { return it }
                }
            }
        }
        return null
    }

    fun issueSessionCookie(call: ApplicationCall, user: AuthUser, rememberMe: Boolean) {
        val rec = store.userGetById(user.id)
        val ver = rec?.tokenVersion ?: 1
        val token = createToken(user.id, ver)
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

    private fun verifyCredentials(username: String, password: String): AuthUser? {
        if (isLockedByEnv) {
            val envUser = (ConfigHolder.config.authUser ?: "admin").trim()
            val envPass = ConfigHolder.config.authPass
            if (envPass != null && constantTimeEquals(username.toByteArray(Charsets.UTF_8), envUser.toByteArray(Charsets.UTF_8))) {
                val a = sha256(password.toByteArray(Charsets.UTF_8))
                val b = sha256(envPass.toByteArray(Charsets.UTF_8))
                if (MessageDigest.isEqual(a, b)) {
                    val row = store.userGetByUsername(envUser) ?: store.userGetById(1L)
                    return AuthUser(row?.id ?: 1L, envUser, "admin")
                }
                return null
            }
        }
        val rec = store.userGetByUsername(username) ?: return null
        if (!verifyPbkdf2(password, rec.passwordHash)) return null
        return AuthUser(rec.id, rec.username, rec.role)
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

    private fun createToken(userId: Long, version: Int): String {
        val exp = System.currentTimeMillis() + SESSION_TTL_MS
        val payload = "v2.$userId.$exp.$version"
        val sig = hmac(payload)
        return "$payload.${b64Enc.encodeToString(sig)}"
    }

    private fun verifyToken(token: String): AuthUser? {
        val parts = token.split('.')
        if (parts.size == 5 && parts[0] == "v2") {
            val payload = "${parts[0]}.${parts[1]}.${parts[2]}.${parts[3]}"
            val actualSig = hmac(payload)
            val givenSig = runCatching { b64Dec.decode(parts[4]) }.getOrNull() ?: return null
            if (!MessageDigest.isEqual(actualSig, givenSig)) return null

            val uid = parts[1].toLongOrNull() ?: return null
            val exp = parts[2].toLongOrNull() ?: return null
            if (System.currentTimeMillis() > exp) return null
            val ver = parts[3].toIntOrNull() ?: return null

            val rec = store.userGetById(uid) ?: return null
            if (ver != rec.tokenVersion) return null
            val displayUser = if (isLockedByEnv && rec.id == 1L) (ConfigHolder.config.authUser ?: rec.username) else rec.username
            return AuthUser(rec.id, displayUser, rec.role)
        }
        // Backward compatibility for v1.1 single-user tokens
        if (parts.size == 4) {
            val payload = "${parts[0]}.${parts[1]}.${parts[2]}"
            val actualSig = hmac(payload)
            val givenSig = runCatching { b64Dec.decode(parts[3]) }.getOrNull() ?: return null
            if (!MessageDigest.isEqual(actualSig, givenSig)) return null
            val exp = parts[1].toLongOrNull() ?: return null
            if (System.currentTimeMillis() > exp) return null
            val ver = parts[2].toIntOrNull() ?: return null
            val uname = runCatching { String(b64Dec.decode(parts[0]), Charsets.UTF_8) }.getOrNull() ?: return null
            val rec = store.userGetByUsername(uname) ?: return null
            if (ver != rec.tokenVersion) return null
            return AuthUser(rec.id, rec.username, rec.role)
        }
        return null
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

    private fun hmac(data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ensureSecret(), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean =
        MessageDigest.isEqual(sha256(a), sha256(b))

    private fun isRateLimited(key: String): Boolean {
        val now = System.currentTimeMillis()
        val bucket = attempts[key] ?: return false
        if (now > bucket.resetAt) {
            attempts.remove(key)
            return false
        }
        return bucket.count >= MAX_ATTEMPTS
    }

    private fun recordFailure(key: String) {
        val now = System.currentTimeMillis()
        attempts.compute(key) { _, prev ->
            if (prev == null || now > prev.resetAt) AttemptBucket(1, now + WINDOW_MS)
            else prev.apply { count++ }
        }
    }
}
