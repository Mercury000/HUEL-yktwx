package com.mercury.yktwx.analytics

import android.content.Context
import com.mercury.yktwx.platform.PlatformContext

internal class UmengAnalyticsBackend(@Suppress("UNUSED_PARAMETER") app: Context) : AnalyticsBackend {
    override fun initialize() = false
    override fun resume(context: PlatformContext) {}
    override fun pause(context: PlatformContext) {}
    override fun disable() {}
    override fun event(id: String, properties: Map<String, String>) {}
}
