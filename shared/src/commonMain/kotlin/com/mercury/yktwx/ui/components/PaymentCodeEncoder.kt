package com.mercury.yktwx.ui.components

import androidx.compose.ui.graphics.ImageBitmap

enum class PaymentCodeFormat { QR_CODE, CODE_128 }

internal expect fun renderPaymentCodeBitmap(
    code: String,
    format: PaymentCodeFormat,
    width: Int,
    height: Int,
): ImageBitmap?
