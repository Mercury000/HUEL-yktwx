package com.mercury.yktwx

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.data.AppPreferencesRepository
import com.mercury.yktwx.data.PreferencesLoadState
import com.mercury.yktwx.platform.LocalAppKoin
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.preview.UiPreview
import com.mercury.yktwx.preview.requested
import com.mercury.yktwx.preview.lostRequested
import com.mercury.yktwx.ui.AppTheme
import com.mercury.yktwx.ui.PreferencesEntry
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.YktApp
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

class MainActivity : ComponentActivity() {
    private val app get() = application as YktApplication
    private val appKoin get() = app.appKoin
    private val consent get() = app.consent
    private val preferences by lazy { appKoin.get<AppPreferencesRepository>() }
    private val settings by lazy { appKoin.get<ThemeSettings>() }
    private val analytics by lazy { appKoin.get<AppAnalytics>() }
    private val platformContext by lazy { PlatformContext(this) }

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory by lazy { appKoin.get() }

    private val viewModel: PaymentViewModel by viewModels()
    private val navigationViewModel: AppNavigationViewModel by viewModels()
    private val billViewModel: BillViewModel by viewModels()
    private val rechargeViewModel: RechargeViewModel by viewModels()
    private val feeViewModel: FeeViewModel by viewModels()
    private val updateViewModel: AppUpdateViewModel by viewModels()
    private val latestConfig = mutableStateOf<Configuration?>(null)
    private var businessStarted = false
    private var modelsInitialized = false
    private var preview = false
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig); latestConfig.value = Configuration(newConfig)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        preview = UiPreview.requested(intent)
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { shouldHoldSplash() }
        super.onCreate(savedInstanceState)
        setContent {
            val loaded by preferences.state.collectAsStateWithLifecycle()
            if (loaded !is PreferencesLoadState.Ready) {
                LaunchedEffect(loaded) { stopBusiness() }
                AppTheme(ColorSchemeMode.System, 0) {
                    PreferencesEntry((loaded as? PreferencesLoadState.Failed)?.failure, preferences::retry)
                }
                return@setContent
            }
            val updateState by updateViewModel.state.collectAsStateWithLifecycle()
            if (!updateState.ready) {
                LaunchedEffect(updateState.ready) { stopBusiness() }
                AppTheme(ColorSchemeMode.System, 0) {
                    PreferencesEntry(updateState.loadFailure, updateViewModel::retryLoading)
                }
                return@setContent
            }
            val agreed = preview || consent.accepted
            LaunchedEffect(agreed, !preview && consent.setupPending, updateState.required) {
                initializePayment(preview)
                modelsInitialized = true
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    analytics.resume(platformContext, consent.accepted, preview)
                if (businessAllowed()) {
                    billViewModel.initialize(preview)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startBusiness()
                } else stopBusiness()
            }
            LaunchedEffect(preferences) {
                preferences.failures.collect { failure ->
                    android.widget.Toast.makeText(this@MainActivity, "设置保存失败：${failure.detail}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            CompositionLocalProvider(
                LocalConfiguration provides (latestConfig.value ?: LocalConfiguration.current),
                LocalAppKoin provides appKoin,
            ) {
                val systemDark = isSystemInDarkTheme()
                val dark = when (settings.themeMode.value) { 1 -> false; 2 -> true; else -> systemDark }
                DisposableEffect(dark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                        navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    )
                    window.isNavigationBarContrastEnforced = false
                    onDispose {}
                }
                YktApp(settings, viewModel, billViewModel, consent = consent.takeUnless { preview },
                    onExit = ::finishAndRemoveTask)
            }
        }
    }
    private fun shouldHoldSplash(): Boolean {
        if (preferences.state.value is PreferencesLoadState.Failed) return false
        if (preferences.state.value !is PreferencesLoadState.Ready) return true
        val state = updateViewModel.state.value
        if (!state.ready && state.loadFailure == null) return true
        if (!preview && (!consent.accepted || consent.setupPending)) return false
        val payment = viewModel.state.value
        if (payment.restoringLogin) return true
        if (payment.needsLogin || state.required) return false
        return !navigationViewModel.readyFor(payment.username.orEmpty(), payment.preview)
    }
    private fun initializePayment(preview: Boolean) {
        viewModel.initialize(preview, previewLost = preview && UiPreview.lostRequested(intent))
    }
    private fun businessAllowed() = modelsInitialized && preferences.readyOrNull() != null &&
        (preview || consent.accepted && !consent.setupPending) &&
        updateViewModel.state.value.ready && !updateViewModel.state.value.required
    private fun startBusiness() {
        if (businessStarted || !businessAllowed()) return
        businessStarted = true
        viewModel.onForeground(); rechargeViewModel.onForeground(); feeViewModel.onForeground()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            rechargeViewModel.onResumed(window.decorView.hasWindowFocus())
            feeViewModel.onResumed(window.decorView.hasWindowFocus())
        }
    }
    private fun stopBusiness() {
        if (!businessStarted) return
        businessStarted = false
        feeViewModel.onBackground(); rechargeViewModel.onBackground(); viewModel.onBackground()
    }
    override fun onStart() { super.onStart(); preferences.retry(); if (businessAllowed()) startBusiness() }
    override fun onResume() {
        super.onResume()
        analytics.resume(platformContext, consent.accepted, preview)
        if (businessAllowed()) {
            rechargeViewModel.onResumed(window.decorView.hasWindowFocus())
            feeViewModel.onResumed(window.decorView.hasWindowFocus())
        }
    }
    override fun onPause() {
        analytics.pause(platformContext)
        if (businessStarted) { rechargeViewModel.onPaused(); feeViewModel.onPaused() }
        super.onPause()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (businessAllowed()) {
            rechargeViewModel.onWindowFocusChanged(hasFocus)
            feeViewModel.onWindowFocusChanged(hasFocus)
        }
    }
    override fun onStop() {
        if (!isChangingConfigurations) analytics.background()
        stopBusiness(); super.onStop()
    }
}
