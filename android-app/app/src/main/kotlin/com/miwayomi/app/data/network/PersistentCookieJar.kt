package com.miwayomi.app.data.network

import com.miwayomi.app.data.storage.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

class PersistentCookieJar(
    private val sessionStore: SessionStore,
) : CookieJar {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cookiesByHost = ConcurrentHashMap<String, MutableList<Cookie>>()

    @Volatile
    private var loadedHost: String = ""

    @Volatile
    private var loadedSessionValue: String = ""

    fun hydrate(host: String, value: String) {
        loadedHost = host
        loadedSessionValue = value
        if (host.isNotBlank() && value.isNotBlank()) {
            val cookie = Cookie.Builder()
                .name(SESSION_COOKIE_NAME)
                .value(value)
                .domain(host)
                .path("/")
                .httpOnly()
                .build()
            cookiesByHost[host] = mutableListOf(cookie)
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val list = cookiesByHost.getOrPut(host) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { incoming ->
                list.removeAll { it.name == incoming.name && it.path == incoming.path }
                val isExpired = incoming.expiresAt <= System.currentTimeMillis() || incoming.value.isEmpty()
                if (!isExpired) {
                    list.add(incoming)
                }
                if (incoming.name == SESSION_COOKIE_NAME) {
                    if (isExpired) {
                        loadedHost = ""
                        loadedSessionValue = ""
                        scope.launch { sessionStore.clearSessionCookie() }
                    } else {
                        loadedHost = host
                        loadedSessionValue = incoming.value
                        scope.launch { sessionStore.saveSessionCookie(host, incoming.value) }
                    }
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host
        val now = System.currentTimeMillis()
        val list = cookiesByHost[host]
        val result = mutableListOf<Cookie>()
        if (list != null) {
            synchronized(list) {
                list.removeAll { it.expiresAt <= now && it.persistent }
                result.addAll(list.filter { it.matches(url) })
            }
        }
        if (result.none { it.name == SESSION_COOKIE_NAME } &&
            loadedHost.equals(host, ignoreCase = true) &&
            loadedSessionValue.isNotBlank()
        ) {
            result.add(
                Cookie.Builder()
                    .name(SESSION_COOKIE_NAME)
                    .value(loadedSessionValue)
                    .domain(host)
                    .path("/")
                    .httpOnly()
                    .build(),
            )
        }
        return result
    }

    fun clear() {
        cookiesByHost.clear()
        loadedHost = ""
        loadedSessionValue = ""
        scope.launch { sessionStore.clearSessionCookie() }
    }

    companion object {
        const val SESSION_COOKIE_NAME = "miwayomi_session"
    }
}
