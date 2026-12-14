package com.mercury.yktwx.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun DeviceScanner(
    active: Boolean,
    onScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    immersive: Boolean = false,
    onManualInput: (() -> Unit)? = null,
    recognitionStartAllowed: Boolean = true,
)
