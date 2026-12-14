package com.mercury.yktwx.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier
import com.mercury.yktwx.LifeScannerResult
import com.mercury.yktwx.data.PlatformIntent
import com.mercury.yktwx.data.life.LifePaymentLaunch
import org.koin.core.Koin

expect val LocalAppKoin: ProvidableCompositionLocal<Koin>

internal expect val platformAppModifier: Modifier

@Composable
internal expect fun platformExitAction(): () -> Unit

@Composable
internal expect fun currentPlatformContext(): PlatformContext

@Composable
expect fun platformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

@Composable
internal expect fun platformBlockDialogBack(enabled: Boolean)

expect fun platformShowToast(context: PlatformContext, message: String, long: Boolean = false)

expect fun platformOpenUrl(context: PlatformContext, url: String, newTask: Boolean = true,
    onResult: (Boolean) -> Unit = {}): Boolean

@Composable
expect fun platformRememberWechatLauncher(): (String, (Boolean) -> Unit) -> Unit

@Composable
expect fun platformScreenBrightness(enabled: Boolean, boost: Boolean)

@Composable
expect fun platformScreenshotReminder(active: Boolean, onScreenshot: () -> Unit)

@Composable
expect fun platformRememberPhotoPicker(onPicked: (String?) -> Unit): () -> Boolean

@Composable
expect fun platformRememberLocationPermission(onResult: (Boolean, Boolean) -> Unit): (Boolean) -> Unit

expect fun platformHasLocationPermission(context: PlatformContext): Boolean

expect fun platformOpenAppSettings(context: PlatformContext): Boolean

@Composable
expect fun platformRememberUpdateLauncher(
    onAuthReturned: () -> Unit,
    onInstallReturned: (Int) -> Unit,
): Pair<(PlatformIntent) -> Unit, (PlatformIntent) -> Unit>

@Composable
expect fun platformRememberExternalPaymentLauncher(
    onResult: (Long, String?) -> Unit,
): (LifePaymentLaunch) -> Boolean

data class ScannerStyle(val themeMode: Int, val accentMode: Int, val glassStyle: Boolean)

@Composable
expect fun platformRememberScannerLauncher(
    transitionStyle: Int,
    appearance: ScannerStyle,
    onScanned: (LifeScannerResult?) -> Unit,
): (() -> Unit)?

fun platformFormatDecimal(value: Double, decimals: Int = 2): String =
    if (value.isFinite()) PlatformDecimal.parse(value.toString()).setScale(decimals).toPlainString() else "0"

fun platformFormatInt2(value: Int): String = value.toString().padStart(2, '0')

fun platformFormatMoneyCents(cents: Long): String = platformFormatDecimal(cents / 100.0)

fun platformParseCentsOrNull(raw: String): Long? = runCatching {
    PlatformDecimal.parse(raw.trim()).setScale(2).toCentsExact()
}.getOrNull()

fun platformFormatYuanOrNull(raw: String): String? = PlatformDecimal.parseOrNull(raw)?.setScale(2)?.toPlainString()

fun platformFormatYuanExactOrNull(raw: String): String? {
    val value = PlatformDecimal.parseOrNull(raw) ?: return null
    return try {
        value.setScale(2, halfUp = false).toPlainString()
    } catch (_: ArithmeticException) {
        null
    }
}
