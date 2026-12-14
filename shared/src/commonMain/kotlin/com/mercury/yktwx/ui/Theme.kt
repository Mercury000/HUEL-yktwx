package com.mercury.yktwx.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.mercury.yktwx.ui.components.InputFocusDismissalHost
import com.mercury.yktwx.ui.components.AppPressFeedbackHost
import com.mercury.yktwx.ui.components.AppAppearanceHost
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Persisted color mode values: 0 follows the system, 1 is light and 2 is dark. */
fun themeColorSchemeMode(themeMode: Int): ColorSchemeMode = when (themeMode) {
    1 -> ColorSchemeMode.Light
    2 -> ColorSchemeMode.Dark
    else -> ColorSchemeMode.System
}

@Composable
fun AppTheme(
    colorSchemeMode: ColorSchemeMode = ColorSchemeMode.System,
    accentMode: Int = 0,
    glassStyle: Boolean = false,
    content: @Composable () -> Unit
) {
    val actualMode = when (accentMode) {
        1 -> when (colorSchemeMode) {
            ColorSchemeMode.Light -> ColorSchemeMode.MonetLight
            ColorSchemeMode.Dark -> ColorSchemeMode.MonetDark
            else -> ColorSchemeMode.MonetSystem
        }
        else -> colorSchemeMode
    }
    val controller = remember(actualMode) { ThemeController(actualMode) }

    val explicitDark = when (actualMode) {
        ColorSchemeMode.Light, ColorSchemeMode.MonetLight -> false
        ColorSchemeMode.Dark, ColorSchemeMode.MonetDark -> true
        else -> null
    }
    CompositionLocalProvider(LocalAppDarkTheme provides explicitDark) {
        platformThemeContent(actualMode) {
            MiuixTheme(controller = controller) {
                AppAppearanceHost(glassStyle) {
                    AppPressFeedbackHost { InputFocusDismissalHost(content) }
                }
            }
        }
    }
}
