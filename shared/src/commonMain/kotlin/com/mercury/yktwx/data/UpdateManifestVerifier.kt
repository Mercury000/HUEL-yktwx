package com.mercury.yktwx.data

import com.mercury.yktwx.platform.AppConfig
import com.mercury.yktwx.platform.ParsedUrl
import com.mercury.yktwx.platform.SignatureVerificationException
import com.mercury.yktwx.platform.base64Decode
import com.mercury.yktwx.platform.sha256
import com.mercury.yktwx.platform.toHexLower
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

internal expect fun verifyEd25519(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean

/** Verify the exact signed payload bytes. The release parser never sees unauthenticated metadata. */
internal class UpdateManifestVerifier(publicKey: String = AppConfig.UPDATE_PUBLIC_KEY) {
    private val rawKey = base64Decode(publicKey).let { encoded ->
        val header = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
        )
        require(
            encoded.size == header.size + 32 &&
                encoded.copyOfRange(0, header.size).contentEquals(header),
        ) { "更新验签公钥格式无效" }
        encoded.copyOfRange(header.size, encoded.size)
    }

    fun payload(envelope: String): Pair<JsonObject, String> {
        val wrapper = parseObject(envelope)
        require(wrapper.stringValue("algorithm") == "Ed25519")
        val bytes = base64Decode(wrapper.stringValue("payload"))
        require(bytes.size <= 524_288)
        val signature = base64Decode(wrapper.stringValue("signature"))
        try {
            if (!verifyEd25519(rawKey, bytes, signature)) {
                throw SignatureVerificationException("更新清单签名无效")
            }
        } catch (error: Exception) {
            val failure = error as? SignatureVerificationException ?: SignatureVerificationException("更新清单签名无效", error)
            throw UpdateMetadataRejected(UpdateMetadataRejection.Invalid, "更新清单签名无效", failure)
        }
        return parseObject(bytes.decodeToString()) to sha256(bytes).toHexLower()
    }

    fun manifest(envelope: String, channel: String): Pair<UpdateRelease, String> {
        val (json, digest) = payload(envelope)
        val release = parse(json)
        require(release.channel == channel) { "更新渠道不匹配" }
        return release.copy(signedManifest = envelope) to digest
    }

    companion object {
        private fun integer(json: JsonObject, name: String): Long = json.strictLongValue(name)

        fun parse(json: JsonObject): UpdateRelease {
            require(integer(json, "schemaVersion") == 1L)
            val channel = json.stringValue("channel")
            require(channel == "stable" || channel == "beta")
            val version = integer(json, "versionCode")
            require(version in 1..Int.MAX_VALUE)
            val forced = integer(json, "maxForcedVersionCode")
            require(forced in 0 until version)
            val revision = integer(json, "policyRevision")
            require(revision > 0)
            val hash = json.stringValue("sha256")
            require(hash.matches(Regex("[a-f0-9]{64}")))
            val signer = json["signerSha256"]?.let {
                json.stringValue("signerSha256").also { value ->
                    require(value.matches(Regex("[a-f0-9]{64}")))
                }
            }
            val array = json.arrayValue("urls")
            require(array.size in 6..20)
            val urls = (0 until array.size).map {
                array.stringValue(it).also { address -> httpsAddress(address) }
            }
            require(urls.distinct().size == urls.size)
            require(
                urls.map { httpsAddress(it).host.lowercase() }
                    .filter { it != "github.com" }
                    .distinct()
                    .size >= 5,
            )
            val size = integer(json, "size")
            require(size in 1..536_870_912L)
            val minSdk = integer(json, "minSdk")
            require(minSdk in 1..Int.MAX_VALUE)
            val name = json.stringValue("versionName")
            require(name.isNotBlank() && name.length <= 100)
            val releaseUrl = json.stringValue("releaseUrl")
            httpsAddress(releaseUrl)
            val published = json.stringOrDefault("publishedAt").takeIf { it.isNotBlank() }
                ?.let { runCatching { Instant.parse(it) }.getOrNull() }
            val expires = Instant.parse(json.stringValue("expiresAt"))
            return UpdateRelease(
                versionCode = version.toInt(),
                versionName = name,
                notes = json.stringValue("changelog"),
                downloadPageUrl = releaseUrl,
                channel = channel,
                publishedAt = published,
                maxForcedVersionCode = forced.toInt(),
                policyRevision = revision,
                urls = urls,
                sha256 = hash,
                size = size,
                packageName = json.stringValue("packageName"),
                minSdk = minSdk.toInt(),
                expiresAt = expires,
                signerSha256 = signer,
            )
        }
    }
}

internal fun httpsAddress(value: String): ParsedUrl = ParsedUrl.parse(value).also {
    require(it.scheme == "https" && it.host.isNotBlank() && !it.hasUserInfo && it.port in setOf(0, 443)) { "更新地址无效" }
}

internal fun resolveHttps(base: String, location: String): String {
    val resolved = ParsedUrl.resolve(httpsAddress(base).raw, location)
    return httpsAddress(resolved.raw).raw
}
