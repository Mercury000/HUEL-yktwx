package com.mercury.yktwx.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class UsageConsent internal constructor(
    private val storage: UsageConsentStorage,
    private val hash: String,
    private val previousLogin: Boolean = false,
    private val onRevoked: () -> Unit = {},
) {
    constructor(context: PlatformContext, hash: String, previousLogin: Boolean = false, onRevoked: () -> Unit = {}) :
        this(createUsageConsentStorage(context), hash, previousLogin, onRevoked)
    private fun readRecord(): UsageConsentRecord = storage.read()
    private fun writeRecord(record: UsageConsentRecord): Boolean = storage.write(record)

    private val initial = readRecord()
    private var previousHash by mutableStateOf(initial.acceptedHash ?: initial.knownHash)
    internal val needsFirstRunNotice: Boolean
        get() = previousHash == null && !previousLogin
    var setupPending by mutableStateOf(initial.setupPending)
        private set
    val confirmationHint: String?
        get() = when {
            accepted -> null
            previousHash != null && previousHash != hash -> "使用须知已更新，请重新阅读并同意后使用。"
            previousHash == null && previousLogin -> "使用前需阅读并同意使用须知。"
            else -> null
        }
    var accepted by mutableStateOf(initial.acceptedHash == hash)
        private set

    suspend fun accept() = saveAgreement(startSetup = false)

    internal suspend fun acceptForSetup() = saveAgreement(startSetup = true)

    private suspend fun saveAgreement(startSetup: Boolean) = withContext(NonCancellable) {
        val saved = withContext(Dispatchers.IO) {
            val current = readRecord()
            writeRecord(
                current.copy(
                    acceptedHash = hash,
                    knownHash = hash,
                    acceptedAt = currentTimeMillis(),
                    setupPending = if (startSetup) true else current.setupPending,
                )
            )
        }
        check(saved) { "无法保存确认记录，请重试" }
        if (startSetup) setupPending = true
        previousHash = hash
        accepted = true
    }

    internal suspend fun finishSetup() = withContext(NonCancellable) {
        check(withContext(Dispatchers.IO) { writeRecord(readRecord().copy(setupPending = false)) })
        setupPending = false
    }

    internal var revocationFailed by mutableStateOf(false)
        private set

    fun revoke() {
        accepted = false
        onRevoked()
        retryRevocation()
    }

    internal fun retryRevocation() {
        revocationFailed = runCatching { storage.revokeAccepted() }.isFailure
    }
}

internal data class UsageConsentRecord(
    val acceptedHash: String? = null,
    val knownHash: String? = null,
    val acceptedAt: Long = 0L,
    val setupPending: Boolean = false,
)

internal interface UsageConsentStorage {
    fun read(): UsageConsentRecord
    fun write(record: UsageConsentRecord): Boolean
    fun revokeAccepted()
}

internal expect fun createUsageConsentStorage(context: PlatformContext): UsageConsentStorage
