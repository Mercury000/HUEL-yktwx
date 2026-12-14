package com.mercury.yktwx.platform

import androidx.compose.ui.graphics.ImageBitmap
import okio.FileSystem
import okio.Path

expect class PlatformContext
internal expect val PlatformContext.updatePackageName: String

interface SecureKeyValueStore {
    fun contains(key: String): Boolean
    fun readString(key: String): String?
    fun writeStrings(values: Map<String, String>): Boolean
    fun remove(key: String)
    fun clear()
}

expect fun createSecureKeyValueStore(
    context: PlatformContext,
    storageName: String,
    keyAlias: String,
): SecureKeyValueStore

interface AppDirectories {
    val filesDir: Path
    val cacheDir: Path
    val protectedDir: Path
    val fileSystem: FileSystem
    fun touch(path: Path, timestampMillis: Long = currentTimeMillis())
}

expect fun createAppDirectories(context: PlatformContext): AppDirectories
expect fun cleanupRetiredStorage(context: PlatformContext)

fun AppDirectories.readBytesOrNull(path: Path): ByteArray? = runCatching {
    if (!fileSystem.exists(path)) return null
    fileSystem.read(path) { readByteArray() }
}.getOrNull()

fun AppDirectories.writeBytesAtomic(path: Path, bytes: ByteArray, checkActive: () -> Unit = {}) {
    path.parent?.let { fileSystem.createDirectories(it) }
    val temp = path.parent?.resolve("${path.name}.${randomUuid()}.tmp")
        ?: Path.DIRECTORY_SEPARATOR.let { path }
    try {
        fileSystem.write(temp) { write(bytes) }
        platformSyncFile(temp)
        checkActive()
        fileSystem.atomicMove(temp, path)
    } finally {
        runCatching { fileSystem.delete(temp, mustExist = false) }
    }
}

fun AppDirectories.deleteQuietly(path: Path) {
    runCatching { fileSystem.delete(path, mustExist = false) }.getOrNull()
}

expect fun decodeImageBitmap(bytes: ByteArray, maxDimension: Int? = null): ImageBitmap?

internal expect fun canDecodeImage(bytes: ByteArray): Boolean

expect fun decodeSampledImageBitmap(bytes: ByteArray, width: Int, height: Int, crop: Boolean): ImageBitmap?

expect fun platformImageDimensions(bytes: ByteArray): Pair<Int, Int>?

expect fun platformSyncFile(path: Path)

expect fun platformReadAtomicBytes(path: Path, maxBytes: Int): ByteArray?

expect fun platformWriteAtomicBytes(path: Path, bytes: ByteArray, checkActive: () -> Unit)

expect fun platformDeleteAtomicFile(path: Path)

expect fun platformLog(tag: String, message: String, throwable: Throwable? = null)
