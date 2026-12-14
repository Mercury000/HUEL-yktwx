package com.mercury.yktwx.data

import com.mercury.yktwx.platform.monotonicMillis

/** Successful reads share a short reuse window; disk snapshots still require a live read. */
internal object ReadCachePolicy {
    const val WindowMillis = 60_000L
    fun now(): Long = monotonicMillis()
    fun isFresh(readAt: Long, now: Long = now()): Boolean =
        readAt > 0 && now - readAt in 0 until WindowMillis
}

/** Bounded memory snapshots retain stale content for display without extending its freshness. */
internal class RecentReadCache<K, V>(private val limit: Int = 8) {
    data class Snapshot<V>(val value: V, val readAt: Long)
    private val entries = LinkedHashMap<K, Snapshot<V>>()
    operator fun get(key: K): Snapshot<V>? = entries.remove(key)?.also { entries[key] = it }
    fun put(key: K, value: V, readAt: Long) {
        entries.remove(key)
        entries[key] = Snapshot(value, readAt)
        while (entries.size > limit) entries.remove(entries.keys.first())
    }
    fun invalidate() {
        for (entry in entries.entries) {
            entry.setValue(entry.value.copy(readAt = 0))
        }
    }
    fun invalidate(key: K) { get(key)?.let { entries[key] = it.copy(readAt = 0) } }
    fun remove(key: K) { entries.remove(key) }
    fun clear() { entries.clear() }
}
