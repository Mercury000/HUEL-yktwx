package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformContext

actual class PlatformIntent(val url: String)

internal actual fun createUpdateInstaller(
    context: PlatformContext,
    http: UpdateHttp,
): UpdateInstallerClient = IosUpdateInstallerClient

private object IosUpdateInstallerClient : UpdateInstallerClient {
    override fun hasCachedPackage(release: UpdateRelease): Boolean = false

    override suspend fun download(release: UpdateRelease, onProgress: (UpdateDownloadState) -> Unit) {
        throw UnsupportedOperationException("iOS 不下载 Android 安装包")
    }

    override suspend fun verify(release: UpdateRelease) = Unit
    override fun authorized(): Boolean = true
    override fun authorizationIntent(): PlatformIntent = error("iOS 无需安装授权")
    override fun installIntent(release: UpdateRelease): PlatformIntent = PlatformIntent(release.downloadPageUrl)
}
