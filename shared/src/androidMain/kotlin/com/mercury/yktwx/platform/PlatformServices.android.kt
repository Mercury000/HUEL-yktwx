package com.mercury.yktwx.platform

import java.net.Inet4Address
import java.net.NetworkInterface

actual fun platformClientIp(): String = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
        ?.hostAddress
        .orEmpty()
}.getOrDefault("")
