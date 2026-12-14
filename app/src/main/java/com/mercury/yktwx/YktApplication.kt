package com.mercury.yktwx

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityOptionsCompat
import com.mercury.yktwx.analytics.UmengAnalyticsBackend
import com.mercury.yktwx.di.createAppKoin
import com.mercury.yktwx.di.initializeApplicationServices
import com.mercury.yktwx.platform.AndroidAppKoinOwner
import com.mercury.yktwx.platform.AndroidPlatformUiHooks
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.preview.installPreviewFixtures
import com.mercury.yktwx.ui.UsageConsent
import com.mercury.yktwx.ui.components.AndroidCameraDeviceScanner
import com.mercury.yktwx.ui.components.AndroidDeviceScannerHost
import com.mercury.yktwx.ui.components.CameraXDeviceCameraBackend
import com.mercury.yktwx.ui.pages.AndroidReferenceCatalog
import java.util.concurrent.Executors

open class YktApplication : Application(), CameraXConfig.Provider, AndroidAppKoinOwner, AndroidReferenceCatalog {
    override fun referenceCatalogJson(): String =
        resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { it.readText() }

    override val appKoin by lazy {
        createAppKoin(
            context = PlatformContext(this),
            analyticsBackend = UmengAnalyticsBackend(this),
            alipayInstalled = {
                Intent(Intent.ACTION_VIEW, Uri.parse("alipays://platformapi/startApp"))
                    .resolveActivity(packageManager) != null
            },
        )
    }
    val consent: UsageConsent by lazy { appKoin.get() }

    override fun onCreate() {
        super.onCreate()
        installPreviewFixtures()
        AndroidDeviceScannerHost.content = { active, onScanned, modifier, immersive, onManualInput, recognitionStartAllowed ->
            val backendFactory = remember {
                { ctx: android.content.Context -> CameraXDeviceCameraBackend(ctx, PreviewView.ImplementationMode.PERFORMANCE) }
            }
            AndroidCameraDeviceScanner(
                active = active,
                onScanned = onScanned,
                modifier = modifier,
                immersive = immersive,
                onManualInput = onManualInput,
                recognitionStartAllowed = recognitionStartAllowed,
                cameraBackendFactory = backendFactory,
            )
        }
        AndroidPlatformUiHooks.scannerLauncherProvider = { transitionStyle, appearanceArg, onScanned ->
            val context = LocalContext.current
            val callback = rememberUpdatedState(onScanned)
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                callback.value(LifeScannerResult.read(result.resultCode, result.data))
            }
            val launchScanner: () -> Unit = {
                runCatching { ProcessCameraProvider.getInstance(context) }
                val appearance = ScannerAppearance(appearanceArg.themeMode, appearanceArg.accentMode, appearanceArg.glassStyle)
                val motion = ScannerWindowMotion.forStyle(transitionStyle)
                launcher.launch(
                    ScannerActivity.intent(context, transitionStyle, appearance),
                    ActivityOptionsCompat.makeCustomAnimation(context, motion.openEnter, motion.openExit),
                )
            }
            launchScanner
        }
        AndroidPlatformUiHooks.paymentLauncherProvider = { onResult ->
            val callback = rememberUpdatedState(onResult)
            var alipayRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
            val alipay = rememberLauncherForActivityResult(LifeAlipayContract()) { result ->
                val requestId = result?.requestId ?: alipayRequestId
                if (requestId != null) {
                    if (alipayRequestId == requestId) alipayRequestId = null
                    callback.value(requestId, result?.status)
                }
            }
            var unionPayRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
            val unionPay = rememberLauncherForActivityResult(LifeUnionPayContract()) { result ->
                val requestId = result?.requestId ?: unionPayRequestId
                if (requestId != null) {
                    if (unionPayRequestId == requestId) unionPayRequestId = null
                    callback.value(requestId, result?.status)
                }
            }
            val launchPayment: (com.mercury.yktwx.data.life.LifePaymentLaunch) -> Boolean = { launch ->
                when (launch.method) {
                    "13" -> {
                        alipayRequestId = launch.id
                        try {
                            alipay.launch(launch)
                            true
                        } catch (_: Exception) {
                            alipayRequestId = null
                            false
                        }
                    }
                    "52" -> {
                        unionPayRequestId = launch.id
                        try {
                            unionPay.launch(launch)
                            true
                        } catch (_: Exception) {
                            unionPayRequestId = null
                            false
                        }
                    }
                    else -> false
                }
            }
            launchPayment
        }
        initializeApplication()
    }

    protected open fun initializeApplication() {
        appKoin.initializeApplicationServices()
    }

    // CameraX reads this config lazily when the provider is first requested. Keep capture-session
    // setup off the UI thread without adding camera work to application startup.
    override fun getCameraXConfig(): CameraXConfig = cameraConfig

    private companion object {
        val cameraConfig: CameraXConfig by lazy {
            CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
                .setCameraExecutor(Executors.newSingleThreadExecutor { task -> Thread(task, "camerax-core") })
                .build()
        }
    }
}
