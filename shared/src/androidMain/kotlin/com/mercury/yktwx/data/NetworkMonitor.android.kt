package com.mercury.yktwx.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.mercury.yktwx.platform.PlatformContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private fun networkState(context: Context): Boolean? {
    val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val network = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

internal class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val mutable = MutableStateFlow(NetworkState(networkState(app)))
    override val state: StateFlow<NetworkState> = mutable.asStateFlow()
    private var network: Network? = connectivity?.activeNetwork
    private var lastNetwork = network
    private var internet: Boolean? = mutable.value.online
    private var blocked = false
    private var reconnectPending = false
    private var callbackReceived = false
    private var pendingLoss: Runnable? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun start() {
        if (callback != null) return
        callbackReceived = false
        val registration = object : ConnectivityManager.NetworkCallback() {
            private fun current() = callback === this

            override fun onAvailable(network: Network) {
                if (!current()) return
                callbackReceived = true
                cancelPendingLoss()
                this@AndroidNetworkMonitor.network = network
                internet = null
                blocked = false
                publish(null)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (!current() || network != this@AndroidNetworkMonitor.network) return
                callbackReceived = true
                internet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                publish(if (blocked) false else internet)
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (!current() || network != this@AndroidNetworkMonitor.network) return
                callbackReceived = true
                this@AndroidNetworkMonitor.blocked = blocked
                publish(if (blocked) false else internet)
            }

            override fun onLost(network: Network) {
                if (!current() || network != this@AndroidNetworkMonitor.network) return
                callbackReceived = true
                this@AndroidNetworkMonitor.network = null
                internet = null
                blocked = false
                reconnectPending = true
                cancelPendingLoss()
                pendingLoss = Runnable {
                    pendingLoss = null
                    if (current() && this@AndroidNetworkMonitor.network == null) publish(false)
                }.also { handler.postDelayed(it, 350L) }
            }
        }
        callback = registration
        refresh()
        connectivity?.registerDefaultNetworkCallback(registration, handler)
    }

    override fun stop() {
        val registration = callback ?: return
        callback = null
        cancelPendingLoss()
        connectivity?.unregisterNetworkCallback(registration)
    }

    override fun refresh(): NetworkState {
        if (!callbackReceived) {
            network = connectivity?.activeNetwork
            internet = network?.let { connectivity?.getNetworkCapabilities(it) }
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            blocked = false
            publish(if (network == null && connectivity != null) false else internet)
        }
        return mutable.value
    }

    private fun cancelPendingLoss() {
        pendingLoss?.let(handler::removeCallbacks)
        pendingLoss = null
    }

    private fun publish(online: Boolean?) {
        val previous = mutable.value
        val changedNetwork = lastNetwork != null && network != null && lastNetwork != network
        val restored = previous.online == false && online != false
        val epoch = previous.epoch + if (online != false && (restored || changedNetwork || reconnectPending)) 1 else 0
        if (online != false) {
            lastNetwork = network ?: lastNetwork
            reconnectPending = false
        }
        if (online != previous.online || epoch != previous.epoch) {
            mutable.value = NetworkState(online = online, epoch = epoch)
        }
    }
}

internal actual fun createNetworkMonitor(context: PlatformContext): NetworkMonitor =
    AndroidNetworkMonitor(context.androidContext)
