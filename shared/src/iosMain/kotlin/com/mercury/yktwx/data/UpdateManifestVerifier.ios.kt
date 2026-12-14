package com.mercury.yktwx.data

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import kotlin.concurrent.Volatile

interface IosUpdateSignatureVerifier {
    fun verify(publicKey: NSData, message: NSData, signature: NSData): Boolean
}

object IosUpdateCrypto {
    @Volatile
    private var verifier: IosUpdateSignatureVerifier? = null

    fun install(value: IosUpdateSignatureVerifier) {
        verifier = value
    }

    internal fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        val current = verifier ?: return false
        return current.verify(publicKey.toNSData(), message.toNSData(), signature.toNSData())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData {
    require(isNotEmpty())
    return usePinned { pinned ->
        NSData.dataWithBytes(pinned.addressOf(0), size.toULong())
    }
}

internal actual fun verifyEd25519(
    publicKey: ByteArray,
    message: ByteArray,
    signature: ByteArray,
): Boolean = IosUpdateCrypto.verify(publicKey, message, signature)
