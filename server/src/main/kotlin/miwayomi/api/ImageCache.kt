package miwayomi.api

import miwayomi.di.ConfigHolder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object ImageCache {

    private const val MAX_CACHE_BYTES: Long = 250L * 1024L * 1024L
    private const val TARGET_CACHE_BYTES: Long = 200L * 1024L * 1024L

    private val dir: File by lazy { File(ConfigHolder.config.dataDir, "cache/images") }
    private val pruneQueued = AtomicBoolean(false)
    private val pruneExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "miwayomi-img-prune").apply { isDaemon = true }
    }

    fun cachedFile(url: String, headers: String): File? {
        val f = File(dir, key(url, headers))
        if (!f.isFile || f.length() <= 0L) return null
        runCatching { f.setLastModified(System.currentTimeMillis()) }
        return f
    }

    fun cacheImage(url: String, headers: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, key(url, headers))
            val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(bytes)
            runCatching {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }.getOrElse {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            schedulePruneIfNeeded()
        }
    }

    private fun schedulePruneIfNeeded() {
        if (!pruneQueued.compareAndSet(false, true)) return
        pruneExecutor.execute {
            try {
                pruneCache()
            } finally {
                pruneQueued.set(false)
            }
        }
    }

    private fun pruneCache() {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = 0L
        for (f in files) {
            if (f.name.endsWith(".tmp")) {
                if (System.currentTimeMillis() - f.lastModified() > 60_000L) f.delete()
                continue
            }
            total += f.length()
        }
        if (total <= MAX_CACHE_BYTES) return
        val sorted = files.filter { !it.name.endsWith(".tmp") }.sortedBy { it.lastModified() }
        for (f in sorted) {
            if (total <= TARGET_CACHE_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun key(url: String, headers: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest("$url|$headers".toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
