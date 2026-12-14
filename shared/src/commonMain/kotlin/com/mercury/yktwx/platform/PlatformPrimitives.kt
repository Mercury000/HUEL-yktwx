package com.mercury.yktwx.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.mercury.yktwx.data.AvatarCrop

expect class PlatformLock() {
    fun lock()
    fun unlock()
}

inline fun <T> PlatformLock.withLock(block: () -> T): T {
    lock()
    return try {
        block()
    } finally {
        unlock()
    }
}

class SignatureVerificationException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface DisplayCipherBridge {
    fun seal(bytes: ByteArray, aad: ByteArray): ByteArray
    fun open(bytes: ByteArray, aad: ByteArray): ByteArray
}

expect fun createDisplayCipher(): DisplayCipherBridge

expect fun platformDefaultUserAgent(context: PlatformContext): String

expect fun decodeAvatarSourceImage(bytes: ByteArray): ImageBitmap?

expect fun encodeAvatarImage(image: ImageBitmap, crop: AvatarCrop, maxBytes: Int): ByteArray

expect fun validateStoredAvatarBytes(bytes: ByteArray, maxBytes: Int): Boolean

expect fun platformSdkLevel(): Int

expect fun platformStorageErrorDetail(error: Throwable): String?

expect fun platformClientIp(): String

expect fun platformPhoneBrand(): String?

expect fun platformIsPermissionFailure(error: Throwable): Boolean
