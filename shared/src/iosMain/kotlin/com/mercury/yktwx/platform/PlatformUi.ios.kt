package com.mercury.yktwx.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mercury.yktwx.LifeScannerResult
import com.mercury.yktwx.data.PlatformIntent
import com.mercury.yktwx.data.life.LifePaymentLaunch
import com.mercury.yktwx.data.life.unionPayResult
import org.koin.core.Koin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.Foundation.NSData
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationUserDidTakeScreenshotNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImageOrientation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UILabel
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import platform.darwin.dispatch_time
import platform.posix.memcpy

actual val LocalAppKoin: ProvidableCompositionLocal<Koin> = staticCompositionLocalOf {
    error("LocalAppKoin not provided")
}

internal actual val platformAppModifier: Modifier = Modifier

@Composable
internal actual fun platformExitAction(): () -> Unit = {}

@Composable
internal actual fun currentPlatformContext(): PlatformContext = LocalAppKoin.current.get()

private const val TOAST_VIEW_TAG = 918273L

private fun findKeyWindow(): UIWindow? {
    val windowScenes = UIApplication.sharedApplication.connectedScenes.mapNotNull { it as? UIWindowScene }
    val activeScene = windowScenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive }
        ?: windowScenes.firstOrNull()
    val windows = activeScene?.windows?.mapNotNull { it as? UIWindow }.orEmpty()
    return windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull()
}

private fun topViewController(): UIViewController? {
    var vc = findKeyWindow()?.rootViewController ?: return null
    while (true) {
        val next = vc.presentedViewController ?: break
        vc = next
    }
    return vc
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
actual fun platformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.compose.ui.backhandler.BackHandler(enabled, onBack)
}

@Composable
internal actual fun platformBlockDialogBack(enabled: Boolean) {
    platformBackHandler(enabled) {}
}

@OptIn(ExperimentalForeignApi::class)
actual fun platformShowToast(context: PlatformContext, message: String, long: Boolean) {
    if (message.isBlank()) return
    dispatch_async(dispatch_get_main_queue()) {
        val window = findKeyWindow() ?: return@dispatch_async
        window.viewWithTag(TOAST_VIEW_TAG)?.removeFromSuperview()
        val (windowW, windowH) = window.bounds.useContents { size.width to size.height }
        val bottomInset = window.safeAreaInsets.useContents { bottom }
        val maxLabelWidth = (windowW - 64.0).coerceAtLeast(120.0)
        val label = UILabel(frame = CGRectMake(0.0, 0.0, maxLabelWidth, 0.0)).apply {
            text = message
            textColor = UIColor.whiteColor
            font = UIFont.systemFontOfSize(14.0)
            numberOfLines = 0
            textAlignment = NSTextAlignmentCenter
        }
        val (textW, textH) = label.sizeThatFits(CGSizeMake(maxLabelWidth, 240.0)).useContents { width to height }
        val padH = 18.0
        val padV = 10.0
        val pillW = (textW + padH * 2.0).coerceAtMost(windowW - 32.0)
        val pillH = textH + padV * 2.0
        val originX = (windowW - pillW) / 2.0
        val originY = (windowH - bottomInset - pillH - 64.0).coerceAtLeast(64.0)
        label.setFrame(CGRectMake(padH, padV, pillW - padH * 2.0, textH))
        val pill = UIView(frame = CGRectMake(originX, originY, pillW, pillH)).apply {
            tag = TOAST_VIEW_TAG
            backgroundColor = UIColor.colorWithWhite(0.12, alpha = 0.88)
            layer.cornerRadius = (pillH / 2.0).coerceAtMost(20.0)
            clipsToBounds = true
            setUserInteractionEnabled(false)
            alpha = 0.0
            addSubview(label)
        }
        window.addSubview(pill)
        UIView.animateWithDuration(0.2, animations = { pill.alpha = 1.0 })
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, if (long) 3_500_000_000L else 2_200_000_000L), dispatch_get_main_queue()) {
            UIView.animateWithDuration(
                duration = 0.25,
                animations = { pill.alpha = 0.0 },
                completion = { _ -> pill.removeFromSuperview() },
            )
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
actual fun platformOpenUrl(context: PlatformContext, url: String, newTask: Boolean,
    onResult: (Boolean) -> Unit): Boolean {
    val nsUrl = NSURL.URLWithString(url) ?: return false.also(onResult)
    val scheme = nsUrl.scheme?.lowercase().orEmpty()
    val isStandard = scheme == "http" || scheme == "https" || scheme == "app-settings"
    fun openOnMainThread(): Boolean {
        val app = UIApplication.sharedApplication
        if (!isStandard && !app.canOpenURL(nsUrl)) return false.also(onResult)
        app.openURL(nsUrl, options = emptyMap<Any?, Any>(), completionHandler = onResult)
        return true
    }
    if (NSThread.isMainThread()) return openOnMainThread()
    var opened = false
    dispatch_sync(dispatch_get_main_queue()) {
        opened = openOnMainThread()
    }
    return opened
}

@Composable
actual fun platformRememberWechatLauncher(): (String, (Boolean) -> Unit) -> Unit =
    { url, onResult -> platformOpenUrl(PlatformContext(), url, onResult = onResult) }

@Composable
actual fun platformScreenBrightness(enabled: Boolean, boost: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, boost, lifecycle) {
        val screen = UIScreen.mainScreen
        var previous = screen.brightness
        val app = UIApplication.sharedApplication
        var wasIdleTimerDisabled = app.idleTimerDisabled
        var applied = false
        fun restore() {
            if (!applied) return
            applied = false
            if (boost) screen.brightness = previous
            app.idleTimerDisabled = wasIdleTimerDisabled
        }
        fun apply() {
            if (enabled && !applied && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                previous = screen.brightness
                wasIdleTimerDisabled = app.idleTimerDisabled
                applied = true
                app.idleTimerDisabled = true
                if (boost) screen.brightness = maxOf(previous, 0.65)
            }
        }
        apply()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) apply()
            else if (event == Lifecycle.Event.ON_PAUSE) restore()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            restore()
        }
    }
}

@Composable
actual fun platformScreenshotReminder(active: Boolean, onScreenshot: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentCallback = rememberUpdatedState(onScreenshot)
    DisposableEffect(active, lifecycle) {
        var observer: Any? = null
        fun stop() {
            observer?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
            observer = null
        }
        fun update() {
            if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                if (observer == null) {
                    observer = NSNotificationCenter.defaultCenter.addObserverForName(
                        name = UIApplicationUserDidTakeScreenshotNotification,
                        `object` = null,
                        queue = null,
                    ) { _ ->
                        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            currentCallback.value()
                        }
                    }
                }
            } else {
                stop()
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(lifecycleObserver)
        update()
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            stop()
        }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun avatarJpeg(image: UIImage): ByteArray = autoreleasepool {
    val thumbnail = requireNotNull(image.imageByPreparingThumbnailOfSize(CGSizeMake(2048.0, 2048.0)))
    val normalized = if (thumbnail.imageOrientation == UIImageOrientation.UIImageOrientationUp) thumbnail else {
        val (width, height) = thumbnail.size.useContents { width to height }
        require(width > 0 && height > 0)
        UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), true, 1.0)
        try {
            thumbnail.drawInRect(CGRectMake(0.0, 0.0, width, height))
            requireNotNull(UIGraphicsGetImageFromCurrentImageContext())
        } finally {
            UIGraphicsEndImageContext()
        }
    }
    val jpeg: NSData = requireNotNull(UIImageJPEGRepresentation(normalized, 0.92))
    require(jpeg.length in 1uL..20_971_520uL)
    ByteArray(jpeg.length.toInt()).also { bytes ->
        bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), jpeg.bytes, jpeg.length) }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun platformRememberPhotoPicker(onPicked: (String?) -> Unit): () -> Boolean {
    val cb = rememberUpdatedState(onPicked)
    val dirs = remember { createAppDirectories(PlatformContext()) }
    val scope = rememberCoroutineScope()
    val pickerDelegate = remember(dirs, scope) {
        object : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
            var processing: Job? = null

            override fun imagePickerController(
                picker: UIImagePickerController,
                didFinishPickingMediaWithInfo: Map<Any?, *>,
            ) {
                val rawImage = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
                picker.dismissViewControllerAnimated(true, completion = null)
                if (rawImage == null) {
                    cb.value(null)
                    return
                }
                processing = scope.launch {
                    val path = dirs.cacheDir.resolve("picked_avatar_${randomUuid()}.jpg")
                    var delivered = false
                    try {
                        val bytes = withContext(Dispatchers.Default) { avatarJpeg(rawImage) }
                        withContext(Dispatchers.IO) { dirs.writeBytesAtomic(path, bytes) { ensureActive() } }
                        delivered = true
                        cb.value("file://$path")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (delivered) throw error
                        cb.value(null)
                    } finally {
                        if (!delivered) withContext(NonCancellable + Dispatchers.IO) { dirs.deleteQuietly(path) }
                    }
                }
            }

            override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
                picker.dismissViewControllerAnimated(true, completion = null)
                cb.value(null)
            }
        }
    }
    return {
        val presenter = topViewController()
        if (pickerDelegate.processing?.isActive == true || presenter == null ||
            !UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary)) {
            false
        } else {
            val picker = UIImagePickerController().apply {
                sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
                allowsEditing = false
                delegate = pickerDelegate
            }
            presenter.presentViewController(picker, animated = true, completion = null)
            true
        }
    }
}

@Composable
actual fun platformRememberLocationPermission(onResult: (Boolean, Boolean) -> Unit): (Boolean) -> Unit {
    val cb = rememberUpdatedState(onResult)
    val holder = remember {
        object {
            val manager = CLLocationManager()
            var waiting = false
            var inSettings = false
            val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
                override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                    if (!waiting) return
                    val status = manager.authorizationStatus
                    if (status == kCLAuthorizationStatusNotDetermined) return
                    waiting = false
                    val granted = status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways
                    cb.value(granted, !granted)
                }
            }

            init {
                manager.delegate = delegate
            }
        }
    }
    DisposableEffect(holder) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, null) {
            if (holder.inSettings) {
                holder.inSettings = false
                val granted = platformHasLocationPermission(PlatformContext())
                cb.value(granted, !granted)
            }
        }
        onDispose {
            center.removeObserver(observer)
            holder.inSettings = false
            holder.waiting = false
            holder.manager.delegate = null
        }
    }
    return { openSettings ->
        val status = holder.manager.authorizationStatus
        if (openSettings) {
            holder.inSettings = true
            val settings = NSURL.URLWithString(UIApplicationOpenSettingsURLString)
            if (settings == null) {
                holder.inSettings = false
                cb.value(false, true)
            } else UIApplication.sharedApplication.openURL(settings, options = emptyMap<Any?, Any>()) { opened ->
                if (!opened && holder.inSettings) {
                    holder.inSettings = false
                    cb.value(false, true)
                }
            }
        } else if (status == kCLAuthorizationStatusNotDetermined) {
            holder.waiting = true
            holder.manager.requestWhenInUseAuthorization()
        } else {
            val granted = status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways
            cb.value(granted, !granted)
        }
    }
}

actual fun platformHasLocationPermission(context: PlatformContext): Boolean {
    val status = CLLocationManager().authorizationStatus
    return status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways
}

actual fun platformOpenAppSettings(context: PlatformContext): Boolean {
    return platformOpenUrl(context, UIApplicationOpenSettingsURLString)
}

@Composable
actual fun platformRememberUpdateLauncher(
    onAuthReturned: () -> Unit,
    onInstallReturned: (Int) -> Unit,
): Pair<(PlatformIntent) -> Unit, (PlatformIntent) -> Unit> {
    val context = currentPlatformContext()
    val open: (PlatformIntent) -> Unit = { intent ->
        platformOpenUrl(context, intent.url) { opened ->
            if (!opened) platformShowToast(context, "无法打开下载页面，请稍后重试", long = true)
        }
    }
    return open to open
}

@Composable
actual fun platformRememberExternalPaymentLauncher(
    onResult: (Long, String?) -> Unit,
): (LifePaymentLaunch) -> Boolean {
    val cb = rememberUpdatedState(onResult)
    val pendingToken = remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            val token = pendingToken.value
            pendingToken.value = null
            token?.let(IosPayments::cancel)
        }
    }
    return { request ->
        if (pendingToken.value != null) false else {
            val token = randomUuid()
            pendingToken.value = token
            val launched = IosPayments.launch(token, request.method, request.payload, object : IosPaymentCallback {
                override fun onResult(status: String?) {
                    if (pendingToken.value != token) return
                    pendingToken.value = null
                    val result = if (request.method == "52" && status != "launch_failed") unionPayResult(status) else status
                    cb.value(request.id, result)
                }
            })
            if (!launched) pendingToken.value = null
            launched
        }
    }
}

@Composable
actual fun platformRememberScannerLauncher(
    transitionStyle: Int,
    appearance: ScannerStyle,
    onScanned: (LifeScannerResult?) -> Unit,
): (() -> Unit)? = null
