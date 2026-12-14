package com.mercury.yktwx.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

object AndroidDeviceScannerHost {
    var content: (@Composable (Boolean, (String) -> Unit, Modifier, Boolean, (() -> Unit)?, Boolean) -> Unit)? = null
}

@Composable
internal actual fun DeviceScanner(
    active: Boolean,
    onScanned: (String) -> Unit,
    modifier: Modifier,
    immersive: Boolean,
    onManualInput: (() -> Unit)?,
    recognitionStartAllowed: Boolean,
) {
    val host = AndroidDeviceScannerHost.content
    if (host != null) {
        host(active, onScanned, modifier, immersive, onManualInput, recognitionStartAllowed)
    } else {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (onManualInput != null) {
                Button(onClick = onManualInput) { Text("手动输入设备码") }
            } else {
                Text("相机扫码未就绪")
            }
        }
    }
}
