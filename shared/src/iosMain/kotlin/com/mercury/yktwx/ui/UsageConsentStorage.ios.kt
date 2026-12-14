package com.mercury.yktwx.ui

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.createAppDirectories
import com.mercury.yktwx.platform.readBytesOrNull
import com.mercury.yktwx.platform.writeBytesAtomic
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class StoredUsageConsent(
    val acceptedHash: String? = null,
    val knownHash: String? = null,
    val acceptedAt: Long = 0L,
    val setupPending: Boolean = false,
)

internal actual fun createUsageConsentStorage(context: PlatformContext): UsageConsentStorage =
    object : UsageConsentStorage {
        private val dirs = createAppDirectories(context)
        private val path = dirs.filesDir.resolve("usage_consent.json")
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        override fun read(): UsageConsentRecord = runCatching {
            val bytes = dirs.readBytesOrNull(path) ?: return UsageConsentRecord()
            val value = json.decodeFromString(StoredUsageConsent.serializer(), bytes.decodeToString())
            UsageConsentRecord(
                value.acceptedHash,
                value.knownHash,
                value.acceptedAt,
                value.setupPending,
            )
        }.getOrDefault(UsageConsentRecord())

        override fun write(record: UsageConsentRecord): Boolean = runCatching {
            val bytes = json.encodeToString(
                StoredUsageConsent.serializer(),
                StoredUsageConsent(
                    record.acceptedHash,
                    record.knownHash,
                    record.acceptedAt,
                    record.setupPending,
                ),
            ).encodeToByteArray()
            dirs.writeBytesAtomic(path, bytes)
            true
        }.getOrDefault(false)

        override fun revokeAccepted() {
            if (!write(read().copy(acceptedHash = null, acceptedAt = 0L))) {
                dirs.fileSystem.delete(path, mustExist = false)
            }
        }
    }
