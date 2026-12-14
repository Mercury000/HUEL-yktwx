package com.mercury.yktwx.ui.nav

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.nav.core.NavCornerClipMode
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.NavTransitionCorners
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.nav.transition.navDirectionalTransition
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition
import top.yukonga.miuix.kmp.nav.transition.navTransitionSource
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalInNavDisplay = staticCompositionLocalOf { false }

@Composable
internal fun Modifier.appNavTransitionSource(
    route: NavKey,
    cornerRadius: Dp = 16.dp,
    containerColor: Color = Color.Unspecified,
    corners: NavTransitionCorners = NavTransitionCorners(cornerRadius),
    shape: Shape? = null,
    sourceKey: String? = null,
): Modifier = if (LocalInNavDisplay.current) {
    navTransitionSource(
        route = route,
        cornerRadius = cornerRadius,
        containerColor = containerColor,
        corners = corners,
        shape = shape,
        sourceKey = sourceKey,
    )
} else {
    this
}

internal fun miuixNavigationTransition(style: Int): NavTransition =
    when (style) {
        2 -> NavTransitions.Expansion
        1 -> CrossActivityTransition
        else -> NavTransitions.MiuixDefault
    }

/**
 * Reveal a device route that is already presented by ScannerActivity or by state restoration
 * without a second visible entry animation. Returning from the device page still uses the
 * selected page motion and back gestures.
 */
private val ScannerArrivalTransition: NavTransition = navGraphicsTransition(
    opaqueDepth = 1f,
    scrim = { 0f },
) {}

internal fun scannerNavigationTransition(pageTransition: NavTransition): NavTransition =
    navDirectionalTransition(push = ScannerArrivalTransition, pop = pageTransition, predictivePop = pageTransition)

/** Match the demo's effects for its Miuix and AOSP styles. */
@Composable
internal fun rememberMiuixNavigationEffects(wideScreen: Boolean = false, transitionStyle: Int = 0): NavDisplayEffects {
    val cornerRadius = if (wideScreen) 0.dp else rememberNavSystemCornerRadius()
    val backdropColor = MiuixTheme.colorScheme.surface
    val isAosp = transitionStyle == 1
    val dark = isSystemInDarkTheme()
    return remember(cornerRadius, backdropColor, isAosp, dark) {
        NavDisplayEffects(
            cornerClipRadius = if (isAosp && cornerRadius <= 0.dp) 32.dp else cornerRadius,
            cornerClipMode = if (isAosp) NavCornerClipMode.All else NavCornerClipMode.Leading,
            dimAmount = if (isAosp) { if (dark) 0.8f else 0.2f } else 0.5f,
            backdropColor = backdropColor,
        )
    }
}
