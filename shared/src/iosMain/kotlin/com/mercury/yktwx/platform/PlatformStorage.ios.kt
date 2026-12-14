@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.mercury.yktwx.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSLog
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.posix.memcpy
import platform.posix.O_RDWR
import platform.posix.close
import platform.posix.fsync
import platform.posix.open
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import kotlin.math.max
import kotlin.math.roundToInt

actual class PlatformContext
internal actual val PlatformContext.updatePackageName: String get() = AppConfig.APPLICATION_ID

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class IosKeychainStore(
    private val serviceName: String,
) : SecureKeyValueStore {
    private sealed interface StoredMap {
        data class Ready(val values: Map<String, String>) : StoredMap
        data object Failed : StoredMap
    }

    private data class StoredText(val present: Boolean, val value: String?, val failed: Boolean)

    private val lock = PlatformLock()
    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val recordsAccount = "records.v1"

    override fun contains(key: String): Boolean = readString(key) != null

    override fun readString(key: String): String? = lock.withLock {
        when (val stored = readMap()) {
            is StoredMap.Ready -> stored.values[key]
            StoredMap.Failed -> null
        }
    }

    private fun readKeychainString(account: String): StoredText = memScoped {
        val query = CFDictionaryCreateMutable(
            null,
            5,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return StoredText(false, null, true)
        val serviceRef = CFBridgingRetain(serviceName)
        val accountRef = CFBridgingRetain(account)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return StoredText(false, null, false)
            if (status != errSecSuccess) return StoredText(false, null, true)
            val data = CFBridgingRelease(result.value) as? NSData ?: return StoredText(false, null, true)
            val length = data.length.toInt()
            if (length == 0) return StoredText(true, "", false)
            val bytes = ByteArray(length)
            bytes.usePinned { pinned ->
                memcpy(pinned.addressOf(0), data.bytes, data.length)
            }
            StoredText(true, bytes.decodeToString(), false)
        } finally {
            CFRelease(query)
            serviceRef?.let { CFRelease(it) }
            accountRef?.let { CFRelease(it) }
        }
    }

    override fun writeStrings(values: Map<String, String>): Boolean = lock.withLock {
        if (values.isEmpty()) return@withLock true
        val current = when (val stored = readMap()) {
            is StoredMap.Ready -> stored.values
            StoredMap.Failed -> return@withLock false
        }
        val updated = current.toMutableMap()
        updated.putAll(values)
        writeMap(updated)
    }

    private fun writeKeychainString(account: String, value: String): Boolean {
        val nsString = NSString.create(string = value)
        val data = nsString.dataUsingEncoding(NSUTF8StringEncoding) ?: return false
        val query = CFDictionaryCreateMutable(
            null,
            5,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return false
        val serviceRef = CFBridgingRetain(serviceName)
        val accountRef = CFBridgingRetain(account)
        val dataRef = CFBridgingRetain(data)
        return try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecValueData, dataRef)
            CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            val added = SecItemAdd(query, null)
            if (added == errSecSuccess) return true
            if (added != errSecDuplicateItem) return false
            val search = CFDictionaryCreateMutable(
                null,
                3,
                kCFTypeDictionaryKeyCallBacks.ptr,
                kCFTypeDictionaryValueCallBacks.ptr,
            ) ?: return false
            val attributes = CFDictionaryCreateMutable(
                null,
                2,
                kCFTypeDictionaryKeyCallBacks.ptr,
                kCFTypeDictionaryValueCallBacks.ptr,
            ) ?: return false
            try {
                CFDictionaryAddValue(search, kSecClass, kSecClassGenericPassword)
                CFDictionaryAddValue(search, kSecAttrService, serviceRef)
                CFDictionaryAddValue(search, kSecAttrAccount, accountRef)
                CFDictionaryAddValue(attributes, kSecValueData, dataRef)
                CFDictionaryAddValue(
                    attributes,
                    kSecAttrAccessible,
                    kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
                )
                SecItemUpdate(search, attributes) == errSecSuccess
            } finally {
                CFRelease(search)
                CFRelease(attributes)
            }
        } finally {
            CFRelease(query)
            serviceRef?.let { CFRelease(it) }
            accountRef?.let { CFRelease(it) }
            dataRef?.let { CFRelease(it) }
        }
    }

    override fun remove(key: String): Unit = lock.withLock {
        val current = when (val stored = readMap()) {
            is StoredMap.Ready -> stored.values
            StoredMap.Failed -> throw IOException("无法读取本机安全存储")
        }
        if (key in current && !writeMap(current - key)) throw IOException("无法删除本机安全记录")
    }

    private fun removeKeychainKey(account: String): Boolean {
        val query = CFDictionaryCreateMutable(
            null,
            3,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return false
        val serviceRef = CFBridgingRetain(serviceName)
        val accountRef = CFBridgingRetain(account)
        return try {
            if (serviceRef == null || accountRef == null) return false
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            val status = SecItemDelete(query)
            status == errSecSuccess || status == errSecItemNotFound
        } finally {
            CFRelease(query)
            serviceRef?.let { CFRelease(it) }
            accountRef?.let { CFRelease(it) }
        }
    }

    override fun clear(): Unit = lock.withLock {
        if (!deleteKeychainService(serviceName)) throw IOException("无法清空本机安全存储")
    }

    private fun readMap(): StoredMap {
        val stored = readKeychainString(recordsAccount)
        if (stored.failed) return StoredMap.Failed
        if (!stored.present) return StoredMap.Ready(emptyMap())
        val encoded = stored.value ?: return StoredMap.Failed
        return runCatching { json.decodeFromString(mapSerializer, encoded) }
            .fold({ StoredMap.Ready(it) }, { StoredMap.Failed })
    }

    private fun writeMap(values: Map<String, String>): Boolean {
        if (values.isEmpty()) return removeKeychainKey(recordsAccount)
        return writeKeychainString(recordsAccount, json.encodeToString(mapSerializer, values))
    }
}

actual fun createSecureKeyValueStore(
    context: PlatformContext,
    storageName: String,
    keyAlias: String,
): SecureKeyValueStore = IosKeychainStore(
    serviceName = "com.mercury.yktwx.$storageName",
)

actual fun createAppDirectories(context: PlatformContext): AppDirectories = object : AppDirectories {
    private val appSupport: String =
        (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String)
            ?: (NSFileManager.defaultManager.currentDirectoryPath)
    private val caches: String =
        (NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String)
            ?: appSupport

    override val filesDir: Path = "$appSupport/CaiXiaoTong".toPath().also {
        FileSystem.SYSTEM.createDirectories(it)
    }
    override val cacheDir: Path = "$caches/CaiXiaoTong".toPath().also {
        FileSystem.SYSTEM.createDirectories(it)
    }
    override val protectedDir: Path = filesDir
    override val fileSystem: FileSystem = FileSystem.SYSTEM
    override fun touch(path: Path, timestampMillis: Long) {
        runCatching {
            NSFileManager.defaultManager.setAttributes(
                mapOf(NSFileModificationDate to NSDate(timeIntervalSinceReferenceDate = timestampMillis / 1000.0 - 978_307_200.0)),
                ofItemAtPath = path.toString(),
                error = null,
            )
        }
    }
}

internal actual fun canDecodeImage(bytes: ByteArray): Boolean = decodeImageBitmap(bytes) != null

actual fun decodeImageBitmap(bytes: ByteArray, maxDimension: Int?): ImageBitmap? = runCatching {
    if (bytes.isEmpty()) return null
    val image = Image.makeFromEncoded(bytes)
    val limit = maxDimension?.takeIf { it > 0 }
    val largest = max(image.width, image.height)
    if (limit == null || largest <= limit) {
        return@runCatching image.toComposeImageBitmap()
    }
    val scale = limit.toFloat() / largest.toFloat()
    val targetWidth = (image.width * scale).roundToInt().coerceAtLeast(1)
    val targetHeight = (image.height * scale).roundToInt().coerceAtLeast(1)
    val surface = Surface.makeRasterN32Premul(targetWidth, targetHeight)
    surface.canvas.drawImageRect(
        image = image,
        src = Rect.makeXYWH(0f, 0f, image.width.toFloat(), image.height.toFloat()),
        dst = Rect.makeXYWH(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat()),
        samplingMode = SamplingMode.LINEAR,
        paint = Paint().apply { isAntiAlias = true },
        strict = true,
    )
    surface.makeImageSnapshot().toComposeImageBitmap()
}.getOrNull()

actual fun decodeSampledImageBitmap(bytes: ByteArray, width: Int, height: Int, crop: Boolean): ImageBitmap? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    if (image.width <= 0 || image.height <= 0) return null
    var sample = 1
    while (sample < (1 shl 30)) {
        val next = sample * 2
        val wideEnough = image.width / next >= width
        val tallEnough = image.height / next >= height
        if (!(if (crop) wideEnough && tallEnough else wideEnough || tallEnough)) break
        sample = next
    }
    fun sampledPixels() = ((image.width.toLong() + sample - 1) / sample) *
        ((image.height.toLong() + sample - 1) / sample)
    while (sampledPixels() > 1_048_576 && sample < (1 shl 30)) sample *= 2
    if (sample == 1) return image.toComposeImageBitmap()
    val targetWidth = (image.width + sample - 1) / sample
    val targetHeight = (image.height + sample - 1) / sample
    val surface = Surface.makeRasterN32Premul(targetWidth, targetHeight)
    surface.canvas.drawImageRect(
        image = image,
        src = Rect.makeXYWH(0f, 0f, image.width.toFloat(), image.height.toFloat()),
        dst = Rect.makeXYWH(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat()),
        samplingMode = SamplingMode.LINEAR,
        paint = Paint().apply { isAntiAlias = true },
        strict = true,
    )
    surface.makeImageSnapshot().toComposeImageBitmap()
}.getOrNull()

actual fun platformImageDimensions(bytes: ByteArray): Pair<Int, Int>? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    image.width.takeIf { it > 0 }?.let { width -> image.height.takeIf { it > 0 }?.let { width to it } }
}.getOrNull()

actual fun platformSyncFile(path: Path) {
    val fd = open(path.toString(), O_RDWR)
    if (fd < 0) return
    try {
        fsync(fd)
    } finally {
        close(fd)
    }
}

actual fun platformReadAtomicBytes(path: Path, maxBytes: Int): ByteArray? = runCatching {
    FileSystem.SYSTEM.read(path) {
        val limit = maxBytes + 1L
        if (request(limit)) readByteArray(limit) else readByteArray()
    }
}.getOrNull()

actual fun platformWriteAtomicBytes(path: Path, bytes: ByteArray, checkActive: () -> Unit) {
    path.parent?.let { FileSystem.SYSTEM.createDirectories(it) }
    val temp = path.parent?.resolve("${path.name}.${randomUuid()}.tmp")
        ?: Path.DIRECTORY_SEPARATOR.let { path }
    try {
        FileSystem.SYSTEM.write(temp) { write(bytes) }
        platformSyncFile(temp)
        checkActive()
        FileSystem.SYSTEM.atomicMove(temp, path)
    } finally {
        runCatching { FileSystem.SYSTEM.delete(temp, mustExist = false) }
    }
}

actual fun platformDeleteAtomicFile(path: Path) {
    runCatching { FileSystem.SYSTEM.delete(path, mustExist = false) }
}

actual fun platformLog(tag: String, message: String, throwable: Throwable?) {
    val suffix = throwable?.let { " | ${it.message}" }.orEmpty()
    NSLog("[$tag] $message$suffix".replace("%", "%%"))
}
