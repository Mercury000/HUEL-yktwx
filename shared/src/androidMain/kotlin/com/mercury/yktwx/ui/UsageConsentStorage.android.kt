package com.mercury.yktwx.ui

import android.content.Context
import com.mercury.yktwx.platform.PlatformContext

internal actual fun createUsageConsentStorage(context: PlatformContext): UsageConsentStorage =
    usageConsentStorage(context.androidContext.getSharedPreferences("usage_consent", Context.MODE_PRIVATE))

internal fun usageConsentStorage(preferences: android.content.SharedPreferences): UsageConsentStorage =
    object : UsageConsentStorage {

        override fun read(): UsageConsentRecord = UsageConsentRecord(
            acceptedHash = preferences.getString("accepted_hash", null),
            knownHash = preferences.getString("known_hash", null),
            acceptedAt = preferences.getLong("accepted_at", 0L),
            setupPending = preferences.getBoolean("setup_pending", false),
        )

        override fun write(record: UsageConsentRecord): Boolean {
            val editor = preferences.edit()
            if (record.acceptedHash == null) {
                editor.remove("accepted_hash")
            } else {
                editor.putString("accepted_hash", record.acceptedHash)
            }
            if (record.knownHash == null) {
                editor.remove("known_hash")
            } else {
                editor.putString("known_hash", record.knownHash)
            }
            if (record.acceptedAt == 0L) {
                editor.remove("accepted_at")
            } else {
                editor.putLong("accepted_at", record.acceptedAt)
            }
            if (record.setupPending) {
                editor.putBoolean("setup_pending", true)
            } else {
                editor.remove("setup_pending")
            }
            return editor.commit()
        }

        override fun revokeAccepted() {
            preferences.edit().remove("accepted_hash").remove("accepted_at").apply()
        }
    }
