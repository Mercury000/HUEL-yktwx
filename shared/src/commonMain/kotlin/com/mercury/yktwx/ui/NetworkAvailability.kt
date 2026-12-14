package com.mercury.yktwx.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mercury.yktwx.data.NetworkMonitor
import com.mercury.yktwx.data.NetworkState
import com.mercury.yktwx.di.appViewModel
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.platformShowToast
import com.mercury.yktwx.ui.components.FeedbackText

internal class NetworkStateViewModel(val monitor: NetworkMonitor) : ViewModel() {
    override fun onCleared() { monitor.stop() }
}

@Composable
internal fun rememberNetworkState(preview: Boolean): State<NetworkState> {
    if (preview) return remember { mutableStateOf(NetworkState(online = true)) }
    val monitor = appViewModel<NetworkStateViewModel>().monitor
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(monitor, lifecycle) {
        monitor.start()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) monitor.refresh()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); monitor.stop() }
    }
    return monitor.state.collectAsState()
}

internal data class ForegroundState(val active: Boolean, val epoch: Long)

/**
 * Foreground is lifecycle state, not a reconnect signal. [ForegroundState.epoch] still changes on
 * every resume so a stop/start that Compose coalesces into one frame cannot drop the re-evaluation.
 */
@Composable
internal fun rememberForegroundState(): State<ForegroundState> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember(lifecycle) {
        val active = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        mutableStateOf(ForegroundState(active, if (active) 1L else 0L))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> state.value = ForegroundState(true, state.value.epoch + 1)
                Lifecycle.Event.ON_STOP -> state.value = state.value.copy(active = false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return state
}

/**
 * Block only a known-offline click or dialog entry. Pull-to-refresh deliberately does not use
 * this: it must end with an inline notice, never a Toast.
 */
internal fun allowOnlineEntry(context: PlatformContext, online: Boolean?, preview: Boolean = false): Boolean {
    val offline = !preview && online == false
    if (offline) platformShowToast(context, FeedbackText.Offline)
    return !offline
}
