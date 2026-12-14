package com.mercury.yktwx.platform

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mercury.yktwx.LifeScannerResult
import com.mercury.yktwx.data.PlatformIntent
import com.mercury.yktwx.data.life.LifePaymentLaunch
import org.koin.core.Koin

interface AndroidAppKoinOwner {
    val appKoin: Koin
}

actual val LocalAppKoin: ProvidableCompositionLocal<Koin> = compositionLocalWithComputedDefaultOf {
    (LocalContext.currentValue.applicationContext as AndroidAppKoinOwner).appKoin
}

internal actual val platformAppModifier: Modifier = Modifier.semantics { testTagsAsResourceId = true }

@Composable
internal actual fun platformExitAction(): () -> Unit {
    val activity = LocalActivity.current
    return { activity?.finishAndRemoveTask() }
}

@Composable
internal actual fun currentPlatformContext(): PlatformContext {
    val context = LocalContext.current
    return remember(context) { PlatformContext(context) }
}

object AndroidPlatformUiHooks {
    var scannerLauncherProvider: (@Composable (Int, ScannerStyle, (LifeScannerResult?) -> Unit) -> (() -> Unit)?)? = null
    var paymentLauncherProvider: (@Composable ((Long, String?) -> Unit) -> (LifePaymentLaunch) -> Boolean)? = null
}

@Composable
actual fun platformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled, onBack)
}

@Composable
internal actual fun platformBlockDialogBack(enabled: Boolean) {
    NavigationBackHandler(state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = enabled, onBackCompleted = {})
}

actual fun platformShowToast(context: PlatformContext, message: String, long: Boolean) {
    Toast.makeText(context.androidContext, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

actual fun platformOpenUrl(context: PlatformContext, url: String, newTask: Boolean,
    onResult: (Boolean) -> Unit): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.androidContext.startActivity(intent)
        true
    } catch (error: Exception) {
        if (newTask && error !is ActivityNotFoundException && error !is SecurityException) throw error
        false
    }.also(onResult)
}

@Composable
actual fun platformRememberWechatLauncher(): (String, (Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    return { url, onResult ->
        val opened = try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.tencent.mm"))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        onResult(opened)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun platformScreenBrightness(enabled: Boolean, boost: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, boost, context, lifecycle) {
        val activity = context.findActivity()
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness ?: -1f
        val wasKeepingScreenOn =
            window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        fun restore() {
            if (window == null) return
            if (!wasKeepingScreenOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (boost) window.attributes = window.attributes.apply { screenBrightness = previousBrightness }
        }
        fun apply() {
            if (enabled && window != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!boost) return
                val original = if (previousBrightness >= 0f) {
                    previousBrightness
                } else {
                    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                }
                window.attributes = window.attributes.apply {
                    screenBrightness = maxOf(original, 0.65f).coerceAtMost(1f)
                }
            }
        }
        apply()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) apply()
            else if (enabled && event == Lifecycle.Event.ON_PAUSE) restore()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (enabled) restore()
        }
    }
}

@Composable
actual fun platformScreenshotReminder(active: Boolean, onScreenshot: () -> Unit) {
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestOnScreenshot = rememberUpdatedState(onScreenshot)
    DisposableEffect(active, activity, lifecycle) {
        var registered = false
        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Activity.ScreenCaptureCallback {
                if (registered && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    latestOnScreenshot.value()
                }
            }
        } else {
            null
        }
        fun stop() {
            if (registered && activity != null && callback != null) {
                registered = false
                runCatching { activity.unregisterScreenCaptureCallback(callback) }
            }
        }
        fun update() {
            if (
                active && activity != null && callback != null &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            ) {
                if (!registered) {
                    registered = runCatching {
                        activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
                    }.isSuccess
                }
            } else {
                stop()
            }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer)
        update()
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
        }
    }
}

@Composable
actual fun platformRememberPhotoPicker(onPicked: (String?) -> Unit): () -> Boolean {
    val currentCallback = rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        currentCallback.value(uri?.toString())
    }
    return {
        runCatching {
            launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            true
        }.getOrDefault(false)
    }
}

@Composable
actual fun platformRememberLocationPermission(onResult: (Boolean, Boolean) -> Unit): (Boolean) -> Unit {
    val currentCallback = rememberUpdatedState(onResult)
    val activity = LocalActivity.current
    val context = LocalContext.current
    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = permissions.any { result[it] == true }
        val blocked = !granted && activity != null && permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        currentCallback.value(granted, blocked)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        currentCallback.value(platformHasLocationPermission(PlatformContext(context)), false)
    }
    return { openSettings ->
        if (openSettings) settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        else launcher.launch(permissions)
    }
}

actual fun platformHasLocationPermission(context: PlatformContext): Boolean {
    val ctx = context.androidContext
    return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
}

actual fun platformOpenAppSettings(context: PlatformContext): Boolean {
    return runCatching {
        val ctx = context.androidContext
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)
}

@Composable
actual fun platformRememberUpdateLauncher(
    onAuthReturned: () -> Unit,
    onInstallReturned: (Int) -> Unit,
): Pair<(PlatformIntent) -> Unit, (PlatformIntent) -> Unit> {
    val authCb = rememberUpdatedState(onAuthReturned)
    val installCb = rememberUpdatedState(onInstallReturned)
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        authCb.value()
    }
    val installLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        installCb.value(result.resultCode)
    }
    val dispatch: (PlatformIntent) -> Unit = { intent ->
        if (intent.action == Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES) authLauncher.launch(intent)
        else installLauncher.launch(intent)
    }
    return ({ intent: PlatformIntent -> authLauncher.launch(intent) }) to dispatch
}

@Composable
actual fun platformRememberExternalPaymentLauncher(
    onResult: (Long, String?) -> Unit,
): (LifePaymentLaunch) -> Boolean {
    return AndroidPlatformUiHooks.paymentLauncherProvider?.invoke(onResult) ?: { false }
}

@Composable
actual fun platformRememberScannerLauncher(
    transitionStyle: Int,
    appearance: ScannerStyle,
    onScanned: (LifeScannerResult?) -> Unit,
): (() -> Unit)? {
    return AndroidPlatformUiHooks.scannerLauncherProvider?.invoke(transitionStyle, appearance, onScanned)
}
