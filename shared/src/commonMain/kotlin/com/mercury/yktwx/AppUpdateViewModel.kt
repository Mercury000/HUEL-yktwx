package com.mercury.yktwx

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import com.mercury.yktwx.state.*
import androidx.lifecycle.viewModelScope
import com.mercury.yktwx.analytics.*
import com.mercury.yktwx.data.*
import com.mercury.yktwx.platform.AppConfig
import com.mercury.yktwx.platform.PlatformIoException
import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.platform.isIosPlatform
import com.mercury.yktwx.platform.platformLog
import com.mercury.yktwx.platform.platformSdkLevel
import kotlin.concurrent.Volatile
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UpdateFeedback { Current, NoRelease, Incompatible, Network, Service, StableUnavailable, BetaUnavailable,
    StaleMetadata, ConflictingMetadata, InvalidMetadata, Failed, Preview }
data class AppUpdateUiState(
    val ready: Boolean = false,
    val loadFailure: PreferencesFailure? = null,
    val checking: Boolean = false,
    val release: UpdateRelease? = null, val visible: Boolean = false,
    val noticeVisible: Boolean = false,
    val detailsPending: Boolean = false,
    val required: Boolean = false,
    val download: UpdateDownloadState = UpdateDownloadState(),
)

class AppUpdateViewModel internal constructor(
    private val store: UpdateCheckStore,
    private val checkUpdate: suspend () -> UpdateCheckResult,
    private val installer: UpdateInstallerClient,
    private val now: () -> Long = ::currentTimeMillis,
    private val analytics: AppAnalytics,
    savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    internal constructor(store: UpdateCheckStore, api: UpdateCheckClient, installer: UpdateInstallerClient, analytics: AppAnalytics,
        savedState: SavedStateHandle) : this(store, { api.check(UpdateRequest(store.packageName, AppConfig.VERSION_CODE,
            platformSdkLevel(), store.channel), store) }, installer,
            analytics = analytics, savedState = savedState)

    private fun restoredState(): AppUpdateUiState {
        if (store.repository.readyOrNull() == null) return AppUpdateUiState()
        val release = store.cachedRelease()
        return AppUpdateUiState(ready = true, release = release, required = release?.required(AppConfig.VERSION_CODE) == true)
    }
    private val mutable = MutableStateFlow(restoredState())
    val state = mutable.asStateFlow()
    private var restoredDetails: UpdateOverlaySavedState? = null
    private val overlays = RestorableState(savedState, "update-details", UpdateOverlaySavedState.serializer(), { it.valid }) {
        restoredDetails ?: UpdateOverlaySavedState(state.value.visible || state.value.detailsPending,
            activeChannel ?: "stable", state.value.release?.versionCode ?: 0, state.value.release?.sha256.orEmpty(),
            state.value.download.phase != UpdateDownloadPhase.Idle)
    }
    private fun restoreDetails() {
        if (!state.value.ready) return
        val restored = overlays.bind("${store.packageName}:${AppConfig.VERSION_CODE}") ?: return
        if (!restored.visible || restored.channel != store.channel) return
        restoredDetails = restored
    }
    private val feedback = MutableSharedFlow<UpdateFeedback>(extraBufferCapacity = 1)
    val messages = feedback.asSharedFlow()
    private var job: Job? = null
    private var generation = 0L
    private var remindersEnabled = false
    private var networkAllowed = false
    private var foreground = false
    private var automaticCheckDeferred = false
    private var manualRequest = false
    private var downloadJob: Job? = null
    @Volatile private var downloadGeneration = 0L
    private var awaitingAuthorization = false
    private var pendingInstallLauncher: ((PlatformIntent) -> Unit)? = null
    private var reopenDownloadDetails = false
    private var activeChannel = store.repository.readyOrNull()?.updateChannel
    private var knownPolicies = store.repository.readyOrNull()?.policies

    init {
        restoreDetails()
        viewModelScope.launch {
            store.repository.state.collect { value ->
                when (value) {
                    PreferencesLoadState.Loading, is PreferencesLoadState.Failed -> {
                        generation++; job?.cancel(); job = null
                        downloadGeneration++; downloadJob?.cancel(); downloadJob = null
                        pendingInstallLauncher = null; awaitingAuthorization = false
                        mutable.value = state.value.copy(ready = false, loadFailure = (value as? PreferencesLoadState.Failed)?.failure,
                            checking = false, visible = false, noticeVisible = false)
                    }
                    is PreferencesLoadState.Ready -> {
                        val firstReady = !state.value.ready
                        val channelChanged = activeChannel != value.preferences.updateChannel
                        if (firstReady) {
                            mutable.value = restoredState()
                            activeChannel = store.channel
                            restoreDetails()
                        } else if (knownPolicies != value.preferences.policies) {
                            store.cachedRelease()?.takeIf { it.required(AppConfig.VERSION_CODE) }?.let {
                                mutable.value = state.value.copy(release = it, required = true)
                            }
                        }
                        knownPolicies = value.preferences.policies
                        // A settings write is not a foreground transition or a request to check again.
                        if (firstReady || channelChanged) configure(remindersEnabled, networkAllowed, foreground)
                        else refreshNotice()
                    }
                }
            }
        }
    }
    fun retryLoading() = store.repository.retry()

    fun configure(reminders: Boolean, allowed: Boolean, inForeground: Boolean) {
        if (!state.value.ready || store.repository.readyOrNull() == null) {
            remindersEnabled = reminders; networkAllowed = allowed; foreground = inForeground
            return
        }
        val channel = store.channel
        val channelChanged = activeChannel != channel
        if (channelChanged) {
            // Disabling beta changes the subscription without requesting a stable check.
            automaticCheckDeferred = channel == "stable"
            restoredDetails = null
            generation++
            job?.cancel(); job = null
            manualRequest = false
            downloadGeneration++
            downloadJob?.cancel(); downloadJob = null
            pendingInstallLauncher = null
            awaitingAuthorization = false
            reopenDownloadDetails = false
            activeChannel = channel
            val retained = state.value.release?.takeIf { it.required(AppConfig.VERSION_CODE) }
                ?: store.cachedRelease()
            mutable.value = AppUpdateUiState(ready = true, release = retained,
                required = retained?.required(AppConfig.VERSION_CODE) == true)
        }
        if (!allowed) {
            downloadGeneration++; downloadJob?.cancel(); downloadJob = null; pendingInstallLauncher = null
            if (state.value.download.busy) mutable.value = state.value.copy(download = UpdateDownloadState(
                UpdateDownloadPhase.Failed, error = "更新已暂停，请重试"))
        }
        if (!inForeground && foreground && state.value.visible && state.value.download.phase != UpdateDownloadPhase.Idle)
            reopenDownloadDetails = true
        remindersEnabled = reminders
        networkAllowed = allowed
        foreground = inForeground
        if (!allowed || !inForeground) {
            automaticCheckDeferred = false
            generation++
            job?.cancel(); job = null
            manualRequest = false
            mutable.value = state.value.copy(checking = false,
                visible = allowed && inForeground && state.value.visible && state.value.download.busy,
                detailsPending = false)
        }
        refreshNotice()
        if (allowed && inForeground && reopenDownloadDetails && state.value.release != null) {
            reopenDownloadDetails = false
            mutable.value = state.value.copy(visible = true)
        }
        if (allowed && inForeground) pendingInstallLauncher?.let { launch ->
            pendingInstallLauncher = null
            downloadAndInstall(launch)
        }
        if (allowed && inForeground && restoredDetails != null) {
            val restored = restoredDetails!!
            restoredDetails = null
            val release = state.value.release
            if (release != null && release.versionCode == restored.version && release.sha256 == restored.digest) {
                mutable.value = state.value.copy(detailsPending = true,
                    download = if (restored.interrupted) UpdateDownloadState(UpdateDownloadPhase.Failed,
                        error = "更新操作已中断，请重新下载") else UpdateDownloadState())
            } else check(manual = true)
        } else if (allowed && inForeground && channelChanged && channel == "beta") check(manual = true)
        else if (allowed && inForeground && !automaticCheckDeferred && job == null && store.automaticDue(now())) check(manual = false)
    }

    fun checkManually() {
        if (!state.value.ready) return
        if (!networkAllowed) {
            feedback.tryEmit(UpdateFeedback.Preview)
            return
        }
        if (!foreground) return
        check(manual = true)
    }

    private fun check(manual: Boolean) {
        if (job != null) {
            // A manual tap joins an automatic check and receives its result.
            if (manual) {
                manualRequest = true
                mutable.value = state.value.copy(checking = true)
            }
            return
        }
        val analyticsChannel = store.repository.readyOrNull()?.updateChannel ?: return
        manualRequest = manual
        val attempt = ++generation
        val analyticsAttempt = analytics.begin()
        mutable.value = state.value.copy(checking = manual,
            visible = state.value.visible && state.value.download.busy, detailsPending = false)
        viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                // Persist the short cooldown before issuing a request, including cancellation paths.
                store.checked(now(), successful = false, channel = analyticsChannel)
                currentCoroutineContext().ensureActive()
                if (generation != attempt) return@launch
                val result = checkUpdate()
                currentCoroutineContext().ensureActive()
                if (generation != attempt) return@launch
                if (result.reason == UpdateCheckReason.UpdateAvailable) result.release?.let {
                    analytics.updateAvailable(analyticsAttempt, it.versionName, analyticsChannel)
                }
                store.checked(now(), successful = true, channel = analyticsChannel, result = result)
                currentCoroutineContext().ensureActive()
                if (generation != attempt) return@launch
                val known = state.value.release
                val selected = if (known?.required(AppConfig.VERSION_CODE) == true &&
                    result.release?.required(AppConfig.VERSION_CODE) != true) known else result.release
                val sameDownload = selected?.let { it.versionCode to it.sha256 } == known?.let { it.versionCode to it.sha256 }
                if (!sameDownload) {
                    downloadGeneration++
                    downloadJob?.cancel(); downloadJob = null
                    awaitingAuthorization = false
                    pendingInstallLauncher = null
                    reopenDownloadDetails = false
                }
                // Only a user-requested check can open a dialog. Automatic checks update the inline notice.
                val message = if (!manualRequest) null else when (result.reason) {
                    UpdateCheckReason.CurrentOrNewer -> UpdateFeedback.Current
                    UpdateCheckReason.NoPublishedRelease -> UpdateFeedback.NoRelease
                    UpdateCheckReason.NoCompatibleRelease -> UpdateFeedback.Incompatible
                    UpdateCheckReason.UpdateAvailable -> null
                    UpdateCheckReason.PartiallyChecked -> if ("stable" in result.resolvedChannels.orEmpty())
                        UpdateFeedback.BetaUnavailable else UpdateFeedback.StableUnavailable
                }
                mutable.value = AppUpdateUiState(ready = true, release = selected,
                    visible = sameDownload && state.value.visible && state.value.download.busy,
                    download = if (sameDownload) state.value.download else UpdateDownloadState(),
                    detailsPending = selected != null && manualRequest && result.reason == UpdateCheckReason.UpdateAvailable)
                refreshNotice()
                message?.let { feedback.tryEmit(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == attempt) {
                    val failureFeedback = when (error) {
                        is UpdateMetadataRejected -> when (error.reason) {
                            UpdateMetadataRejection.Stale -> UpdateFeedback.StaleMetadata
                            UpdateMetadataRejection.Conflict -> UpdateFeedback.ConflictingMetadata
                            UpdateMetadataRejection.Invalid -> UpdateFeedback.InvalidMetadata
                        }
                        is UpdateServiceUnavailable -> UpdateFeedback.Service
                        is PlatformIoException, is okio.IOException -> UpdateFeedback.Network
                        else -> UpdateFeedback.Failed
                    }
                    platformLog("AppUpdate", "check channel=$analyticsChannel result=$failureFeedback")
                    runCatching { store.checked(now(), successful = false, channel = analyticsChannel) }
                    currentCoroutineContext().ensureActive()
                    if (generation != attempt || store.repository.readyOrNull() == null) return@launch
                    val forced = store.cachedRelease()?.takeIf { it.required(AppConfig.VERSION_CODE) }
                    mutable.value = state.value.copy(checking = false,
                        visible = state.value.visible && state.value.download.busy,
                        release = forced ?: state.value.release,
                        download = if (forced != null && !state.value.download.busy) UpdateDownloadState(UpdateDownloadPhase.Failed,
                            error = when (failureFeedback) {
                                UpdateFeedback.StaleMetadata -> "更新信息已过期，请稍后重试；当前版本仍需要更新"
                                UpdateFeedback.ConflictingMetadata -> "更新信息暂时不一致，请稍后重试；当前版本仍需要更新"
                                UpdateFeedback.InvalidMetadata -> "更新信息校验未通过，请稍后重试；当前版本仍需要更新"
                                else -> "暂时无法获取更新信息，请重试；当前版本仍需要更新"
                            }) else state.value.download)
                    refreshNotice()
                    if (manualRequest) feedback.tryEmit(failureFeedback)
                }
            } finally {
                if (generation == attempt) { job = null; manualRequest = false }
            }
        }.also { job = it; it.start() }
    }

    fun presentIfAllowed(safeToPrompt: Boolean) {
        if (state.value.required) {
            refreshNotice()
            return
        }
        if (!safeToPrompt) {
            mutable.value = state.value.copy(visible = false)
            return
        }
        val release = state.value.release ?: return
        if (!foreground || !networkAllowed || !state.value.detailsPending) return
        mutable.value = state.value.copy(visible = true, detailsPending = false)
    }

    fun openDetails() {
        if (!foreground || !networkAllowed || !state.value.noticeVisible) return
        mutable.value = state.value.copy(visible = true, detailsPending = false)
    }

    fun dismissNotice() {
        if (state.value.required) return
        val version = state.value.release?.versionCode ?: return
        persistReminder { store.dismissNotice(version, now()) }
    }

    private fun refreshNotice() {
        if (!state.value.ready || store.repository.readyOrNull() == null) return
        val release = state.value.release
        if (release != null && !release.required(AppConfig.VERSION_CODE) &&
            release.expiresAt?.let { it > Instant.fromEpochMilliseconds(now()) } == false) {
            downloadGeneration++
            downloadJob?.cancel(); downloadJob = null
            awaitingAuthorization = false; pendingInstallLauncher = null; reopenDownloadDetails = false
            mutable.value = state.value.copy(release = null, visible = false, detailsPending = false,
                download = UpdateDownloadState())
        }
        val required = state.value.release?.required(AppConfig.VERSION_CODE) == true
        mutable.value = state.value.copy(required = required,
            visible = if (required) networkAllowed && foreground else state.value.visible,
            noticeVisible = !required && remindersEnabled && networkAllowed &&
                state.value.release?.let { store.canNotify(it.versionCode, now()) } == true)
    }

    fun dismiss() {
        if (state.value.required || state.value.download.busy) return
        mutable.value = state.value.copy(visible = false, detailsPending = false)
    }

    fun ignore() {
        if (state.value.required || state.value.download.busy) return
        dismiss(); refreshNotice()
    }

    fun skip() {
        if (state.value.required || state.value.download.busy) return
        val version = state.value.release?.versionCode ?: return
        persistReminder { store.skip(version); dismiss() }
    }

    private fun persistReminder(write: suspend () -> Unit) {
        viewModelScope.launch {
            try { write(); refreshNotice() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { feedback.tryEmit(UpdateFeedback.Failed) }
        }
    }

    fun downloadAndInstall(launch: (PlatformIntent) -> Unit) {
        if (!networkAllowed || !foreground || downloadJob != null) return
        val release = state.value.release ?: return
        if (release.expiresAt?.let { it > Instant.fromEpochMilliseconds(now()) } == false) {
            mutable.value = state.value.copy(download = UpdateDownloadState(UpdateDownloadPhase.Failed,
                error = "更新信息已过期，正在重新检查，请稍后重试"))
            checkManually()
            return
        }
        val downloadAttempt = ++downloadGeneration
        val analyticsAttempt = analytics.begin()
        var downloadStarted = false
        val binding = release.versionCode to release.sha256
        fun current() = downloadAttempt == downloadGeneration &&
            state.value.release?.let { it.versionCode to it.sha256 } == binding
        fun progress(value: UpdateDownloadState) {
            if (value.phase in listOf(UpdateDownloadPhase.SelectingSource, UpdateDownloadPhase.Downloading)) downloadStarted = true
            mutable.update { latest ->
                if (downloadAttempt == downloadGeneration && latest.release?.let { it.versionCode to it.sha256 } == binding)
                    latest.copy(download = value) else latest
            }
        }
        viewModelScope.launch(start = CoroutineStart.LAZY) {
            var readyForInstall = false
            try {
                progress(UpdateDownloadState(if (installer.hasCachedPackage(release))
                    UpdateDownloadPhase.Verifying else UpdateDownloadPhase.SelectingSource))
                installer.download(release) { value -> if (current()) progress(value) }
                if (!current() || !networkAllowed) return@launch
                val currentRelease = state.value.release ?: return@launch
                installer.verify(currentRelease)
                if (!current()) return@launch
                require(currentRelease.expiresAt?.let { it > Instant.fromEpochMilliseconds(now()) } != false) {
                    "更新信息已过期，请重新检查"
                }
                if (downloadStarted) analytics.downloadResult(analyticsAttempt)
                readyForInstall = true
                progress(UpdateDownloadState(UpdateDownloadPhase.Ready, 100))
                // A background download never opens another app unexpectedly.
                if (!foreground) return@launch
                if (!installer.authorized()) {
                    awaitingAuthorization = true
                    progress(UpdateDownloadState(UpdateDownloadPhase.NeedsAuthorization, 100))
                    launch(installer.authorizationIntent())
                } else {
                    progress(UpdateDownloadState(UpdateDownloadPhase.Installing, 100))
                    launch(installer.installIntent(currentRelease))
                    analytics.installHandoff()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (error: Exception) {
                if (current() && downloadStarted && !readyForInstall) {
                    val causes = generateSequence<Throwable>(error) { it.cause?.takeUnless { cause -> cause === it } }.take(8)
                    val kind = if (causes.any { it is IllegalArgumentException || it is IllegalStateException })
                        AnalyticsError.Integrity else AnalyticsError.from(error)
                    analytics.downloadResult(analyticsAttempt, kind)
                }
                if (current()) progress(UpdateDownloadState(UpdateDownloadPhase.Failed,
                    error = if (readyForInstall) "无法打开安装界面，请重试" else error.message ?: "更新失败，请重试",
                    retryInstallation = readyForInstall))
            } finally { if (downloadAttempt == downloadGeneration) downloadJob = null }
        }.also { downloadJob = it; it.start() }
    }

    fun openDownloadPage(launch: (PlatformIntent) -> Unit) {
        if (!isIosPlatform || !foreground) return
        val release = state.value.release ?: return
        launch(installer.installIntent(release))
    }

    fun authorizationReturned(launch: (PlatformIntent) -> Unit) {
        if (!awaitingAuthorization) return
        awaitingAuthorization = false
        if (installer.authorized()) {
            if (foreground) downloadAndInstall(launch) else pendingInstallLauncher = launch
        }
        else mutable.value = state.value.copy(download = UpdateDownloadState(UpdateDownloadPhase.NeedsAuthorization,
            100, "请允许安装此来源的应用后重试"))
    }

    fun installationReturned(resultCode: Int) {
        if (state.value.download.phase != UpdateDownloadPhase.Installing) return
        // An installer may return a generic cancellation while handing off to another UI.
        // Only its explicit success/failure result can establish an installation outcome.
        mutable.value = when (resultCode) {
            RESULT_OK -> {
                reopenDownloadDetails = false
                state.value.copy(checking = false, release = null, visible = false, noticeVisible = false,
                    detailsPending = false, required = false, download = UpdateDownloadState())
            }
            RESULT_FIRST_USER -> state.value.copy(download = UpdateDownloadState(UpdateDownloadPhase.Failed,
                100, "系统安装失败，请重试", retryInstallation = true))
            else -> state.value.copy(download = UpdateDownloadState(UpdateDownloadPhase.Ready, 100))
        }
    }

    companion object {
        const val RESULT_OK = -1
        const val RESULT_FIRST_USER = 1
    }
}
