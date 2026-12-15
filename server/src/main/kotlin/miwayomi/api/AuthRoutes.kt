package miwayomi.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import miwayomi.auth.AuthManager

@Serializable
data class AuthStatusDto(
    val enabled: Boolean,
    val configured: Boolean,
    val authenticated: Boolean,
    val username: String? = null,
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
data class AuthResultDto(
    val ok: Boolean,
    val error: String? = null,
    val username: String? = null,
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
        path == "/api/v1/auth/logout"

fun Application.installAuthGuard(auth: AuthManager) {
    intercept(ApplicationCallPipeline.Plugins) {
        if (!auth.isEnabled) return@intercept
        val path = call.request.path()
        if (isPublicAuthPath(path)) return@intercept
        if (auth.isAuthenticated(call)) return@intercept

        if (path.startsWith("/api/")) {
            call.respond(HttpStatusCode.Unauthorized, ErrorDto("authentication required"))
        } else {
            call.respondRedirect("/login.html")
        }
        finish()
    }
}

fun Application.registerAuthApi(auth: AuthManager) {
    routing {
        get("/api/v1/auth/status") {
            val authed = auth.isAuthenticated(call)
            call.respond(
                AuthStatusDto(
                    enabled = auth.isEnabled,
                    configured = auth.isConfigured,
                    authenticated = authed,
                    username = if (authed) auth.sessionUsername(call) else null,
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
            val err = auth.setup(req.username, req.password)
            if (err != null) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, err))
            }
            val user = auth.configuredUsername() ?: req.username.trim()
            auth.issueSessionCookie(call, user, req.rememberMe)
            call.respond(AuthResultDto(true, username = user))
        }

        post("/api/v1/auth/login") {
            if (!auth.isEnabled) {
                return@post call.respond(AuthResultDto(true))
            }
            val req = runCatching { call.receive<AuthLoginReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            val ip = call.request.headers["X-Forwarded-For"]?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
                ?: call.request.origin.remoteAddress
            when (auth.login(req.username, req.password, ip)) {
                AuthManager.LoginResult.OK -> {
                    val user = auth.configuredUsername() ?: req.username.trim()
                    auth.issueSessionCookie(call, user, req.rememberMe)
                    call.respond(AuthResultDto(true, username = user))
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
            if (!auth.isAuthenticated(call)) {
                return@post call.respond(HttpStatusCode.Unauthorized, AuthResultDto(false, "authentication required"))
            }
            val req = runCatching { call.receive<AuthPasswordReqDto>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, "invalid body"))
            val err = auth.changePassword(req.currentPassword, req.newPassword)
            if (err != null) {
                return@post call.respond(HttpStatusCode.BadRequest, AuthResultDto(false, err))
            }
            val user = auth.configuredUsername() ?: "admin"
            auth.issueSessionCookie(call, user, rememberMe = true)
            call.respond(AuthResultDto(true, username = user))
        }
    }
}
