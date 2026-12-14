package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.createAppDirectories
import com.mercury.yktwx.platform.platformReadAtomicBytes
import okio.FileSystem
import okio.Path.Companion.toPath

internal actual fun isAvatarSource(uri: String): Boolean = uri.startsWith("file:///")

actual class AvatarDecoder actual constructor(private val context: PlatformContext) {
    private val directories = createAppDirectories(context)

    private fun pickedFile(uri: String): okio.Path {
        require(isAvatarSource(uri))
        val path = uri.removePrefix("file://").toPath()
        require(path.parent == directories.cacheDir && path.name.startsWith("picked_avatar_"))
        return path
    }

    actual fun readBytes(uri: String): ByteArray {
        val path = pickedFile(uri)
        val limit = 20 * 1024 * 1024
        val bytes = requireNotNull(platformReadAtomicBytes(path, limit)) { "无法读取头像" }
        require(bytes.size <= limit) { "头像文件过大" }
        return bytes
    }

    actual fun retain(uri: String) = Unit
    actual fun release(uri: String) {
        runCatching { FileSystem.SYSTEM.delete(pickedFile(uri), mustExist = false) }
    }
}
