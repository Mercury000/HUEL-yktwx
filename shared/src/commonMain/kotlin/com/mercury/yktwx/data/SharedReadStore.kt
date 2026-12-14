package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformLock
import com.mercury.yktwx.platform.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Account-scoped successful values and single-flight reads; a page never owns another page's job. */
internal class SharedReadStore(scope: CoroutineScope) {
    private val lock = PlatformLock()
    private val scope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    data class Snapshot<T>(val value: T?, val readAt: Long, val pending: Boolean, val error: Throwable?) {
        fun fresh(now: Long = ReadCachePolicy.now()) = !pending && error == null && ReadCachePolicy.isFresh(readAt, now)
    }
    private class Flight(val job: Deferred<Any>, val valueRevision: Long, var readers: Int = 0)
    private class Entry(var stamp: Long) {
        var value: Any? = null
        var valueRevision = 0L
        var baseline: Any? = null
        var readAt = 0L
        var pending = stamp != 0L
        var error: Throwable? = null
        var flight: Flight? = null
    }
    private var identity: AccountIdentity? = null
    private val entries = LinkedHashMap<String, Entry>()
    private val mutableRevision = MutableStateFlow(0L)
    val revision = mutableRevision.asStateFlow()

    fun reset(owner: AccountIdentity?) = lock.withLock {
        if (owner == identity) return@withLock
        entries.values.forEach { it.flight?.job?.cancel() }
        entries.clear()
        identity = owner
        mutableRevision.value++
    }

    private fun accessEntry(key: String): Entry? = entries.remove(key)?.also { entries[key] = it }

    private fun entry(key: String, stamp: Long): Entry {
        val entry = accessEntry(key) ?: Entry(stamp).also { entries[key] = it }
        return entry.also {
            if (it.stamp != stamp) {
                it.flight?.job?.cancel()
                it.flight = null
                it.stamp = stamp
                it.baseline = it.value
                it.pending = stamp != 0L
                it.readAt = 0L
            }
            // Never evict a request still observed by a page.
            if (entries.size > 64) entries.entries.firstOrNull { item -> item.key != key && item.value.flight == null }
                ?.let { item -> entries.remove(item.key) }
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> snapshot(owner: AccountIdentity?, key: String, stamp: Long): Snapshot<T> = lock.withLock {
        if (owner == null || owner != identity) return@withLock Snapshot(null, 0, false, null)
        val entry = entry(key, stamp)
        Snapshot(entry.value as T?, entry.readAt, entry.pending || entry.error != null && entry.stamp != 0L, entry.error)
    }

    /** A server-confirmed result from another endpoint supersedes an older concurrent read. */
    fun <T : Any> put(owner: AccountIdentity?, key: String, stamp: Long, value: T, readAt: Long) = lock.withLock {
        if (owner == null || owner != identity) return@withLock
        val entry = entry(key, stamp)
        entry.value = value
        entry.valueRevision++
        entry.readAt = readAt
        entry.pending = false
        entry.error = null
        mutableRevision.value++
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> read(owner: AccountIdentity, key: String, stamp: Long, force: Boolean,
        now: () -> Long = ReadCachePolicy::now, currentStamp: () -> Long = { stamp }, waitForChange: Boolean = true, load: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        var cachedValue: T? = null
        val flight: Flight? = lock.withLock {
            if (identity != owner) throw CancellationException("Account changed")
            val entry = entry(key, stamp)
            if (!force && !entry.pending && entry.error == null && ReadCachePolicy.isFresh(entry.readAt, now())) {
                entry.value?.let {
                    cachedValue = it as T
                    return@withLock null
                }
            }
            val created = entry.flight ?: Flight(scope.async(start = CoroutineStart.LAZY) { load() }, entry.valueRevision).also { entry.flight = it }
            created.readers++
            created
        }
        if (flight == null) return cachedValue!!
        try {
            val value = flight.job.await() as T
            if (currentStamp() != stamp) throw CancellationException("Resource invalidated")
            val superseded: T? = lock.withLock {
                val entry = accessEntry(key)
                if (identity == owner && entry?.flight === flight && entry.stamp == stamp) {
                    if (entry.valueRevision != flight.valueRevision && entry.value != null) return@withLock entry.value as T
                    if (!waitForChange) entry.pending = false
                    if (entry.pending) {
                        if (entry.baseline != null && entry.baseline != value) entry.pending = false
                        else if (entry.baseline == null) entry.baseline = value
                    }
                    entry.value = value
                    entry.error = null
                    entry.readAt = if (entry.pending) 0L else now()
                    mutableRevision.value++
                }
                null
            }
            if (superseded != null) return superseded
            return value
        } catch (e: Exception) {
            if (e !is CancellationException) lock.withLock {
                accessEntry(key)?.takeIf { identity == owner && it.flight === flight && it.stamp == stamp }?.let {
                    it.error = e; it.readAt = 0L; mutableRevision.value++
                }
            }
            throw e
        } finally {
            lock.withLock {
                flight.readers--
                if (flight.readers == 0) {
                    accessEntry(key)?.takeIf { it.flight === flight }?.flight = null
                    if (!flight.job.isCompleted) flight.job.cancel()
                }
            }
        }
    }
}
