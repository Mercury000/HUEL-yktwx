package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformContext
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Network.nw_interface_type_cellular
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_interface_type_wired
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

@OptIn(ExperimentalForeignApi::class)
private class IosNetworkMonitor : NetworkMonitor {
    private val mutable = MutableStateFlow(NetworkState(online = null, epoch = 0L))
    override val state: StateFlow<NetworkState> = mutable.asStateFlow()
    private var monitor: nw_path_monitor_t = null
    private var lastTransport: Int? = null
    private var reconnectPending = false
    private var lossGeneration = 0L

    override fun start() {
        if (monitor != null) return
        val created = nw_path_monitor_create()
        monitor = created
        nw_path_monitor_set_update_handler(created) { path ->
            if (monitor !== created) return@nw_path_monitor_set_update_handler
            val satisfied = nw_path_get_status(path) == nw_path_status_satisfied
            if (satisfied) {
                lossGeneration++
                val transport = when {
                    nw_path_uses_interface_type(path, nw_interface_type_wifi) -> 1
                    nw_path_uses_interface_type(path, nw_interface_type_cellular) -> 2
                    nw_path_uses_interface_type(path, nw_interface_type_wired) -> 3
                    else -> 0
                }
                val previous = mutable.value
                val changedTransport = lastTransport != null && lastTransport != transport
                val restored = previous.online == false
                val epoch = previous.epoch + if (restored || changedTransport || reconnectPending) 1 else 0
                lastTransport = transport
                reconnectPending = false
                if (previous.online != true || previous.epoch != epoch) {
                    mutable.value = NetworkState(online = true, epoch = epoch)
                }
            } else {
                reconnectPending = true
                val expectedGeneration = ++lossGeneration
                dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 350_000_000L), dispatch_get_main_queue()) {
                    if (monitor === created && lossGeneration == expectedGeneration) {
                        val previous = mutable.value
                        if (previous.online != false) {
                            mutable.value = NetworkState(online = false, epoch = previous.epoch)
                        }
                    }
                }
            }
        }
        nw_path_monitor_set_queue(created, dispatch_get_main_queue())
        nw_path_monitor_start(created)
    }

    override fun stop() {
        val active = monitor ?: return
        monitor = null
        lossGeneration++
        nw_path_monitor_cancel(active)
    }

    override fun refresh(): NetworkState = mutable.value
}

internal actual fun createNetworkMonitor(context: PlatformContext): NetworkMonitor = IosNetworkMonitor()
