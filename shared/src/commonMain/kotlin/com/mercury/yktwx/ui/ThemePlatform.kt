package com.mercury.yktwx.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

internal val LocalAppDarkTheme = staticCompositionLocalOf<Boolean?> { null }

@Composable
internal fun appIsDarkTheme(): Boolean = LocalAppDarkTheme.current ?: isSystemInDarkTheme()

@Composable
internal expect fun platformThemeContent(
    colorSchemeMode: ColorSchemeMode,
    content: @Composable () -> Unit,
)
