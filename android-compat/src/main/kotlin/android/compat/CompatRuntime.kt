package android.compat

import android.content.SharedPreferences
import android.content.res.CompatSharedPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private class UserScopedSharedPreferences(
    private val name: String,
) : SharedPreferences {
    private fun target(): CompatSharedPreferences = CompatRuntime.resolveSharedPreferences(name)

    override fun getString(key: String, defValue: String?): String? = target().getString(key, defValue)
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = target().getStringSet(key, defValues)
    override fun getInt(key: String, defValue: Int): Int = target().getInt(key, defValue)
    override fun getLong(key: String, defValue: Long): Long = target().getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float): Float = target().getFloat(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean): Boolean = target().getBoolean(key, defValue)
    override fun contains(key: String): Boolean = target().contains(key)
    override fun edit(): SharedPreferences.Editor = target().edit()
    override fun all(): Map<String, *> = target().all()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        target().registerOnSharedPreferenceChangeListener(listener)
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        target().unregisterOnSharedPreferenceChangeListener(listener)
}

object CompatRuntime {

    @Volatile
    var baseDir: File = File("data")

    val filesDir: File get() = baseDir
    val cacheDir: File get() = File(baseDir, "cache")

    @Volatile
    var packageName: String = "eu.kanade.tachiyomi"

    @Volatile
    var versionCode: Int = 1

    @Volatile
    var versionName: String = "1.0"

    val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager()

    private val prefs = ConcurrentHashMap<String, CompatSharedPreferences>()
    private val scopedProxies = ConcurrentHashMap<String, UserScopedSharedPreferences>()

    fun getSharedPreferences(name: String): SharedPreferences =
        scopedProxies.getOrPut(name) { UserScopedSharedPreferences(name) }

    fun resolveSharedPreferences(name: String): CompatSharedPreferences {
        val userKey = UserContextHolder.get()?.takeIf { it.isNotBlank() }
        val cacheKey = if (userKey != null) "$userKey/$name" else "global/$name"
        val dir = if (userKey != null) File(baseDir, "prefs/users/$userKey") else File(baseDir, "prefs")
        return prefs.getOrPut(cacheKey) {
            CompatSharedPreferences(dir, name)
        }
    }

    /**
     * One-time migration when upgrading from single-user: copies existing root
     * `prefs/source_*.properties` files into the initial admin user's directory.
     */
    fun migrateLegacySourcePrefsToUser(userKey: String) {
        val globalDir = File(baseDir, "prefs")
        val userDir = File(globalDir, "users/$userKey")
        if (userDir.exists()) return
        val files = globalDir.listFiles { f -> f.isFile && f.name.endsWith(".properties") }.orEmpty()
        if (files.isEmpty()) return
        userDir.mkdirs()
        for (f in files) {
            val dest = File(userDir, f.name)
            if (!dest.exists()) {
                runCatching { f.copyTo(dest) }
            }
        }
    }

    fun deleteUserPrefs(userKey: String) {
        val prefix = "$userKey/"
        prefs.keys.filter { it.startsWith(prefix) }.forEach { prefs.remove(it) }
        File(baseDir, "prefs/users/$userKey").deleteRecursively()
    }

    fun setup(dataDir: File, pkg: String = "eu.kanade.tachiyomi") {
        baseDir = dataDir
        packageName = pkg
        dataDir.mkdirs()
        File(dataDir, "prefs").mkdirs()
        File(dataDir, "cache").mkdirs()
    }
}
