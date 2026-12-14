package com.mercury.yktwx.platform

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import java.security.KeyStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path as NioPath
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual class PlatformContext(val androidContext: Context)
internal actual val PlatformContext.updatePackageName: String get() = androidContext.packageName

private class AndroidSecureKeyValueStore(
    context: Context,
    storageName: String,
    private val keyAlias: String,
) : SecureKeyValueStore {
    private val prefs = context.getSharedPreferences(storageName, Context.MODE_PRIVATE)
    private val keyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private val encryptionKey: SecretKey by lazy {
        (keyStore.getKey(keyAlias, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(
                        keyAlias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build(),
                )
            }.generateKey()
    }

    private fun encrypt(name: String, plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, encryptionKey)
            updateAAD(name.toByteArray())
        }
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP)
    }

    @Synchronized
    override fun contains(key: String): Boolean = prefs.contains(key)

    @Synchronized
    override fun readString(key: String): String? {
        val saved = prefs.getString(key, null) ?: return null
        return try {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            require(bytes.size > 28)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, encryptionKey, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                updateAAD(key.toByteArray())
            }
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(key).apply()
            null
        }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    override fun writeStrings(values: Map<String, String>): Boolean = try {
        val encrypted = values.mapValues { (name, plain) -> encrypt(name, plain) }
        val editor = prefs.edit()
        encrypted.forEach { (name, value) -> editor.putString(name, value) }
        editor.commit()
    } catch (_: Exception) {
        false
    }

    @Synchronized
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    @Synchronized
    override fun clear() {
        prefs.edit().clear().apply()
    }
}

actual fun createSecureKeyValueStore(
    context: PlatformContext,
    storageName: String,
    keyAlias: String,
): SecureKeyValueStore = AndroidSecureKeyValueStore(context.androidContext, storageName, keyAlias)

actual fun createAppDirectories(context: PlatformContext): AppDirectories = object : AppDirectories {
    override val filesDir: Path = context.androidContext.filesDir.toOkioPath()
    override val cacheDir: Path = context.androidContext.cacheDir.toOkioPath()
    override val protectedDir: Path = context.androidContext.noBackupFilesDir.toOkioPath()
    override val fileSystem: FileSystem = FileSystem.SYSTEM
    override fun touch(path: Path, timestampMillis: Long) {
        File(path.toString()).setLastModified(timestampMillis)
    }
}

actual fun cleanupRetiredStorage(context: PlatformContext) {
    val app = context.androidContext
    cleanupRetiredStorage(app.cacheDir, File(app.noBackupFilesDir, "retired-cache-cleanup.version"))
}

internal fun cleanupRetiredStorage(cacheDir: File, marker: File) {
    val completion = AtomicFile(marker)
    val version = "1"
    if (runCatching { completion.openRead().use { it.readBytes().decodeToString() } }.getOrNull() == version) return
    val cleaned = listOf("display-v1").all { name ->
        runCatching {
            val target = File(cacheDir, name).toPath()
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return@runCatching
            Files.walkFileTree(
                target,
                object : SimpleFileVisitor<NioPath>() {
                    override fun visitFile(file: NioPath, attributes: BasicFileAttributes) =
                        super.visitFile(file, attributes).also { Files.deleteIfExists(file) }

                    override fun postVisitDirectory(directory: NioPath, error: IOException?) =
                        super.postVisitDirectory(directory, error).also { Files.deleteIfExists(directory) }
                },
            )
        }.isSuccess
    }
    if (!cleaned) return
    runCatching {
        val output = completion.startWrite()
        try {
            output.write(version.toByteArray())
            completion.finishWrite(output)
        } catch (error: Exception) {
            completion.failWrite(output)
            throw error
        }
    }
}

internal actual fun canDecodeImage(bytes: ByteArray): Boolean {
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
    bitmap.recycle()
    return true
}

actual fun decodeImageBitmap(bytes: ByteArray, maxDimension: Int?): ImageBitmap? {
    if (maxDimension == null) return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    val options = BitmapFactory.Options()
    if (maxDimension > 0) {
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= maxDimension && options.outHeight / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

actual fun decodeSampledImageBitmap(bytes: ByteArray, width: Int, height: Int, crop: Boolean): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (sample < (1 shl 30)) {
        val next = sample * 2
        val wideEnough = bounds.outWidth / next >= width
        val tallEnough = bounds.outHeight / next >= height
        if (!(if (crop) wideEnough && tallEnough else wideEnough || tallEnough)) break
        sample = next
    }
    fun sampledPixels() = ((bounds.outWidth.toLong() + sample - 1) / sample) *
        ((bounds.outHeight.toLong() + sample - 1) / sample)
    while (sampledPixels() > 1_048_576 && sample < (1 shl 30)) sample *= 2
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )?.asImageBitmap()
}

actual fun platformImageDimensions(bytes: ByteArray): Pair<Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    return bounds.outWidth.takeIf { it > 0 }?.let { width -> bounds.outHeight.takeIf { it > 0 }?.let { width to it } }
}

actual fun platformSyncFile(path: Path) {
    FileOutputStream(File(path.toString()), true).use { it.fd.sync() }
}

actual fun platformReadAtomicBytes(path: Path, maxBytes: Int): ByteArray? = runCatching {
    val atomic = AtomicFile(File(path.toString()))
    atomic.openRead().use { it.readNBytes(maxBytes + 1) }
}.getOrNull()

actual fun platformWriteAtomicBytes(path: Path, bytes: ByteArray, checkActive: () -> Unit) {
    path.parent?.let { File(it.toString()).mkdirs() }
    val atomic = AtomicFile(File(path.toString()))
    val stream = atomic.startWrite()
    try {
        stream.write(bytes)
        checkActive()
        atomic.finishWrite(stream)
    } catch (error: Exception) {
        atomic.failWrite(stream)
        throw error
    }
}

actual fun platformDeleteAtomicFile(path: Path) {
    AtomicFile(File(path.toString())).delete()
}

actual fun platformLog(tag: String, message: String, throwable: Throwable?) {
    if (throwable != null) Log.w(tag, message, throwable) else Log.d(tag, message)
}
