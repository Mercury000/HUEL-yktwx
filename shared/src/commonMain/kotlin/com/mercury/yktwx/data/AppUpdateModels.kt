package com.mercury.yktwx.data

import com.mercury.yktwx.platform.AppConfig
import com.mercury.yktwx.platform.PlatformContext
import kotlin.time.Instant

data class UpdateRequest(
    val packageName: String,
    val versionCode: Int,
    val sdkInt: Int,
    val channel: String = AppConfig.UPDATE_CHANNEL,
)

data class UpdateRelease(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val downloadPageUrl: String,
    val channel: String = "stable",
    val publishedAt: Instant? = null,
    val maxForcedVersionCode: Int = 0,
    val policyRevision: Long = 0,
    val urls: List<String> = emptyList(),
    val sha256: String = "",
    val size: Long = 0,
    val packageName: String = AppConfig.APPLICATION_ID,
    val minSdk: Int = 34,
    val expiresAt: Instant? = null,
    val signedManifest: String = "",
    val signerSha256: String? = null,
) {
    fun required(current: Int): Boolean =
        current <= maxForcedVersionCode && versionCode > current
}

enum class UpdateCheckReason { UpdateAvailable, CurrentOrNewer, NoPublishedRelease, NoCompatibleRelease, PartiallyChecked }

data class UpdateCheckResult(
    val reason: UpdateCheckReason,
    val release: UpdateRelease? = null,
    val availableChannels: Set<String>? = null,
    val resolvedChannels: Set<String>? = null,
)

enum class UpdateMetadataRejection { Stale, Conflict, Invalid }

class UpdateMetadataRejected(
    val reason: UpdateMetadataRejection,
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

open class UpdateSourceUnavailable(
    val notPublished: Boolean = false,
    message: String = "暂时无法获取更新清单",
) : okio.IOException(message)
class UpdateServiceUnavailable : UpdateSourceUnavailable()
class UpdateHttpFailure(val status: Int) : okio.IOException("更新来源暂时不可用")

enum class UpdateDownloadPhase { Idle, SelectingSource, Downloading, Verifying, Ready, NeedsAuthorization, Installing, Failed }

data class UpdateDownloadState(
    val phase: UpdateDownloadPhase = UpdateDownloadPhase.Idle,
    val percent: Int? = null,
    val error: String? = null,
    val retryInstallation: Boolean = false,
    val attempt: Int = 1,
) {
    val busy: Boolean get() = phase in listOf(
        UpdateDownloadPhase.SelectingSource,
        UpdateDownloadPhase.Downloading,
        UpdateDownloadPhase.Verifying,
    )
}

class UpdateApkIdentityFailure(message: String) : IllegalArgumentException(message)

expect class PlatformIntent

interface UpdateCheckClient {
    suspend fun check(request: UpdateRequest, store: UpdateCheckStore): UpdateCheckResult
    fun verifyCached(body: String, channel: String): Pair<UpdateRelease, String>
}

interface UpdateInstallerClient {
    fun hasCachedPackage(release: UpdateRelease): Boolean
    suspend fun download(release: UpdateRelease, onProgress: (UpdateDownloadState) -> Unit)
    suspend fun verify(release: UpdateRelease)
    fun authorized(): Boolean
    fun authorizationIntent(): PlatformIntent
    fun installIntent(release: UpdateRelease): PlatformIntent
}

internal expect fun createUpdateInstaller(
    context: PlatformContext,
    http: UpdateHttp,
): UpdateInstallerClient
