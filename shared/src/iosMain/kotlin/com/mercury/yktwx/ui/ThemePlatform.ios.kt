package com.mercury.yktwx.ui

import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

@Composable
internal actual fun platformThemeContent(
    colorSchemeMode: ColorSchemeMode,
    content: @Composable () -> Unit,
) = content()
