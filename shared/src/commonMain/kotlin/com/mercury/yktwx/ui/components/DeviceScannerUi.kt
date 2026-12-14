package com.mercury.yktwx.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as CanvasSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.roundToInt

fun Modifier.deviceScannerZoomGestures(
    enabled: Boolean,
    onScale: (Float) -> Unit,
    onQuickZoom: () -> Unit,
): Modifier =
    pointerInput(enabled, onQuickZoom) {
        if (enabled) detectTapGestures(onDoubleTap = { onQuickZoom() })
    }.pointerInput(enabled, onScale) {
        if (enabled) detectTransformGestures { _, _, factor, _ -> onScale(factor) }
    }

@Composable
fun ScannerSweep(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "device-scanner-sweep")
    val progress = transition.animateFloat(
        0f,
        1f,
        animationSpec = infiniteRepeatable(tween(2400, delayMillis = 400, easing = LinearEasing)),
        label = "device-scanner-sweep-progress",
    )
    val trail = 48.dp
    val line = 2.dp
    Box(modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.place(0, (constraints.maxHeight * progress.value - trail.toPx()).roundToInt())
                }
            }.fillMaxWidth().height(trail + line).graphicsLayer {
                alpha = minOf(progress.value * 10f, (1f - progress.value) * 10f, 1f).coerceAtLeast(0f)
            }.drawWithCache {
                val ink = Color(0xFF7CE2B0)
                val trailPx = trail.toPx()
                val linePx = line.toPx()
                val trailBrush = Brush.verticalGradient(
                    listOf(Color.Transparent, ink.copy(alpha = .12f)),
                    startY = 0f,
                    endY = trailPx,
                )
                val lineBrush = Brush.horizontalGradient(
                    listOf(Color.Transparent, ink.copy(alpha = .85f), Color.Transparent),
                )
                val trailSize = CanvasSize(size.width, trailPx)
                val lineSize = CanvasSize(size.width, linePx)
                onDrawBehind {
                    drawRect(trailBrush, size = trailSize)
                    drawRect(lineBrush, topLeft = Offset(0f, trailPx), size = lineSize)
                }
            },
        )
    }
}

@Composable
fun ScannerControls(
    flashAvailable: Boolean?,
    torch: Boolean,
    onTorch: () -> Unit,
    onManualInput: (() -> Unit)?,
    active: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        if (flashAvailable != false) {
            ScannerAction(
                label = if (torch) "关闭手电筒" else "手电筒",
                icon = AppIcons.Flashlight,
                onClick = onTorch,
                enabled = active && flashAvailable == true,
                modifier = if (flashAvailable == null) Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {} else Modifier,
            )
        }
        if (onManualInput != null) {
            ScannerAction("输入设备编号", AppIcons.Keyboard, onManualInput, active)
        }
    }
}

@Composable
private fun ScannerAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    ActionSurface(onClick, modifier = modifier, enabled = enabled, contentColor = Color(0xFFC8D2DE)) {
        Column(
            Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(icon, null, Modifier.size(24.dp), tint = Color(0xFFC8D2DE))
            Text(label, fontSize = 11.sp, color = Color(0xFFC8D2DE))
        }
    }
}
