package com.mercury.yktwx.platform

import okio.ByteString.Companion.toByteString
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

fun randomUuid(): String = Uuid.random().toString()

internal fun randomUuidMostSignificantBits(): Long = Uuid.random().toLongs { most, _ -> most }

fun base64Encode(bytes: ByteArray): String = Base64.encode(bytes)

expect fun base64Decode(text: String): ByteArray

expect fun base64MimeDecode(text: String): ByteArray

internal expect fun decodeAvatarBase64(text: String): ByteArray

fun ByteArray.toHexLower(): String = toByteString().hex()

fun sha256(bytes: ByteArray): ByteArray = bytes.toByteString().sha256().toByteArray()

fun sha256Hex(text: String): String = sha256(text.encodeToByteArray()).toHexLower()

fun md5(bytes: ByteArray): ByteArray = bytes.toByteString().md5().toByteArray()

fun md5Hex(text: String): String = md5(text.encodeToByteArray()).toHexLower()

fun constantTimeEquals(first: ByteArray, second: ByteArray): Boolean {
    if (first.size != second.size) return false
    var diff = 0
    for (index in first.indices) {
        diff = diff or (first[index].toInt() xor second[index].toInt())
    }
    return diff == 0
}
