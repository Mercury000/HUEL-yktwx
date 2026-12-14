package com.mercury.yktwx.data.life

import com.mercury.yktwx.platform.PlatformContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

expect fun createHellobikeLocationService(context: PlatformContext): HellobikeLocationService

internal object HellobikeCoordinates {
    /** WGS84 -> GCJ-02 conversion used by the official H5. */
    fun toGcj02(lat: Double, lng: Double): Pair<Double, Double> {
        if (lng !in 72.004..137.8347 || lat !in .8293..55.8271) return lat to lng
        val x = lng - 105
        val y = lat - 35
        var dLat = -100 + 2 * x + 3 * y + .2 * y * y + .1 * x * y + .2 * sqrt(abs(x))
        dLat += (20 * sin(6 * x * PI) + 20 * sin(2 * x * PI)) * 2 / 3
        dLat += (20 * sin(y * PI) + 40 * sin(y / 3 * PI)) * 2 / 3
        dLat += (160 * sin(y / 12 * PI) + 320 * sin(y * PI / 30)) * 2 / 3
        var dLng = 300 + x + 2 * y + .1 * x * x + .1 * x * y + .1 * sqrt(abs(x))
        dLng += (20 * sin(6 * x * PI) + 20 * sin(2 * x * PI)) * 2 / 3
        dLng += (20 * sin(x * PI) + 40 * sin(x / 3 * PI)) * 2 / 3
        dLng += (150 * sin(x / 12 * PI) + 300 * sin(x / 30 * PI)) * 2 / 3
        val rad = lat / 180 * PI
        val ee = .00669342162296594323
        val a = 6378245.0
        val magic = 1 - ee * sin(rad).pow(2)
        val root = sqrt(magic)
        return lat + dLat * 180 / (a * (1 - ee) / (magic * root) * PI) to
            lng + dLng * 180 / (a / root * cos(rad) * PI)
    }

    fun distance(a: HellobikePosition, b: HellobikePosition): Double {
        val lat = (b.lat - a.lat) * PI / 180
        val lng = (b.lng - a.lng) * PI / 180
        val h = sin(lat / 2).pow(2) + cos(a.lat * PI / 180) * cos(b.lat * PI / 180) * sin(lng / 2).pow(2)
        return 6_371_000 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}
