package com.mercury.yktwx.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageConsentRevocationTest {
    @Test
    fun failedRevocationBlocksAccessUntilStorageRecovers() {
        var stored = UsageConsentRecord(acceptedHash = "current", knownHash = "current")
        var writable = false
        val storage = object : UsageConsentStorage {
            override fun read() = stored
            override fun write(record: UsageConsentRecord) = false
            override fun revokeAccepted() {
                if (!writable) error("storage unavailable")
                stored = stored.copy(acceptedHash = null)
            }
        }
        val consent = UsageConsent(storage, "current")
        assertTrue(consent.accepted)
        consent.revoke()
        assertFalse(consent.accepted)
        assertTrue(consent.revocationFailed)
        writable = true
        consent.retryRevocation()
        assertFalse(consent.revocationFailed)
        assertFalse(UsageConsent(storage, "current").accepted)
    }
}
