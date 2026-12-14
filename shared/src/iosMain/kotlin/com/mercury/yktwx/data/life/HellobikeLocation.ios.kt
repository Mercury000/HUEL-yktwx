package com.mercury.yktwx.data.life

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.platform.monotonicMillis
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusRestricted
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalForeignApi::class)
private class IosHellobikeLocation : HellobikeLocationService {
    override suspend fun current(): HellobikePosition = withContext(Dispatchers.Main) {
        val manager = CLLocationManager()
        val status = manager.authorizationStatus
        if (status != kCLAuthorizationStatusAuthorizedWhenInUse && status != kCLAuthorizationStatusAuthorizedAlways) {
            throw HellobikeLocationPermissionRequired()
        }
        if (!CLLocationManager.locationServicesEnabled()) {
            throw HellobikeException("请打开手机定位后重试")
        }
        withTimeoutOrNull(20_000L) {
            suspendCancellableCoroutine { continuation ->
                var retainedDelegate: CLLocationManagerDelegateProtocol? = null
                fun release() {
                    manager.stopUpdatingLocation()
                    manager.delegate = null
                    retainedDelegate = null
                }
                val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
                    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                        val updated = manager.authorizationStatus
                        if (updated == kCLAuthorizationStatusDenied || updated == kCLAuthorizationStatusRestricted) {
                            release()
                            if (continuation.isActive) continuation.resumeWithException(HellobikeLocationPermissionRequired())
                        }
                    }

                    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
                        val loc = didUpdateLocations.lastOrNull() as? CLLocation ?: return
                        release()
                        val (rawLat, rawLng) = loc.coordinate.useContents { latitude to longitude }
                        if (!continuation.isActive) return
                        val ageMillis = currentTimeMillis() - (loc.timestamp.timeIntervalSince1970 * 1000).toLong()
                        val position = HellobikePosition(rawLat, rawLng, loc.horizontalAccuracy.toFloat(), monotonicMillis() - ageMillis)
                        if (position.fresh(monotonicMillis())) {
                            val (lat, lng) = HellobikeCoordinates.toGcj02(rawLat, rawLng)
                            continuation.resume(position.copy(lat = lat, lng = lng))
                        } else {
                            continuation.resumeWithException(HellobikeException("手机未返回位置或获取位置超时"))
                        }
                    }

                    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
                        release()
                        if (continuation.isActive) {
                            continuation.resumeWithException(HellobikeException("手机未返回位置或获取位置超时"))
                        }
                    }
                }
                retainedDelegate = delegate
                manager.desiredAccuracy = kCLLocationAccuracyBest
                manager.delegate = delegate
                continuation.invokeOnCancellation {
                    release()
                }
                if (continuation.isActive) manager.requestLocation()
            }
        } ?: throw HellobikeException("手机未返回位置或获取位置超时")
    }
}

actual fun createHellobikeLocationService(context: PlatformContext): HellobikeLocationService =
    IosHellobikeLocation()
