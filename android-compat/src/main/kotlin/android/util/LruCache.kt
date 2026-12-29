package android.util

/**
 * Pure-JVM implementation of [android.util.LruCache] matching Android SDK behavior.
 */
open class LruCache<K, V>(maxSize: Int) {

    private val map: LinkedHashMap<K, V>
    private var currentSize: Int = 0
    private var maxCacheSize: Int

    private var putCount: Int = 0
    private var createCount: Int = 0
    private var evictionCount: Int = 0
    private var hitCount: Int = 0
    private var missCount: Int = 0

    init {
        if (maxSize <= 0) {
            throw IllegalArgumentException("maxSize <= 0")
        }
        maxCacheSize = maxSize
        map = LinkedHashMap(0, 0.75f, true)
    }

    open fun resize(maxSize: Int) {
        if (maxSize <= 0) {
            throw IllegalArgumentException("maxSize <= 0")
        }
        synchronized(this) {
            maxCacheSize = maxSize
        }
        trimToSize(maxSize)
    }

    fun get(key: K): V? {
        if (key == null) {
            throw NullPointerException("key == null")
        }

        var mapValue: V?
        synchronized(this) {
            mapValue = map[key]
            if (mapValue != null) {
                hitCount++
                return mapValue
            }
            missCount++
        }

        val createdValue = create(key) ?: return null

        synchronized(this) {
            createCount++
            mapValue = map.put(key, createdValue)
            if (mapValue != null) {
                // Undo our put when create() raced with another put()
                map.put(key, mapValue!!)
            } else {
                currentSize += safeSizeOf(key, createdValue)
            }
        }

        return if (mapValue != null) {
            entryRemoved(false, key, createdValue, mapValue)
            mapValue
        } else {
            trimToSize(maxCacheSize)
            createdValue
        }
    }

    fun put(key: K, value: V): V? {
        if (key == null || value == null) {
            throw NullPointerException("key == null || value == null")
        }

        val previous: V?
        synchronized(this) {
            putCount++
            currentSize += safeSizeOf(key, value)
            previous = map.put(key, value)
            if (previous != null) {
                currentSize -= safeSizeOf(key, previous)
            }
        }

        if (previous != null) {
            entryRemoved(false, key, previous, value)
        }

        trimToSize(maxCacheSize)
        return previous
    }

    open fun trimToSize(maxSize: Int) {
        while (true) {
            var key: K
            var value: V
            synchronized(this) {
                if (currentSize < 0 || (map.isEmpty() && currentSize != 0)) {
                    throw IllegalStateException("${javaClass.name}.sizeOf() is reporting inconsistent results!")
                }
                if (currentSize <= maxSize || map.isEmpty()) {
                    return
                }
                val toEvict = map.entries.iterator().next()
                key = toEvict.key
                value = toEvict.value
                map.remove(key)
                currentSize -= safeSizeOf(key, value)
                evictionCount++
            }
            entryRemoved(true, key, value, null)
        }
    }

    fun remove(key: K): V? {
        if (key == null) {
            throw NullPointerException("key == null")
        }

        val previous: V?
        synchronized(this) {
            previous = map.remove(key)
            if (previous != null) {
                currentSize -= safeSizeOf(key, previous)
            }
        }

        if (previous != null) {
            entryRemoved(false, key, previous, null)
        }
        return previous
    }

    protected open fun entryRemoved(evicted: Boolean, key: K, oldValue: V, newValue: V?) {}

    protected open fun create(key: K): V? = null

    private fun safeSizeOf(key: K, value: V): Int {
        val result = sizeOf(key, value)
        if (result < 0) {
            throw IllegalStateException("Negative size: $key=$value")
        }
        return result
    }

    protected open fun sizeOf(key: K, value: V): Int = 1

    fun evictAll() {
        trimToSize(-1)
    }

    @Synchronized
    fun size(): Int = currentSize

    @Synchronized
    fun maxSize(): Int = maxCacheSize

    @Synchronized
    fun hitCount(): Int = hitCount

    @Synchronized
    fun missCount(): Int = missCount

    @Synchronized
    fun createCount(): Int = createCount

    @Synchronized
    fun putCount(): Int = putCount

    @Synchronized
    fun evictionCount(): Int = evictionCount

    @Synchronized
    fun snapshot(): MutableMap<K, V> = LinkedHashMap(map)

    @Synchronized
    override fun toString(): String {
        val accesses = hitCount + missCount
        val hitPercent = if (accesses != 0) 100 * hitCount / accesses else 0
        return "LruCache[maxSize=$maxCacheSize,hits=$hitCount,misses=$missCount,hitRate=$hitPercent%]"
    }
}
