package com.mercury.yktwx.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.ErrnoException
import android.system.OsConstants
import android.webkit.WebSettings
import androidx.core.graphics.createBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.mercury.yktwx.data.AvatarCrop
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

actual fun base64Decode(text: String): ByteArray = Base64.getDecoder().decode(text)

actual fun base64MimeDecode(text: String): ByteArray = Base64.getMimeDecoder().decode(text)

internal actual fun decodeAvatarBase64(text: String): ByteArray =
    android.util.Base64.decode(text, android.util.Base64.NO_WRAP)

actual class PlatformLock actual constructor() {
    private val delegate = ReentrantLock()
    actual fun lock() = delegate.lock()
    actual fun unlock() = delegate.unlock()
}

actual fun createDisplayCipher(): DisplayCipherBridge = object : DisplayCipherBridge {
    private val key: SecretKey
        get() {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return store.getKey("yktwx.display.aes.v1", null) as? SecretKey
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                    init(
                        KeyGenParameterSpec.Builder(
                            "yktwx.display.aes.v1",
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                            .setKeySize(256)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build(),
                    )
                }.generateKey()
        }

    override fun seal(bytes: ByteArray, aad: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key)
            updateAAD(aad)
            iv + doFinal(bytes)
        }

    override fun open(bytes: ByteArray, aad: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            require(bytes.size > 28)
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            updateAAD(aad)
            doFinal(bytes.copyOfRange(12, bytes.size))
        }
}

actual fun platformDefaultUserAgent(context: PlatformContext): String =
    WebSettings.getDefaultUserAgent(context.androidContext)

actual fun decodeAvatarSourceImage(bytes: ByteArray): ImageBitmap? {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        require(width > 0 && height > 0)
        val scale = min(1.0, 2048.0 / max(width, height))
        decoder.setTargetSize(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        decoder.setOnPartialImageListener { false }
    }
    return bitmap.asImageBitmap()
}

actual fun encodeAvatarImage(image: ImageBitmap, crop: AvatarCrop, maxBytes: Int): ByteArray {
    val bitmap = image.asAndroidBitmap()
    val safe = crop.clamped(bitmap.width, bitmap.height)
    val side = min(bitmap.width, bitmap.height) / safe.zoom
    val left = safe.centerX * bitmap.width - side / 2
    val top = safe.centerY * bitmap.height - side / 2
    val result = createBitmap(512, 512)
    try {
        val matrix = Matrix().apply {
            setRectToRect(RectF(left, top, left + side, top + side), RectF(0f, 0f, 512f, 512f), Matrix.ScaleToFit.FILL)
        }
        Canvas(result).drawBitmap(bitmap, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        for (quality in listOf(90, 80, 65, 45)) {
            val bytes = ByteArrayOutputStream().use { output ->
                check(result.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, output))
                output.toByteArray()
            }
            if (bytes.size <= maxBytes) return bytes
        }
        error("Image is too large")
    } finally {
        result.recycle()
    }
}

actual fun validateStoredAvatarBytes(bytes: ByteArray, maxBytes: Int): Boolean {
    if (bytes.isEmpty() || bytes.size > maxBytes) return false
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val validBounds = bounds.outWidth == 512 && bounds.outHeight == 512 && bounds.outMimeType == "image/webp"
    if (!validBounds) return false
    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
    image.recycle()
    return true
}

actual fun platformSdkLevel(): Int = Build.VERSION.SDK_INT

actual fun platformPhoneBrand(): String? = Build.BRAND

actual fun platformIsPermissionFailure(error: Throwable): Boolean = error is SecurityException

actual fun platformStorageErrorDetail(error: Throwable): String? {
    val causes = generateSequence(error) { it.cause }.take(16).toList()
    val errno = causes.filterIsInstance<ErrnoException>().firstOrNull()?.errno
    return when (errno) {
        OsConstants.ENOSPC -> "本机存储空间不足，无法读写设置文件"
        OsConstants.EACCES, OsConstants.EPERM -> "无法访问本机设置文件，文件访问被拒绝"
        OsConstants.EROFS -> "本机设置所在存储为只读，无法完成保存或迁移"
        OsConstants.EIO -> "本机存储读写异常，无法读取设置文件"
        else -> null
    }
}
