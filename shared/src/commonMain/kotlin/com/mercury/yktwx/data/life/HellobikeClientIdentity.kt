package com.mercury.yktwx.data.life

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.platformDefaultUserAgent
import com.mercury.yktwx.platform.randomUuid

internal interface HellobikeIdentityStore {
    fun read(): String?
    fun write(value: String)
}

internal expect fun createHellobikeIdentityStore(context: PlatformContext): HellobikeIdentityStore

/** Official 7.0.75 uses the device WebView UA and an independently persisted 32-character SSID. */
internal class HellobikeClientIdentity(private val context: PlatformContext) {
    private val agent by lazy { platformDefaultUserAgent(context) }
    private val store by lazy { createHellobikeIdentityStore(context) }
    private val sessionId by lazy {
        store.read()?.takeIf { it.matches(Regex("[a-f0-9]{32}")) }
            ?: randomUuid().replace("-", "").also { generated ->
                store.write(generated)
            }
    }
    fun userAgent(): String = agent
    fun ssid(): String = sessionId
}
