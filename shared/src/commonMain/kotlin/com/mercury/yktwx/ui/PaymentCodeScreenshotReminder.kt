package com.mercury.yktwx.ui

import androidx.compose.runtime.Composable
import com.mercury.yktwx.platform.platformScreenshotReminder

@Composable
internal fun PaymentCodeScreenshotEffect(enabled: Boolean, onScreenshot: () -> Unit) {
    platformScreenshotReminder(active = enabled, onScreenshot = onScreenshot)
}
