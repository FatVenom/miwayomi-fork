package com.miwayomi.app.di

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.miwayomi.app.data.network.MiwayomiApi
import com.miwayomi.app.data.network.PersistentCookieJar
import com.miwayomi.app.data.storage.SessionStore
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val sessionStore = SessionStore(context.applicationContext)
    val cookieJar = PersistentCookieJar(sessionStore)

    private val dispatcher = Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 16
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .dispatcher(dispatcher)
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val api = MiwayomiApi(okHttpClient, cookieJar)

    val imageLoader: ImageLoader = ImageLoader.Builder(context.applicationContext)
        .okHttpClient(okHttpClient)
        .respectCacheHeaders(false)
        .memoryCache {
            MemoryCache.Builder(context.applicationContext)
                .maxSizePercent(0.28)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("coil_cache"))
                .maxSizeBytes(320L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .build()
}
