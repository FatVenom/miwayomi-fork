package android.compat

/**
 * Holds the active user scope key (e.g. `"u1"`) for the current thread so
 * extension SharedPreferences resolve dynamically per user even when extensions
 * cache the [android.content.SharedPreferences] handle lazily.
 */
object UserContextHolder {
    private val current = ThreadLocal<String?>()

    fun get(): String? = current.get()

    fun set(userKey: String?) {
        if (userKey == null) current.remove() else current.set(userKey)
    }
}
