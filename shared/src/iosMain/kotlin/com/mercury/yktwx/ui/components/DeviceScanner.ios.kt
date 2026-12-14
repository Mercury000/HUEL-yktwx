package com.mercury.yktwx.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.monotonicMillis
import com.mercury.yktwx.platform.platformOpenAppSettings
import com.mercury.yktwx.ui.components.AppTextButton as TextButton
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import kotlinx.coroutines.delay
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureAutoFocusRangeRestrictionNear
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureInput
import platform.AVFoundation.AVCaptureFocusModeContinuousAutoFocus
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetHigh
import platform.AVFoundation.AVCaptureTorchModeOff
import platform.AVFoundation.AVCaptureTorchModeOn
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureVideoOrientation
import platform.AVFoundation.AVCaptureVideoOrientationPortrait
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.autoFocusRangeRestriction
import platform.AVFoundation.focusMode
import platform.AVFoundation.hasTorch
import platform.AVFoundation.isAutoFocusRangeRestrictionSupported
import platform.AVFoundation.isFocusModeSupported
import platform.AVFoundation.requestAccessForMediaType
import platform.AVFoundation.torchMode
import platform.AVFoundation.videoZoomFactor
import platform.CoreGraphics.CGRectMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIDetector
import platform.CoreImage.CIDetectorAccuracy
import platform.CoreImage.CIDetectorAccuracyHigh
import platform.CoreImage.CIDetectorTypeQRCode
import platform.CoreImage.CIImage
import platform.CoreImage.CIQRCodeFeature
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import platform.Foundation.NSNumber
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.Vision.VNBarcodeObservation
import platform.Vision.VNBarcodeSymbologyQR
import platform.Vision.VNDetectBarcodesRequest
import platform.Vision.VNImageRequestHandler
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import top.yukonga.miuix.kmp.basic.Text
import kotlin.concurrent.Volatile

@OptIn(ExperimentalForeignApi::class)
private class CameraPreviewView(
    private val previewLayer: AVCaptureVideoPreviewLayer,
) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    init {
        backgroundColor = UIColor.blackColor
        setUserInteractionEnabled(false)
        previewLayer.videoGravity = AVLayerVideoGravityResizeAspectFill
        layer.addSublayer(previewLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        CATransaction.commit()
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
@Composable
internal actual fun DeviceScanner(
    active: Boolean,
    onScanned: (String) -> Unit,
    modifier: Modifier,
    immersive: Boolean,
    onManualInput: (() -> Unit)?,
    recognitionStartAllowed: Boolean,
) {
    val currentOnScanned = rememberUpdatedState(onScanned)
    val currentAllowed = rememberUpdatedState(recognitionStartAllowed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var authStatus by remember { mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) }
    val granted = authStatus == AVAuthorizationStatusAuthorized
    var asked by rememberSaveable { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var previewReady by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var flashAvailable by remember { mutableStateOf<Boolean?>(null) }
    var captureDevice by remember { mutableStateOf<AVCaptureDevice?>(null) }
    val session = remember { AVCaptureSession() }
    val sessionQueue = remember { dispatch_queue_create("com.mercury.yktwx.scanner.session", null) }
    val videoQueue = remember { dispatch_queue_create("com.mercury.yktwx.scanner.video", null) }
    val ciContext = remember { CIContext.context() }
    val qrDetector = remember {
        CIDetector.detectorOfType(
            type = CIDetectorTypeQRCode,
            context = ciContext,
            options = mapOf<Any?, Any?>(CIDetectorAccuracy to CIDetectorAccuracyHigh),
        )
    }
    val cameraActive = granted && active && resumed
    val startCamera = cameraActive && cameraError == null
    val deliveryState = remember(startCamera, attempt) {
        object {
            var lastValue: String? = null
            var lastDeliveredAt: Long = 0L
            var lastFrameDecodeAt: Long = 0L
            @Volatile
            var recognition: Any? = null
            @Volatile
            var active: Boolean = false
        }
    }

    DisposableEffect(deliveryState, recognitionStartAllowed) {
        if (startCamera && recognitionStartAllowed) deliveryState.recognition = Any()
        onDispose { deliveryState.recognition = null }
    }

    fun deliverCandidate(raw: String) {
        if (!deliveryState.active || deliveryState.recognition == null || !currentAllowed.value || !resumed || !previewReady) return
        if (raw.isBlank()) return
        val now = monotonicMillis()
        if (deliveryState.lastValue == raw && now - deliveryState.lastDeliveredAt < 2_000L) return
        deliveryState.lastValue = raw
        deliveryState.lastDeliveredAt = now
        currentOnScanned.value(raw)
    }

    val delegate = remember(deliveryState) {
        object : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
            override fun captureOutput(
                output: AVCaptureOutput,
                didOutputMetadataObjects: List<*>,
                fromConnection: AVCaptureConnection,
            ) {
                if (!currentAllowed.value || !deliveryState.active) return
                val value = didOutputMetadataObjects
                    .filterIsInstance<AVMetadataMachineReadableCodeObject>()
                    .firstOrNull { !it.stringValue.isNullOrBlank() }
                    ?.stringValue
                if (value != null) {
                    deliverCandidate(value)
                }
            }
        }
    }

    val videoDelegate = remember(deliveryState) {
        object : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
            override fun captureOutput(
                output: AVCaptureOutput,
                didOutputSampleBuffer: CMSampleBufferRef?,
                fromConnection: AVCaptureConnection,
            ) {
                val recognition = deliveryState.recognition ?: return
                if (!deliveryState.active || didOutputSampleBuffer == null) return
                val now = monotonicMillis()
                if (now - deliveryState.lastFrameDecodeAt < 180L) return
                deliveryState.lastFrameDecodeAt = now
                val decoded = autoreleasepool {
                    val pixelBuffer = CMSampleBufferGetImageBuffer(didOutputSampleBuffer) ?: return@autoreleasepool null
                    val visionResult = runCatching {
                        val request = VNDetectBarcodesRequest()
                        request.symbologies = listOf(VNBarcodeSymbologyQR)
                        val handler = VNImageRequestHandler(cVPixelBuffer = pixelBuffer, options = emptyMap<Any?, Any>())
                        if (handler.performRequests(listOf(request), error = null)) {
                            request.results
                                ?.filterIsInstance<VNBarcodeObservation>()
                                ?.firstOrNull { !it.payloadStringValue.isNullOrBlank() }
                                ?.payloadStringValue
                        } else {
                            null
                        }
                    }.getOrNull()
                    if (visionResult != null) return@autoreleasepool visionResult
                    val detector = qrDetector ?: return@autoreleasepool null
                    val rawImage = CIImage.imageWithCVPixelBuffer(pixelBuffer)
                    for (orientation in intArrayOf(6, 1, 8, 3)) {
                        val result = detector.featuresInImage(rawImage.imageByApplyingOrientation(orientation))
                            .filterIsInstance<CIQRCodeFeature>()
                            .firstOrNull { !it.messageString.isNullOrBlank() }
                            ?.messageString
                        if (result != null) return@autoreleasepool result
                    }
                    null
                }
                if (decoded != null) {
                    dispatch_async(dispatch_get_main_queue()) {
                        if (deliveryState.recognition === recognition) deliverCandidate(decoded)
                    }
                }
            }
        }
    }

    fun requestCameraAccess() {
        asked = true
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { ok ->
            dispatch_async(dispatch_get_main_queue()) {
                authStatus = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
                if (!ok) cameraError = null
            }
        }
    }

    LaunchedEffect(active, authStatus) {
        if (active && authStatus == AVAuthorizationStatusNotDetermined && !asked) {
            requestCameraAccess()
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_RESUME) {
                authStatus = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(cameraActive, attempt, previewReady, cameraError) {
        if (cameraActive && !previewReady && cameraError == null) {
            delay(8_000L)
            if (!previewReady && cameraError == null) {
                cameraError = "相机启动超时，请重试或输入设备编号"
            }
        }
    }

    fun applyZoom(targetFactor: Double) {
        val device = captureDevice ?: return
        if (!targetFactor.isFinite() || targetFactor <= 0.0) return
        val maxZoom = device.activeFormat.videoMaxZoomFactor.takeIf { it.isFinite() && it >= 1.0 } ?: 1.0
        val clamped = targetFactor.coerceIn(1.0, maxZoom)
        if (device.lockForConfiguration(null)) {
            device.videoZoomFactor = clamped
            device.unlockForConfiguration()
        }
    }

    LaunchedEffect(cameraActive, torch, captureDevice) {
        val device = captureDevice ?: return@LaunchedEffect
        if (!device.hasTorch) return@LaunchedEffect
        if (device.lockForConfiguration(null)) {
            device.torchMode = if (cameraActive && torch) AVCaptureTorchModeOn else AVCaptureTorchModeOff
            device.unlockForConfiguration()
        }
    }

    DisposableEffect(deliveryState) {
        fun resetSession() {
            if (session.isRunning()) session.stopRunning()
            session.beginConfiguration()
            try {
                session.outputs.filterIsInstance<AVCaptureOutput>().forEach { session.removeOutput(it) }
                session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
            } finally {
                session.commitConfiguration()
            }
        }
        previewReady = false
        captureDevice = null
        flashAvailable = null
        if (startCamera) {
            deliveryState.active = true
            dispatch_async(sessionQueue) {
                if (!deliveryState.active) return@dispatch_async
                val setupOk = runCatching {
                    val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
                        ?: return@runCatching false
                    if (device.lockForConfiguration(null)) {
                        if (device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus)) {
                            device.focusMode = AVCaptureFocusModeContinuousAutoFocus
                        }
                        if (device.isAutoFocusRangeRestrictionSupported()) {
                            device.autoFocusRangeRestriction = AVCaptureAutoFocusRangeRestrictionNear
                        }
                        device.unlockForConfiguration()
                    }
                    val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
                        ?: return@runCatching false
                    var metadata: AVCaptureMetadataOutput? = null
                    var videoEnabled = false
                    session.beginConfiguration()
                    try {
                        if (session.canSetSessionPreset(AVCaptureSessionPresetHigh)) {
                            session.sessionPreset = AVCaptureSessionPresetHigh
                        }
                        if (!session.canAddInput(input)) return@runCatching false
                        session.addInput(input)
                        val output = AVCaptureMetadataOutput()
                        if (session.canAddOutput(output)) {
                            session.addOutput(output)
                            output.setMetadataObjectsDelegate(delegate, queue = dispatch_get_main_queue())
                            output.connectionWithMediaType(AVMediaTypeVideo)?.videoOrientation =
                                AVCaptureVideoOrientationPortrait
                            metadata = output
                        }
                        val videoOutput = AVCaptureVideoDataOutput().apply {
                            alwaysDiscardsLateVideoFrames = true
                            val bgra = kCVPixelFormatType_32BGRA.toInt()
                            val supportsBgra = availableVideoCVPixelFormatTypes.any {
                                ((it as? NSNumber)?.intValue ?: (it as? Number)?.toInt()) == bgra
                            }
                            if (supportsBgra) {
                                videoSettings = mapOf<Any?, Any?>("PixelFormatType" to bgra)
                            }
                            setSampleBufferDelegate(videoDelegate, queue = videoQueue)
                        }
                        if (session.canAddOutput(videoOutput)) {
                            session.addOutput(videoOutput)
                            videoEnabled = videoOutput.connectionWithMediaType(AVMediaTypeVideo) != null
                            videoOutput.connectionWithMediaType(AVMediaTypeVideo)?.videoOrientation =
                                AVCaptureVideoOrientationPortrait
                        }
                    } finally {
                        session.commitConfiguration()
                    }
                    val qrOutput = metadata?.takeIf { AVMetadataObjectTypeQRCode in it.availableMetadataObjectTypes }
                    if (qrOutput == null && !videoEnabled) return@runCatching false
                    qrOutput?.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
                    if (!deliveryState.active) return@runCatching false
                    session.startRunning()
                    if (!session.isRunning()) return@runCatching false
                    val hasTorch = device.hasTorch
                    dispatch_async(dispatch_get_main_queue()) ready@{
                        if (!deliveryState.active) return@ready
                        previewReady = true
                        captureDevice = device
                        flashAvailable = hasTorch
                    }
                    true
                }.getOrDefault(false)
                if (!setupOk) {
                    resetSession()
                    dispatch_async(dispatch_get_main_queue()) {
                        if (deliveryState.active) cameraError = "相机暂不可用，请输入设备编号"
                    }
                }
            }
        }
        onDispose {
            deliveryState.active = false
            deliveryState.recognition = null
            if (startCamera) dispatch_async(sessionQueue) { resetSession() }
        }
    }

    val frame = if (immersive) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))
    }

    Box(modifier.then(frame).background(if (immersive) Color.Black else Color(0xFF1B2025)).testTag("device-scanner")) {
        if (granted && cameraError == null) {
            Box(Modifier.fillMaxSize().background(Color(0xFF1B2025))) {
                UIKitView(
                    factory = {
                        CameraPreviewView(AVCaptureVideoPreviewLayer(session = session))
                    },
                    modifier = Modifier.fillMaxSize().deviceScannerZoomGestures(
                        enabled = cameraActive && previewReady,
                        onScale = { factor ->
                            val current = captureDevice?.videoZoomFactor ?: 1.0
                            applyZoom(current * factor.toDouble())
                        },
                        onQuickZoom = {
                            val current = captureDevice?.videoZoomFactor ?: 1.0
                            applyZoom(if (current > 1.0) 1.0 else 2.0)
                        },
                    ),
                )
                if (cameraActive) {
                    if (previewReady) {
                        ScannerSweep(Modifier.testTag("device-scanner-preview-ready"))
                    } else {
                        Text("正在启动相机…", Modifier.align(Alignment.Center), fontSize = 13.sp, color = Color.White)
                    }
                }
            }
        }
        if (!granted || cameraError != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    cameraError ?: "需要相机权限才能扫码",
                    fontSize = 13.sp,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                if (active && !granted) {
                    TextButton("允许使用相机", onClick = {
                        if (authStatus == AVAuthorizationStatusNotDetermined) {
                            requestCameraAccess()
                        } else {
                            platformOpenAppSettings(PlatformContext())
                        }
                    })
                }
                if (cameraActive && cameraError != null) {
                    TextButton("重试", onClick = { cameraError = null; attempt++ })
                }
            }
        }
        if (immersive) {
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .72f))))
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .bottomSheetSafeArea(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Text(
                    "扫描设备上的二维码\n识别后核对设备与支付方式",
                    fontSize = 12.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFFD0D8E2),
                    textAlign = TextAlign.Center,
                )
                ScannerControls(flashAvailable, torch, { torch = !torch }, onManualInput, active)
            }
        } else {
            Text(
                cameraError ?: "对准设备上的二维码",
                Modifier.align(Alignment.BottomCenter).padding(18.dp),
                fontSize = 12.sp,
                color = Color.White,
            )
        }
    }
}
