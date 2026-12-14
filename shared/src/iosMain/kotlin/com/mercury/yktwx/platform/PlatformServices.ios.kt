package com.mercury.yktwx.platform

import kotlin.concurrent.Volatile

interface IosClientIpProvider {
    fun clientIp(): String
}

object IosClientIp {
    @Volatile
    private var provider: IosClientIpProvider? = null

    fun install(value: IosClientIpProvider) {
        provider = value
    }

    internal fun read(): String = provider?.clientIp().orEmpty()
}

actual fun platformClientIp(): String = IosClientIp.read()
