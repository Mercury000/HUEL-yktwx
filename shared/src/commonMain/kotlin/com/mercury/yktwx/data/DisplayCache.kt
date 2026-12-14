package com.mercury.yktwx.data

import com.mercury.yktwx.platform.AppDirectories
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.PlatformLock
import com.mercury.yktwx.platform.createAppDirectories
import com.mercury.yktwx.platform.createDisplayCipher
import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.platform.deleteQuietly
import com.mercury.yktwx.platform.sha256Hex
import com.mercury.yktwx.platform.withLock
import com.mercury.yktwx.platform.writeBytesAtomic
import kotlinx.serialization.json.JsonObject
import okio.Path

internal interface DisplayCodec<T> {
    fun encode(value: T): JsonObject
    fun decode(json: JsonObject): T
}

/** Disposable, bounded display snapshots. Never stores credentials, codes or payment authority. */
class DisplayCache internal constructor(
    private val dirs: AppDirectories,
    private val seal: (ByteArray, ByteArray) -> ByteArray,
    private val open: (ByteArray, ByteArray) -> ByteArray,
    private val limitBytes: Long = 5 * 1024 * 1024,
    private val clock: () -> Long = ::currentTimeMillis,
) {
    internal constructor(context: PlatformContext) : this(
        createAppDirectories(context),
        createDisplayCipher().let { cipher -> cipher::seal },
        createDisplayCipher().let { cipher -> cipher::open },
    )

    private val lock = PlatformLock()
    private val directory: Path get() = dirs.cacheDir / "display-v2"
    private fun file(owner: String, key: String): Path = directory / "${sha256Hex(owner)}-${sha256Hex(key)}.cache"

    internal fun <T> read(owner: String, key: String, codec: DisplayCodec<T>): T? = lock.withLock {
        val target = file(owner, key)
        return@withLock try {
            val metadata = dirs.fileSystem.metadataOrNull(target) ?: return@withLock null
            if (!metadata.isRegularFile) return@withLock null
            require((metadata.size ?: 0L) <= limitBytes)
            val bytes = dirs.fileSystem.read(target) { readByteArray() }
            require(bytes.size <= limitBytes)
            val plain = open(bytes, target.name.encodeToByteArray()).decodeToString()
            val json = parseObject(plain)
            require(json.intValue("version") == 2 && json.longValue("successAt") > 0)
            codec.decode(json.objectValue("value")).also { dirs.touch(target, clock()) }
        } catch (_: Exception) {
            dirs.deleteQuietly(target)
            null
        }
    }

    internal fun <T> write(owner: String, key: String, value: T, codec: DisplayCodec<T>) = lock.withLock {
        if (owner.isBlank()) return@withLock
        try {
            val target = file(owner, key)
            val json = jsonObjectOf("version" to 2, "successAt" to clock(), "value" to codec.encode(value))
            val encrypted = seal(json.toString().encodeToByteArray(), target.name.encodeToByteArray())
            if (encrypted.size > minOf(limitBytes / 2, 512 * 1024)) return@withLock
            dirs.fileSystem.createDirectories(directory)
            val existing = runCatching { dirs.fileSystem.list(directory) }.getOrDefault(emptyList())
            var size = existing.sumOf { runCatching { dirs.fileSystem.metadata(it).size ?: 0L }.getOrDefault(0L) }
            existing.filter { it != target }
                .sortedBy { runCatching { dirs.fileSystem.metadata(it).lastModifiedAtMillis ?: 0L }.getOrDefault(0L) }
                .forEach { entry ->
                    if (size + encrypted.size > limitBytes) {
                        val entrySize = runCatching { dirs.fileSystem.metadata(entry).size ?: 0L }.getOrDefault(0L)
                        if (runCatching { dirs.fileSystem.delete(entry, mustExist = true) }.isSuccess) size -= entrySize
                    }
                }
            if (size + encrypted.size > limitBytes) return@withLock
            dirs.writeBytesAtomic(target, encrypted)
        } catch (_: Exception) {
            // Cache failures never fail a successful network read.
        }
    }

    internal fun clear(owner: String) = lock.withLock {
        val prefix = sha256Hex(owner) + "-"
        runCatching { dirs.fileSystem.list(directory) }.getOrDefault(emptyList())
            .filter { it.name.startsWith(prefix) }
            .forEach { dirs.deleteQuietly(it) }
    }

    internal fun remove(owner: String, key: String) = lock.withLock {
        dirs.deleteQuietly(file(owner, key))
    }
}
