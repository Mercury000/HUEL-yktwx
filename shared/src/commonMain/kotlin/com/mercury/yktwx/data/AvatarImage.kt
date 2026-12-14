package com.mercury.yktwx.data

import androidx.compose.ui.graphics.ImageBitmap
import com.mercury.yktwx.platform.encodeAvatarImage
import kotlin.math.min

data class AvatarCrop(val zoom: Float = 1f, val centerX: Float = .5f, val centerY: Float = .5f) {
    fun clamped(width: Int, height: Int): AvatarCrop {
        val scale = zoom.coerceIn(1f, 4f)
        val half = min(width, height) / scale / 2f
        return AvatarCrop(
            scale,
            centerX.coerceIn(half / width, 1f - half / width),
            centerY.coerceIn(half / height, 1f - half / height),
        )
    }

    fun transform(
        width: Int,
        height: Int,
        viewport: Float,
        panX: Float,
        panY: Float,
        zoomChange: Float,
        focusX: Float,
        focusY: Float,
    ): AvatarCrop {
        if (viewport <= 0f) return this
        val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
        val base = viewport / min(width, height)
        val dx = focusX - viewport / 2f
        val dy = focusY - viewport / 2f
        return AvatarCrop(
            nextZoom,
            centerX + (dx / (base * zoom) - (dx + panX) / (base * nextZoom)) / width,
            centerY + (dy / (base * zoom) - (dy + panY) / (base * nextZoom)) / height,
        ).clamped(width, height)
    }
}

internal object AvatarImage {
    fun encode(image: ImageBitmap, crop: AvatarCrop): ByteArray =
        encodeAvatarImage(image, crop, LocalAvatarStore.MaxBytes)
}
