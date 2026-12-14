package com.mercury.yktwx.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

@Composable
internal actual fun platformThemeContent(
    colorSchemeMode: ColorSchemeMode,
    content: @Composable () -> Unit,
) {
    val currentConfig = LocalConfiguration.current
    val nightMode = when (colorSchemeMode) {
        ColorSchemeMode.Light, ColorSchemeMode.MonetLight -> Configuration.UI_MODE_NIGHT_NO
        ColorSchemeMode.Dark, ColorSchemeMode.MonetDark -> Configuration.UI_MODE_NIGHT_YES
        else -> null
    }
    val providedConfig = remember(currentConfig, nightMode) {
        if (nightMode == null) {
            currentConfig
        } else {
            Configuration(currentConfig).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
            }
        }
    }
    CompositionLocalProvider(LocalConfiguration provides providedConfig, content = content)
}
