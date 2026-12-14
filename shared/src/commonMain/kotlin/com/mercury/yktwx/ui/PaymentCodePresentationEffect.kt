package com.mercury.yktwx.ui

import androidx.compose.runtime.Composable
import com.mercury.yktwx.platform.platformScreenBrightness

@Composable
internal fun PaymentCodePresentationEffect(enabled: Boolean, increaseBrightness: Boolean = true) {
    platformScreenBrightness(enabled, increaseBrightness)
}
