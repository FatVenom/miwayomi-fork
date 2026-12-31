package miwayomi.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import miwayomi.auth.AuthManager
import miwayomi.auth.AuthUser
import miwayomi.auth.UserCoroutineContext

val AUTH_USER_KEY = AttributeKey<AuthUser>("miwayomi.authUser")

fun ApplicationCall.currentAuthUser(): AuthUser =
    attributes.getOrNull(AUTH_USER_KEY) ?: AuthUser(1L, "admin", "admin")

fun ApplicationCall.currentUserId(): Long = currentAuthUser().id

@Serializable
data class AuthStatusDto(
    val enabled: Boolean,
    val configured: Boolean,
    val authenticated: Boolean,
    val username: String? = null,
    val userId: Long? = null,
    val role: String? = null,
    val allowSignup: Boolean = false,
    val lockedByEnv: Boolean = false,
)

@Serializable
data class AuthLoginReqDto(
    val username: String = "",
    val password: String = "",
    val rememberMe: Boolean = true,
)

@Serializable
data class AuthPasswordReqDto(
    val currentPassword: String = "",
    val newPassword: String = "",
)

@Serializable
data class AuthSettingsReqDto(
    val allowSignup: Boolean = false,
)

@Serializable
data class AuthResultDto(
    val ok: Boolean,
    val error: String? = null,
    val username: String? = null,
    val userId: Long? = null,
    val role: String? = null,
)

@Serializable
data class UserSummaryDto(
    val id: Long,
    val username: String,
    val role: String,
    val createdAt: Long,
    val isSelf: Boolean = false,
)

@Serializable
data class AdminCreateUserReqDto(
    val username: String = "",
    val password: String = "",
    val role: String = "user",
)

@Serializable
data class AdminResetPasswordReqDto(
    val newPassword: String = "",
)

@Serializable
data class AdminUpdateRoleReqDto(
    val role: String = "user",
)

@Serializable
data class UsersListDto(
    val users: List<UserSummaryDto>,
    val allowSignup: Boolean,
)

@Serializable
data class UserActionResultDto(
    val ok: Boolean,
    val error: String? = null,
    val user: UserSummaryDto? = null,
)

private fun isPublicAuthPath(path: String): Boolean =
    path == "/" ||
        path == "/login.html" ||
        path == "/logov1.png" ||
        path == "/style.css" ||
        path.startsWith("/lang/") ||
        path == "/api/v1/health" ||
        path == "/api/v1/auth/status" ||
        path == "/api/v1/auth/login" ||
        path == "/api/v1/auth/setup" ||
        path == "/api/v1/auth/register" ||
        path == "/api/v1/auth/logout"

fun Application.installAuthGuard(auth: AuthManager) {
    intercept(ApplicationCallPipeline.Plugins) {
        val path = call.request.path()
        val user = auth.authenticate(call)
        if (user != null) {
            call.attributes.put(AUTH_USER_KEY, user)
        }
        if (!auth.isEnabled || isPublicAuthPath(path)) {
            if (user != null) {
                withContext(UserCoroutineContext("u${user.id}")) {
                    proceed()
                }
            } else {
                proceed()
            }
            return@intercept
        }
        if (user == null) {
            if (path.startsWith("/api/")) {
                call.respond(HttpStatusCode.Unauthorized, ErrorDto("authentication required"))
            } else {
                call.respondRedirect("/login.html")
            }
            finish()
            return@intercept
        }
        withContext(UserCoroutineContext("u${user.id}")) {
            proceed()
        }
    }
}

private fun ApplicationCall.clientIp(): String =
    request.headers["X-Forwarded-For"]?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
        ?: request.origin.remoteAddress

private suspend fun ApplicationCall.requireAdmin(auth: AuthManager): AuthUser? {
    val user = auth.authenticate(this)
    if (user == null) {
        respond(HttpStatusCode.Unauthorized, UserActionResultDto(false, "authentication required"))
        return null
    }
    if (user.role != "admin") {
        respond(HttpStatusCode.Forbidden, UserActionResultDto(false, "admin access required"))
        return null
    }
    return user
}

fun Application.registerAuthApi(auth: AuthManager) {
    routing {
        get("/api/v1/auth/status") {
            val user = auth.authenticate(call)
            call.respond(
                AuthStatusDto(
                    enabled = auth.isEnabled,
                    configured = auth.isConfigured,
                    authenticated = user != null,
                    username = user?.username,
                    userId = user?.id,
                    role = user?.role,
                    allowSignup = auth.allowSignup(),
                    lockedByEnv = auth.isLockedByEnv,
                ),
            )
        }

        post("/api/v1/auth/setup") {
            if (!auth.isEnabled) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "authentication is disabled"))
            }
            val req = runCatching { call.receive<AuthLoginReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            val (err, created) = auth.setup(req.username, req.password)
            if (err != null || created == null) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, err ?: "setup failed"))
            }
            auth.issueSessionCookie(call, created, req.rememberMe)
            call.respond(AuthResultDto(true, username = created.username, userId = created.id, role = created.role))
        }

        post("/api/v1/auth/register") {
            if (!auth.isEnabled) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "authentication is disabled"))
            }
            if (!auth.isConfigured) {
                return@post call.respond(HttpStatusCode.PreconditionFailed, AuthResultDto(false, "admin account must be created first"))
            }
            if (!auth.allowSignup()) {
                return@post call.respond(HttpStatusCode.Forbidden, AuthResultDto(false, "public sign-ups are disabled"))
            }
            val ip = call.clientIp()
            if (auth.isSignupRateLimited(ip)) {
                return@post call.respond(HttpStatusCode.TooManyRequests, AuthResultDto(false, "too many attempts, wait a few minutes"))
            }
            val req = runCatching { call.receive<AuthLoginReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            auth.recordSignupAttempt(ip)
            val (err, created) = auth.createUser(req.username, req.password, role = "user")
            if (err != null || created == null) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, err ?: "registration failed"))
            }
            val authUser = AuthUser(created.id, created.username, created.role)
            auth.issueSessionCookie(call, authUser, req.rememberMe)
            call.respond(AuthResultDto(true, username = authUser.username, userId = authUser.id, role = authUser.role))
        }

        post("/api/v1/auth/login") {
            if (!auth.isEnabled) {
                val u = call.currentAuthUser()
                return@post call.respond(AuthResultDto(true, username = u.username, userId = u.id, role = u.role))
            }
            val req = runCatching { call.receive<AuthLoginReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            val ip = call.clientIp()
            val outcome = auth.login(req.username, req.password, ip)
            when (outcome.result) {
                AuthManager.LoginResult.OK -> {
                    val user = outcome.user!!
                    auth.issueSessionCookie(call, user, req.rememberMe)
                    call.respond(AuthResultDto(true, username = user.username, userId = user.id, role = user.role))
                }
                AuthManager.LoginResult.NOT_CONFIGURED -> {
                    call.respond(HttpStatusCode.PreconditionFailed, AuthResultDto(false, "account not configured yet"))
                }
                AuthManager.LoginResult.RATE_LIMITED -> {
                    call.respond(HttpStatusCode.TooManyRequests, AuthResultDto(false, "too many failed attempts, wait a few minutes"))
                }
                AuthManager.LoginResult.INVALID -> {
                    call.respond(HttpStatusCode.Unauthorized, AuthResultDto(false, "invalid username or password"))
                }
            }
        }

        post("/api/v1/auth/logout") {
            auth.clearSessionCookie(call)
            call.respond(AuthResultDto(true))
        }

        post("/api/v1/auth/password") {
            val user = auth.authenticate(call)
                ?: return@post call.respond(HttpStatusCode.Unauthorized, AuthResultDto(false, "authentication required"))
            val req = runCatching { call.receive<AuthPasswordReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            val err = auth.changeOwnPassword(user.id, req.currentPassword, req.newPassword)
            if (err != null) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, err))
            }
            auth.issueSessionCookie(call, user, rememberMe = true)
            call.respond(AuthResultDto(true, username = user.username, userId = user.id, role = user.role))
        }

        post("/api/v1/auth/settings") {
            call.requireAdmin(auth) ?: return@post
            val req = runCatching { call.receive<AuthSettingsReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            auth.setAllowSignup(req.allowSignup)
            call.respond(AuthResultDto(true))
        }

        get("/api/v1/users") {
            val admin = call.requireAdmin(auth) ?: return@get
            val list = auth.listUsers().map {
                UserSummaryDto(
                    id = it.id,
                    username = it.username,
                    role = it.role,
                    createdAt = it.createdAt,
                    isSelf = it.id == admin.id,
                )
            }
            call.respond(UsersListDto(users = list, allowSignup = auth.allowSignup()))
        }

        post("/api/v1/users") {
            val admin = call.requireAdmin(auth) ?: return@post
            val req = runCatching { call.receive<AdminCreateUserReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid body"))
            val (err, created) = auth.createUser(req.username, req.password, req.role)
            if (err != null || created == null) {
                return@post call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, err ?: "failed"))
            }
            call.respond(
                UserActionResultDto(
                    ok = true,
                    user = UserSummaryDto(created.id, created.username, created.role, created.createdAt, isSelf = created.id == admin.id),
                ),
            )
        }

        put("/api/v1/users/{id}/password") {
            call.requireAdmin(auth) ?: return@put
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid id"))
            val req = runCatching { call.receive<AdminResetPasswordReqDto>() }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid body"))
            val err = auth.adminResetPassword(id, req.newPassword)
            if (err != null) {
                return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, err))
            }
            call.respond(UserActionResultDto(ok = true))
        }

        put("/api/v1/users/{id}/role") {
            val admin = call.requireAdmin(auth) ?: return@put
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid id"))
            val req = runCatching { call.receive<AdminUpdateRoleReqDto>() }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid body"))
            val err = auth.adminUpdateRole(admin.id, id, req.role)
            if (err != null) {
                return@put call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, err))
            }
            call.respond(UserActionResultDto(ok = true))
        }

        delete("/api/v1/users/{id}") {
            val admin = call.requireAdmin(auth) ?: return@delete
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, "invalid id"))
            val err = auth.adminDeleteUser(admin.id, id)
            if (err != null) {
                return@delete call.respond(HttpStatusCode.BadRequest, UserActionResultDto(false, err))
            }
            call.respond(UserActionResultDto(ok = true))
        }
    }
}
