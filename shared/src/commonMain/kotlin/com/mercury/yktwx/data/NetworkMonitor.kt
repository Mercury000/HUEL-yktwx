package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkState(val online: Boolean? = null, val epoch: Long = 0L)

internal interface NetworkMonitor {
    val state: StateFlow<NetworkState>
    fun refresh(): NetworkState
    fun start() {}
    fun stop() {}
}

internal expect fun createNetworkMonitor(context: PlatformContext): NetworkMonitor

internal class StaticNetworkMonitor(
    online: Boolean? = null,
    private var epoch: Long = 0L,
) : NetworkMonitor {
    private val mutable = MutableStateFlow(NetworkState(online, epoch))
    override val state: StateFlow<NetworkState> = mutable.asStateFlow()
    override fun refresh(): NetworkState = mutable.value
    fun update(online: Boolean?, epoch: Long = this.epoch) {
        this.epoch = epoch
        mutable.value = NetworkState(online, epoch)
    }
}
