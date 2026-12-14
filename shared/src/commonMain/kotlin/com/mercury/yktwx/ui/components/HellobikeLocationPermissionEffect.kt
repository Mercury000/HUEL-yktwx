package com.mercury.yktwx.ui.components

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.mercury.yktwx.HellobikeViewModel
import com.mercury.yktwx.platform.currentPlatformContext
import com.mercury.yktwx.platform.platformHasLocationPermission
import com.mercury.yktwx.platform.platformRememberLocationPermission

@Composable
internal fun HellobikeLocationPermissionEffect(requestId: Long?, enabled: Boolean, model: HellobikeViewModel) {
    val context = currentPlatformContext()
    var pendingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var resultGranted by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var resultBlocked by rememberSaveable { mutableStateOf(false) }
    val launcher = platformRememberLocationPermission { granted, blocked ->
        resultGranted = granted
        resultBlocked = blocked
    }
    LaunchedEffect(enabled, resultGranted) {
        val id = pendingId
        val permissionGranted = resultGranted
        if (enabled && id != null && permissionGranted != null) {
            pendingId = null; resultGranted = null
            model.locationPermissionReturned(id, permissionGranted, resultBlocked)
        }
    }
    LaunchedEffect(requestId, enabled, pendingId, resultGranted) {
        if (requestId != null && enabled && pendingId == null && resultGranted == null && model.claimLocationPermission(requestId)) {
            pendingId = requestId
            if (platformHasLocationPermission(context)) { resultGranted = true; resultBlocked = false }
            else launcher(model.locationSettingsOpening(requestId))
        }
    }
}
