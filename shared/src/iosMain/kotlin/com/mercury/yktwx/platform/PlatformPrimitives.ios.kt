package com.mercury.yktwx.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.mercury.yktwx.data.AvatarCrop
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import platform.Foundation.NSData
import platform.Foundation.NSRecursiveLock
import platform.Foundation.dataWithBytes
import platform.posix.memcpy
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.math.min

actual fun base64Decode(text: String): ByteArray =
    Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(text)

actual fun base64MimeDecode(text: String): ByteArray =
    Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(text)

internal actual fun decodeAvatarBase64(text: String): ByteArray = base64MimeDecode(text)

actual class PlatformLock actual constructor() {
    private val delegate = NSRecursiveLock()
    actual fun lock() { delegate.lock() }
    actual fun unlock() { delegate.unlock() }
}

interface IosDisplayCipherBridge {
    fun seal(bytes: NSData, aad: NSData): NSData?
    fun open(bytes: NSData, aad: NSData): NSData?
}

object IosDisplayCrypto {
    @Volatile
    private var bridge: IosDisplayCipherBridge? = null

    fun install(value: IosDisplayCipherBridge) {
        bridge = value
    }

    internal fun seal(bytes: ByteArray, aad: ByteArray): ByteArray? = bridge
        ?.seal(bytes.toNSData(), aad.toNSData())
        ?.toByteArray()

    internal fun open(bytes: ByteArray, aad: ByteArray): ByteArray? = bridge
        ?.open(bytes.toNSData(), aad.toNSData())
        ?.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData = usePinned { pinned ->
    NSData.dataWithBytes(pinned.addressOf(0), size.toULong())
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val result = ByteArray(length.toInt())
    if (result.isNotEmpty()) {
        result.usePinned { pinned ->
            memcpy(pinned.addressOf(0), bytes, length)
        }
    }
    return result
}

actual fun createDisplayCipher(): DisplayCipherBridge = object : DisplayCipherBridge {
    override fun seal(bytes: ByteArray, aad: ByteArray): ByteArray =
        IosDisplayCrypto.seal(bytes, aad) ?: error("展示缓存加密不可用")

    override fun open(bytes: ByteArray, aad: ByteArray): ByteArray =
        IosDisplayCrypto.open(bytes, aad) ?: error("展示缓存解密不可用")
}

actual fun platformDefaultUserAgent(context: PlatformContext): String =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"

actual fun decodeAvatarSourceImage(bytes: ByteArray): ImageBitmap? =
    decodeImageBitmap(bytes, maxDimension = 2048)

actual fun encodeAvatarImage(image: ImageBitmap, crop: AvatarCrop, maxBytes: Int): ByteArray {
    val bitmap = image.asSkiaBitmap()
    val safe = crop.clamped(image.width, image.height)
    val side = min(image.width, image.height) / safe.zoom
    val left = safe.centerX * image.width - side / 2f
    val top = safe.centerY * image.height - side / 2f
    val surface = Surface.makeRasterN32Premul(512, 512)
    surface.canvas.drawImageRect(
        image = Image.makeFromBitmap(bitmap),
        src = Rect.makeXYWH(left, top, side, side),
        dst = Rect.makeXYWH(0f, 0f, 512f, 512f),
        samplingMode = SamplingMode.LINEAR,
        paint = Paint().apply { isAntiAlias = true },
        strict = true,
    )
    val snapshot = surface.makeImageSnapshot()
    for (quality in listOf(90, 80, 65, 45)) {
        val encoded = snapshot.encodeToData(EncodedImageFormat.WEBP, quality)?.bytes
            ?: continue
        if (encoded.size <= maxBytes) return encoded
    }
    error("Image is too large")
}

actual fun validateStoredAvatarBytes(bytes: ByteArray, maxBytes: Int): Boolean {
    if (bytes.isEmpty() || bytes.size > maxBytes) return false
    val isWebp = bytes.size >= 12 &&
        bytes.copyOfRange(0, 4).decodeToString() == "RIFF" &&
        bytes.copyOfRange(8, 12).decodeToString() == "WEBP"
    if (!isWebp) return false
    val image = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return false
    return image.width == 512 && image.height == 512
}

actual fun platformSdkLevel(): Int = Int.MAX_VALUE

actual fun platformStorageErrorDetail(error: Throwable): String? = null

actual fun platformPhoneBrand(): String? = "Apple"

actual fun platformIsPermissionFailure(error: Throwable): Boolean = false
