package com.mercury.yktwx.data.life

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.mercury.yktwx.platform.PlatformContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private class AndroidHellobikeLocation(context: Context) : HellobikeLocationService {
    private val app = context.applicationContext
    private val manager = app.getSystemService(LocationManager::class.java)

    override suspend fun current(): HellobikePosition {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            throw HellobikeLocationPermissionRequired()
        }
        val providers = manager.getProviders(true).filter {
            it in setOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER)
        }
        if (providers.isEmpty()) throw HellobikeException("请打开手机定位后重试")
        return withTimeoutOrNull(20_000) {
            supervisorScope {
                val candidates = providers.map { provider ->
                    async {
                        try { current(provider)?.validated() } catch (_: Exception) { null }
                    }
                }.toMutableList()
                try {
                    while (candidates.isNotEmpty()) {
                        val (task, location) = select<Pair<Deferred<HellobikePosition?>, HellobikePosition?>> {
                            candidates.forEach { task -> task.onAwait { task to it } }
                        }
                        candidates.remove(task)
                        if (location != null) return@supervisorScope location
                    }
                    null
                } finally {
                    candidates.forEach { it.cancel() }
                }
            }
        } ?: throw HellobikeException("手机未返回位置或获取位置超时")
    }

    private suspend fun current(provider: String): Location? = suspendCancellableCoroutine { continuation ->
        val cancellation = CancellationSignal()
        continuation.invokeOnCancellation { cancellation.cancel() }
        try {
            manager.getCurrentLocation(provider, cancellation, app.mainExecutor) { location ->
                if (continuation.isActive) continuation.resume(location)
            }
        } catch (e: Exception) {
            continuation.cancel(e)
        }
    }

    private fun Location.validated(): HellobikePosition? {
        val point = HellobikePosition(latitude, longitude, if (hasAccuracy()) accuracy else 0f, elapsedRealtimeNanos / 1_000_000)
        if (!point.fresh(SystemClock.elapsedRealtime())) return null
        val (lat, lng) = HellobikeCoordinates.toGcj02(latitude, longitude)
        return point.copy(lat = lat, lng = lng)
    }
}

actual fun createHellobikeLocationService(context: PlatformContext): HellobikeLocationService =
    AndroidHellobikeLocation(context.androidContext)
