package com.mercury.yktwx.data

import android.content.Intent
import android.net.Uri
import com.mercury.yktwx.platform.PlatformContext

internal actual fun isAvatarSource(uri: String): Boolean = Uri.parse(uri).scheme == "content"

actual class AvatarDecoder actual constructor(private val context: PlatformContext) {
    actual fun readBytes(uri: String): ByteArray {
        require(isAvatarSource(uri))
        val limit = 20 * 1024 * 1024
        val bytes = requireNotNull(context.androidContext.contentResolver.openInputStream(Uri.parse(uri))).use {
            it.readNBytes(limit + 1)
        }
        require(bytes.size <= limit)
        return bytes
    }

    actual fun retain(uri: String) {
        runCatching {
            context.androidContext.contentResolver.takePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    actual fun release(uri: String) {
        runCatching {
            context.androidContext.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }
}
