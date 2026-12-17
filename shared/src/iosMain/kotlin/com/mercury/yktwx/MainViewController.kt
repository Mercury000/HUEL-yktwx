package com.mercury.yktwx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.mercury.yktwx.analytics.AnalyticsBackend
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.analytics.NoOpAnalyticsBackend
import com.mercury.yktwx.data.AppPreferencesRepository
import com.mercury.yktwx.data.PreferencesFailure
import com.mercury.yktwx.data.PreferencesLoadState
import com.mercury.yktwx.data.IosUpdateCrypto
import com.mercury.yktwx.data.IosUpdateSignatureVerifier
import com.mercury.yktwx.di.appViewModel
import com.mercury.yktwx.di.createAppKoin
import com.mercury.yktwx.di.initializeApplicationServices
import com.mercury.yktwx.platform.LocalAppKoin
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.IosDisplayCipherBridge
import com.mercury.yktwx.platform.IosDisplayCrypto
import com.mercury.yktwx.platform.IosClientIp
import com.mercury.yktwx.platform.IosClientIpProvider
import com.mercury.yktwx.platform.platformShowToast
import com.mercury.yktwx.platform.prepareInstallationStorage
import com.mercury.yktwx.ui.AppTheme
import com.mercury.yktwx.ui.PreferencesEntry
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.UsageConsent
import com.mercury.yktwx.ui.YktApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.Koin
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import platform.UIKit.UIApplication
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

private fun alipayInstalled(): Boolean {
    fun installedOnMain(): Boolean {
        val app = UIApplication.sharedApplication
        return NSURL.URLWithString("alipays://platformapi/startApp")?.let { app.canOpenURL(it) } == true
    }
    if (NSThread.isMainThread()) return installedOnMain()
    var installed = false
    dispatch_sync(dispatch_get_main_queue()) { installed = installedOnMain() }
    return installed
}

private fun applyWindowInterfaceStyle(themeMode: Int) {
    val style = when (themeMode) {
        1 -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
        2 -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        else -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
    }
    UIApplication.sharedApplication.connectedScenes.forEach { scene ->
        val windowScene = scene as? UIWindowScene ?: return@forEach
        windowScene.windows.forEach { window ->
            (window as? UIWindow)?.overrideUserInterfaceStyle = style
        }
    }
}

fun MainViewController(): UIViewController = createMainViewController(null)

fun MainViewControllerWithAnalytics(
    analyticsBackend: AnalyticsBackend,
    updateSignatureVerifier: IosUpdateSignatureVerifier,
    displayCipher: IosDisplayCipherBridge,
    clientIpProvider: IosClientIpProvider,
): UIViewController {
    IosUpdateCrypto.install(updateSignatureVerifier)
    IosDisplayCrypto.install(displayCipher)
    IosClientIp.install(clientIpProvider)
    return createMainViewController(analyticsBackend)
}

private val startupLock = Mutex()
private var applicationGraph: Koin? = null

private suspend fun applicationServices(backend: AnalyticsBackend): Koin = startupLock.withLock {
    applicationGraph?.let { return@withLock it }
    val context = PlatformContext()
    withContext(Dispatchers.Default) { prepareInstallationStorage(context) }
    createAppKoin(context, backend, alipayInstalled = ::alipayInstalled).also {
        it.initializeApplicationServices()
        applicationGraph = it
    }
}

private fun createMainViewController(analyticsBackend: AnalyticsBackend?): UIViewController = ComposeUIViewController {
    var graph by remember { mutableStateOf<Koin?>(null) }
    var failure by remember { mutableStateOf<PreferencesFailure?>(null) }
    LaunchedEffect(failure) {
        if (failure == null) {
            try {
                graph = applicationServices(analyticsBackend ?: NoOpAnalyticsBackend)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = PreferencesFailure.from(error)
            }
        }
    }
    val appKoin = graph
    if (appKoin == null) {
        AppTheme(ColorSchemeMode.System, 0) { PreferencesEntry(failure) { failure = null } }
    } else {
        CompositionLocalProvider(LocalAppKoin provides appKoin) { IosRootHost(appKoin.get()) }
    }
}

@Composable
private fun IosRootHost(consent: UsageConsent) {
    val appKoin = LocalAppKoin.current
    val context = appKoin.get<PlatformContext>()
    val preferences = appKoin.get<AppPreferencesRepository>()
    val settings = appKoin.get<ThemeSettings>()
    val analytics = appKoin.get<AppAnalytics>()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val loaded by preferences.state.collectAsStateWithLifecycle()
    if (loaded !is PreferencesLoadState.Ready) {
        AppTheme(ColorSchemeMode.System, 0) {
            PreferencesEntry((loaded as? PreferencesLoadState.Failed)?.failure, preferences::retry)
        }
        return
    }
    val updateModel = appViewModel<AppUpdateViewModel>()
    val updateState by updateModel.state.collectAsStateWithLifecycle()
    if (!updateState.ready) {
        AppTheme(ColorSchemeMode.System, 0) {
            PreferencesEntry(updateState.loadFailure, updateModel::retryLoading)
        }
        return
    }

    val paymentModel = appViewModel<PaymentViewModel>()
    val billModel = appViewModel<BillViewModel>()
    val owner = checkNotNull(LocalViewModelStoreOwner.current)
    val provider = remember(owner, appKoin) {
        ViewModelProvider.create(owner, appKoin.get<ViewModelProvider.Factory>())
    }
    val rechargeModel by remember(provider) { lazy { provider[RechargeViewModel::class] } }
    val feeModel by remember(provider) { lazy { provider[FeeViewModel::class] } }
    var businessStarted by remember { mutableStateOf(false) }
    var modelsInitialized by remember { mutableStateOf(false) }

    fun businessAllowed(): Boolean =
        modelsInitialized &&
            preferences.readyOrNull() != null &&
            consent.accepted &&
            !consent.setupPending &&
            updateModel.state.value.ready &&
            !updateModel.state.value.required

    fun startBusiness() {
        if (businessStarted || !businessAllowed()) return
        businessStarted = true
        paymentModel.onForeground()
        rechargeModel.onForeground()
        feeModel.onForeground()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            rechargeModel.onResumed(true)
            feeModel.onResumed(true)
        }
    }

    fun stopBusiness() {
        if (!businessStarted) return
        businessStarted = false
        feeModel.onBackground()
        rechargeModel.onBackground()
        paymentModel.onBackground()
    }

    DisposableEffect(lifecycle, provider) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    preferences.retry()
                    applyWindowInterfaceStyle(settings.themeMode.value)
                    if (businessAllowed()) startBusiness()
                }
                Lifecycle.Event.ON_RESUME -> {
                    analytics.resume(context, consent.accepted, false)
                    if (businessAllowed()) {
                        rechargeModel.onResumed(true)
                        feeModel.onResumed(true)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    analytics.pause(context)
                    if (businessStarted) {
                        rechargeModel.onPaused()
                        feeModel.onPaused()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    analytics.background()
                    stopBusiness()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stopBusiness()
        }
    }

    LaunchedEffect(consent.accepted, consent.setupPending, updateState.required) {
        paymentModel.initialize(false)
        modelsInitialized = true
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            analytics.resume(context, consent.accepted, false)
        }
        if (businessAllowed()) {
            billModel.initialize(false)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                startBusiness()
            }
        } else {
            stopBusiness()
        }
    }

    LaunchedEffect(preferences) {
        preferences.failures.collect { failure ->
            platformShowToast(context, "设置保存失败：${failure.detail}", long = true)
        }
    }

    val themeMode = settings.themeMode.value
    DisposableEffect(themeMode) {
        applyWindowInterfaceStyle(themeMode)
        onDispose {}
    }

    YktApp(
        settings = settings,
        viewModel = paymentModel,
        billViewModel = billModel,
        consent = consent,
    )
}
