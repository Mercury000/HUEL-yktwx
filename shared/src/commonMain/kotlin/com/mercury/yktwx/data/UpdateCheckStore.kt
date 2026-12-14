package com.mercury.yktwx.data

import com.mercury.yktwx.platform.AppConfig
import com.mercury.yktwx.platform.currentInstant
import com.mercury.yktwx.platform.platformSdkLevel
import kotlin.time.Instant

/** One installed-version view of the shared DataStore; channel is never cached separately. */
class UpdateCheckStore(
    internal val repository: AppPreferencesRepository,
    internal val packageName: String = AppConfig.APPLICATION_ID,
    private val installedVersion: Int = AppConfig.VERSION_CODE,
    private val now: () -> Instant = ::currentInstant,
    private val verifyCached: (String, String) -> UpdateRelease,
) {
    val channel: String get() = repository.snapshot().updateChannel
    private fun key(channel: String = this.channel) = "$packageName:$channel:$installedVersion"
    private fun reminder() = repository.snapshot().reminders[key()] ?: UpdateReminder()
    fun forcedBoundary(): Int = forcedBoundary(repository.snapshot())
    private fun forcedBoundary(preferences: AppPreferences): Int = preferences.policies
        .filterKeys { it.substringBeforeLast(':') == packageName }.values.maxOfOrNull { it.forcedBoundary } ?: 0
    fun automaticDue(now: Long): Boolean = reminder().let { elapsed(it.checkedAt, now, it.checkInterval) }
    suspend fun checked(now: Long, successful: Boolean, channel: String = this.channel,
        result: UpdateCheckResult? = null) {
        val key = key(channel)
        val expectedChannels = if (channel == "beta") setOf("stable", "beta") else setOf("stable")
        val fullyChecked = result?.reason != UpdateCheckReason.PartiallyChecked &&
            (result?.resolvedChannels == null || result.resolvedChannels.containsAll(expectedChannels))
        repository.update { data ->
            val old = data.reminders[key] ?: UpdateReminder()
            val policies = if (successful && result != null) {
                val checkedChannels = result.resolvedChannels ?:
                    if (channel == "beta") setOf("stable", "beta") else setOf("stable")
                val available = result.availableChannels ?: setOfNotNull(result.release?.channel)
                data.policies.mapValues { (policyKey, policy) ->
                    val policyChannel = policyKey.substringAfterLast(':')
                    if (policyKey.substringBeforeLast(':') == packageName && policyChannel in checkedChannels)
                        policy.copy(cachedAvailable = policyChannel in available)
                    else policy
                }
            } else data.policies
            data.copy(policies = policies,
                reminders = data.reminders + (key to old.copy(checkedAt = now,
                    checkInterval = if (successful && fullyChecked) DAY else HOUR)))
        }
    }
    fun canNotify(version: Int, now: Long): Boolean = repository.snapshot().skippedVersions[packageName] != version &&
        reminder().let { it.dismissedVersion != version || elapsed(it.dismissedAt, now) }
    suspend fun skip(version: Int) { repository.update { it.copy(skippedVersions = it.skippedVersions + (packageName to version)) } }
    suspend fun dismissNotice(version: Int, now: Long) {
        val key = key()
        repository.update { data ->
            val old = data.reminders[key] ?: UpdateReminder()
            data.copy(reminders = data.reminders + (key to old.copy(dismissedVersion = version, dismissedAt = now)))
        }
    }

    suspend fun acceptPolicy(channel: String, release: UpdateRelease, digest: String) {
        val key = "$packageName:$channel"
        require(
            channel in setOf("stable", "beta") && release.channel == channel &&
                release.packageName == packageName,
        )
        repository.update { data ->
            val previous = data.policies[key]
            if (previous != null) {
                if (release.policyRevision < previous.revision || release.versionCode < previous.versionCode)
                    throw UpdateMetadataRejected(UpdateMetadataRejection.Stale, "拒绝过期更新策略")
                if (release.policyRevision == previous.revision && previous.digest != digest)
                    throw UpdateMetadataRejected(UpdateMetadataRejection.Conflict, "更新策略存在冲突")
                if (release.maxForcedVersionCode < previous.forcedBoundary)
                    throw UpdateMetadataRejected(UpdateMetadataRejection.Conflict, "强制更新边界不能回退")
            }
            data.copy(policies = data.policies + (key to AcceptedUpdatePolicy(release.policyRevision, digest,
                release.maxForcedVersionCode, release.versionCode, release.signedManifest,
                cachedAvailable = previous?.cachedAvailable ?: true)))
        }
    }

    fun cachedRelease(): UpdateRelease? {
        val preferences = repository.readyOrNull() ?: return null
        val signed = preferences.policies.filterKeys { it.substringBeforeLast(':') == packageName }.mapNotNull { (key, policy) ->
            verifyCached(policy.signedManifest, key.substringAfterLast(':')).takeIf {
                policy.cachedAvailable || it.required(installedVersion)
            }
        }.filter { it.versionCode > installedVersion &&
            (it.expiresAt?.let { exp -> exp > now() } == true || it.required(installedVersion)) &&
            (it.minSdk <= platformSdkLevel() || it.required(installedVersion)) &&
            (it.channel == "stable" || preferences.updateChannel == "beta" || it.required(installedVersion)) }
        return signed.maxByOrNull { it.versionCode }?.let { best ->
            best.copy(maxForcedVersionCode = forcedBoundary(preferences).coerceAtMost(best.versionCode - 1))
        }
    }

    private fun elapsed(previous: Long, now: Long, interval: Long = DAY): Boolean =
        previous == 0L || now < previous || now - previous >= interval
    companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DAY = 24 * HOUR
    }
}
