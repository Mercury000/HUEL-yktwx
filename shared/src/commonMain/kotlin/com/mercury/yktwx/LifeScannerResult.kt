package com.mercury.yktwx

import androidx.compose.runtime.saveable.Saver
import com.mercury.yktwx.data.life.DeviceScanRoute
import com.mercury.yktwx.data.life.LifeProvider
import com.mercury.yktwx.data.life.UnifiedDeviceCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LifeScannerResult(val raw: String, val manualProvider: LifeProvider? = null) {
    fun route(): DeviceScanRoute? = if (manualProvider == null) UnifiedDeviceCode.identify(raw)
        else UnifiedDeviceCode.identifyManual(raw, manualProvider)

    companion object {
        internal val StateSaver = Saver<LifeScannerResult?, String>(
            save = { it?.let { result -> Json.encodeToString(result) } ?: "" },
            restore = { runCatching { Json.decodeFromString<LifeScannerResult>(it) }.getOrNull() },
        )
    }
}
