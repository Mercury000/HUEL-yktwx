package com.mercury.yktwx.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mercury.yktwx.AppUpdateViewModel
import com.mercury.yktwx.UpdateFeedback
import com.mercury.yktwx.data.PlatformIntent
import com.mercury.yktwx.platform.AppConfig
import com.mercury.yktwx.platform.currentPlatformContext
import com.mercury.yktwx.platform.isIosPlatform
import com.mercury.yktwx.platform.platformRememberUpdateLauncher
import com.mercury.yktwx.platform.platformShowToast
import com.mercury.yktwx.shared.resources.*
import org.jetbrains.compose.resources.getString

@Composable
internal fun rememberUpdateInstallAction(model: AppUpdateViewModel): () -> Unit {
    val dispatch = remember { mutableStateOf<(PlatformIntent) -> Unit>({}) }
    val (_, installLauncher) = platformRememberUpdateLauncher(
        onAuthReturned = { model.authorizationReturned(dispatch.value) },
        onInstallReturned = { code -> model.installationReturned(code) },
    )
    val launch: (PlatformIntent) -> Unit = { intent -> installLauncher(intent) }
    SideEffect { dispatch.value = launch }
    return {
        if (isIosPlatform) model.openDownloadPage(launch)
        else model.downloadAndInstall(launch)
    }
}

@Composable
internal fun AppUpdateEffect(model: AppUpdateViewModel, reminders: Boolean, allowed: Boolean,
    channel: String = AppConfig.UPDATE_CHANNEL) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = currentPlatformContext()
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.messages.collect { message ->
                val resource = when (message) {
                    UpdateFeedback.Current -> Res.string.update_current
                    UpdateFeedback.NoRelease -> Res.string.update_no_release
                    UpdateFeedback.Incompatible -> Res.string.update_incompatible
                    UpdateFeedback.Network -> Res.string.update_network_failed
                    UpdateFeedback.Service -> Res.string.update_service_unavailable
                    UpdateFeedback.StableUnavailable -> Res.string.update_stable_unavailable
                    UpdateFeedback.BetaUnavailable -> Res.string.update_beta_unavailable
                    UpdateFeedback.StaleMetadata -> Res.string.update_metadata_stale
                    UpdateFeedback.ConflictingMetadata -> Res.string.update_metadata_conflict
                    UpdateFeedback.InvalidMetadata -> Res.string.update_metadata_invalid
                    UpdateFeedback.Failed -> Res.string.update_failed
                    UpdateFeedback.Preview -> Res.string.update_preview
                }
                platformShowToast(context, getString(resource))
            }
        }
    }
    val currentReminders by rememberUpdatedState(reminders)
    val currentAllowed by rememberUpdatedState(allowed)
    DisposableEffect(model, lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            model.configure(currentReminders, currentAllowed, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            model.configure(reminders = false, allowed = false, inForeground = false)
        }
    }
    LaunchedEffect(model, reminders, allowed, channel) {
        model.configure(reminders, allowed, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
}
