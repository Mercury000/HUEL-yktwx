package com.mercury.yktwx.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import com.mercury.yktwx.platform.decodeImageBitmap
import com.mercury.yktwx.platform.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGInterpolationNone
import platform.CoreImage.CIFilter
import platform.CoreImage.filterWithName
import platform.Foundation.NSData
import platform.Foundation.setValue
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetCurrentContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy
import kotlin.math.floor
import kotlin.math.min

@OptIn(ExperimentalForeignApi::class)
internal actual fun renderPaymentCodeBitmap(
    code: String,
    format: PaymentCodeFormat,
    width: Int,
    height: Int,
): ImageBitmap? = runCatching {
    val filterName = when (format) {
        PaymentCodeFormat.QR_CODE -> "CIQRCodeGenerator"
        PaymentCodeFormat.CODE_128 -> "CICode128BarcodeGenerator"
    }
    val filter = CIFilter.filterWithName(filterName) ?: return null
    if (code.isEmpty()) return null
    filter.setValue(code.encodeToByteArray().toNSData(), forKey = "inputMessage")
    when (format) {
        PaymentCodeFormat.QR_CODE -> filter.setValue("L", forKey = "inputCorrectionLevel")
        PaymentCodeFormat.CODE_128 -> filter.setValue(0.0, forKey = "inputQuietSpace")
    }
    val output = filter.outputImage ?: return null
    val targetW = width.toDouble().coerceAtLeast(1.0)
    val targetH = height.toDouble().coerceAtLeast(1.0)
    val extentW = output.extent.useContents { size.width }.coerceAtLeast(1.0)
    val extentH = output.extent.useContents { size.height }.coerceAtLeast(1.0)
    val (drawX, drawY, drawW, drawH) = when (format) {
        PaymentCodeFormat.QR_CODE -> {
            val side = min(targetW, targetH)
            val builtInBorder = if (extentW.toInt() % 4 == 3) 1 else 0
            val scale = floor(side / (extentW + (4 - builtInBorder) * 2)).coerceAtLeast(1.0)
            val inner = extentW * scale
            listOf(floor((targetW - inner) / 2.0), floor((targetH - inner) / 2.0), inner, inner)
        }
        PaymentCodeFormat.CODE_128 -> {
            val scale = floor(targetW / (extentW + 12.0)).coerceAtLeast(1.0)
            val inner = extentW * scale
            listOf(floor((targetW - inner) / 2.0), 0.0, inner, targetH)
        }
    }
    val scaled = output.imageByApplyingTransform(CGAffineTransformMakeScale(drawW / extentW, drawH / extentH))
    val uiImage = UIImage.imageWithCIImage(scaled)
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(targetW, targetH), false, 1.0)
    val rendered = try {
        val ctx = UIGraphicsGetCurrentContext()
        if (ctx != null) {
            CGContextSetInterpolationQuality(ctx, kCGInterpolationNone)
        }
        uiImage.drawInRect(CGRectMake(drawX, drawY, drawW, drawH))
        UIGraphicsGetImageFromCurrentImageContext()
    } finally {
        UIGraphicsEndImageContext()
    } ?: return null
    val pngData: NSData = UIImagePNGRepresentation(rendered) ?: return null
    val bytes = ByteArray(pngData.length.toInt())
    if (bytes.isNotEmpty()) {
        bytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), pngData.bytes, pngData.length)
        }
    }
    decodeImageBitmap(bytes)
}.getOrNull()
