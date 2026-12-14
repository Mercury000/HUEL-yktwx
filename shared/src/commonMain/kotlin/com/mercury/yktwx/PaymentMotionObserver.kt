package com.mercury.yktwx

import com.mercury.yktwx.platform.PlatformContext

internal expect class PaymentMotionObserver(
    context: PlatformContext,
    onEvent: (PaymentTurnDetector.Event) -> Unit,
) {
    fun start(): Boolean
    fun stop()
}
