package com.mercury.yktwx.data

import com.google.crypto.tink.subtle.Ed25519Verify

internal actual fun verifyEd25519(
    publicKey: ByteArray,
    message: ByteArray,
    signature: ByteArray,
): Boolean = runCatching {
    Ed25519Verify(publicKey).verify(signature, message)
    true
}.getOrDefault(false)
