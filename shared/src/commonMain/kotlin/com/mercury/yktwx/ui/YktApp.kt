package com.mercury.yktwx.ui

import com.mercury.yktwx.ui.components.AppBackIcon
import com.mercury.yktwx.ui.components.AppButton as Button
import com.mercury.yktwx.ui.components.AppIconButton as IconButton
import com.mercury.yktwx.ui.components.AppTopAppBar as TopAppBar
import com.mercury.yktwx.ui.components.AppOverlayDialog as OverlayDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerDefaults
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.PagerGestureNestedScrollConnection
import top.yukonga.miuix.kmp.utils.pagerGestureOverride
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import com.mercury.yktwx.di.appViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mercury.yktwx.AppNavigationViewModel
import com.mercury.yktwx.ui.nav.AppRoute as Screen
import com.mercury.yktwx.RechargeViewModel
import com.mercury.yktwx.FeeViewModel
import com.mercury.yktwx.FeeStage
import com.mercury.yktwx.CardPasswordViewModel
import com.mercury.yktwx.CardServiceViewModel
import com.mercury.yktwx.MyViewModel
import com.mercury.yktwx.AvatarViewModel
import com.mercury.yktwx.MyUiState
import com.mercury.yktwx.HallViewModel
import com.mercury.yktwx.LifeDevicesViewModel
import com.mercury.yktwx.LifeDevicesUiState
import com.mercury.yktwx.LifeScannerResult
import com.mercury.yktwx.Hui798ViewModel
import com.mercury.yktwx.HellobikeViewModel
import com.mercury.yktwx.HellobikeCardsState
import com.mercury.yktwx.data.life.*
import com.mercury.yktwx.AppUpdateViewModel
import com.mercury.yktwx.analytics.*
import com.mercury.yktwx.AppUpdateUiState
import com.mercury.yktwx.DormUiState
import com.mercury.yktwx.data.FeeRoomBinding
import com.mercury.yktwx.data.DormMeterKind
import com.mercury.yktwx.data.CampusCardAction
import com.mercury.yktwx.data.FeeProject
import com.mercury.yktwx.data.ReadEnvironment
import com.mercury.yktwx.data.ReadPage
import com.mercury.yktwx.data.UsageNotice
import com.mercury.yktwx.data.PreferencesLoadState
import com.mercury.yktwx.data.WechatRechargeLaunch
import com.mercury.yktwx.platform.LocalAppKoin
import com.mercury.yktwx.platform.currentPlatformContext
import com.mercury.yktwx.platform.isIosPlatform
import com.mercury.yktwx.platform.platformAppModifier
import com.mercury.yktwx.platform.platformBackHandler
import com.mercury.yktwx.platform.platformExitAction
import com.mercury.yktwx.platform.platformRememberWechatLauncher
import com.mercury.yktwx.platform.ScannerStyle
import com.mercury.yktwx.platform.platformRememberScannerLauncher
import com.mercury.yktwx.platform.platformShowToast
import com.mercury.yktwx.shared.resources.Res
import com.mercury.yktwx.shared.resources.about_references
import com.mercury.yktwx.shared.resources.settings_title
import com.mercury.yktwx.shared.resources.theme_title
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mercury.yktwx.BillViewModel
import com.mercury.yktwx.PaymentViewModel
import com.mercury.yktwx.PaymentUiState
import com.mercury.yktwx.BillUiState
import com.mercury.yktwx.data.BillRecord
import com.mercury.yktwx.ui.components.*
import com.mercury.yktwx.ui.nav.*
import com.mercury.yktwx.ui.pages.*
import kotlinx.serialization.Serializable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AuthPage : NavKey { Restoring, Login, Main }

private fun <T> StateFlow<T>.observeLatest(collected: State<T>): T {
    collected.value
    return value
}

@Composable
fun YktApp(settings: ThemeSettings, viewModel: PaymentViewModel, billViewModel: BillViewModel, consent: UsageConsent? = null,
    onExit: (() -> Unit)? = null) {
    val loaded by settings.repository.state.collectAsStateWithLifecycle()
    if (loaded !is PreferencesLoadState.Ready) {
        AppTheme(ColorSchemeMode.System, 0) {
            PreferencesEntry((loaded as? PreferencesLoadState.Failed)?.failure, settings.repository::retry)
        }
        return
    }
    val mode = themeColorSchemeMode(settings.themeMode.value)
    AppTheme(mode, settings.accentMode.value, glassStyle = settings.glassStyle.value) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        val session by viewModel.sessionState.collectAsStateWithLifecycle()
        val authenticated = if (state.preview) !state.needsLogin else session.username != null
        val agreed = consent?.accepted != false
        val firstRunNotice = consent?.needsFirstRunNotice == true
        val showSetup = firstRunNotice || agreed && consent?.setupPending == true
        val updateModel = appViewModel<AppUpdateViewModel>()
        val updateState by updateModel.state.collectAsStateWithLifecycle()
        val updateInstall = rememberUpdateInstallAction(updateModel)
        // Release metadata needs consent, but never a campus account or successful login.
        AppUpdateEffect(updateModel, settings.automaticUpdates.value,
            allowed = consent?.accepted == true && !state.preview && !LocalInspectionMode.current,
            channel = settings.updateChannel.value)
        var declined by rememberSaveable { mutableStateOf(false) }
        val exitApp = onExit ?: if (isIosPlatform) ({ declined = true }) else platformExitAction()
        if (consent != null && (consent.revocationFailed || declined)) {
            val failed = consent.revocationFailed
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (failed) "撤回同意的记录未能保存。请重试，以免下次启动时仍显示已同意。"
                    else "你尚未同意使用须知，应用功能已暂停。")
                Button(onClick = { if (failed) consent.retryRevocation() else declined = false }) {
                    Text(if (failed) "重试" else "重新阅读使用须知")
                }
            }
            return@AppTheme
        }
        Scaffold(modifier = platformAppModifier) {
          AppearanceBackdropContent {
            if (!updateState.ready) {
                PreferencesEntry(updateState.loadFailure, updateModel::retryLoading)
            } else if (!agreed && !firstRunNotice) {
                // Life model constructors recover orders over the network. Defer the
                // business composition, navigation and payment launches until agreement.
                ConsentEntryPage(settings, state, authenticated)
            } else if (agreed && updateState.required) {
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface))
                AppUpdateDialog(updateState, onDownload = updateInstall, onDismiss = {})
            } else {
                OobeExit(showSetup, home = {
                    ApprovedApp(settings, viewModel, billViewModel, consent, state, authenticated, updateModel, updateState, updateInstall)
                }) { active ->
                    if (consent != null) FirstRunSetup(settings, consent, viewModel, state, authenticated, exitApp, active,
                        updateNotice = { interactive ->
                            InlineUpdateNotice(updateState.copy(noticeVisible = agreed && updateState.noticeVisible),
                                updateModel::openDetails, updateModel::dismissNotice, bottomSpacing = 18.dp, enabled = interactive)
                        })
                    if (active && agreed) AppUpdateDialog(updateState, onSkip = updateModel::skip, onDownload = updateInstall,
                        onDismiss = updateModel::ignore)
                }
            }
            if (consent != null && !showSetup && updateState.ready) RequiredUsageConsent(consent, onExit = exitApp)
          }
        }
    }
}

@Composable
private fun ApprovedApp(settings: ThemeSettings, viewModel: PaymentViewModel, billViewModel: BillViewModel,
    consent: UsageConsent?, state: PaymentUiState, authenticated: Boolean,
    updateModel: AppUpdateViewModel, updateState: AppUpdateUiState, onInstallUpdate: () -> Unit) {
    val agreed = consent?.accepted != false
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val navigation = appViewModel<AppNavigationViewModel>()
    LaunchedEffect(session, state.restoringLogin, state.preview, state.username, state.needsLogin) {
        if (!state.restoringLogin && (state.preview || session.restored)) {
            val owner = if (state.preview) state.username.takeUnless { state.needsLogin } else session.username
            navigation.bind(owner, state.preview, session.generation)
        }
    }
    var hadLogin by remember { mutableStateOf(false) }
    LaunchedEffect(authenticated, state.restoringLogin) {
        if (!state.restoringLogin) {
            if (hadLogin && !authenticated) consent?.revoke()
            hadLogin = authenticated
        }
    }
    val billState by billViewModel.state.collectAsStateWithLifecycle()
    val rechargeModel = appViewModel<RechargeViewModel>()
    val feeModel = appViewModel<FeeViewModel>()
    val cardModel = appViewModel<CardServiceViewModel>()
    val passwordModel = appViewModel<CardPasswordViewModel>()
    val myModel = appViewModel<MyViewModel>()
    val avatarModel = appViewModel<AvatarViewModel>()
    val dormModel = appViewModel<HallViewModel>()
    val context = currentPlatformContext()
    var previewWasActive by remember { mutableStateOf(false) }
    LaunchedEffect(agreed, session, state.restoringLogin, state.needsLogin, state.username, state.preview) {
        if ((agreed || state.needsLogin) && !state.restoringLogin && (state.preview || session.restored)) {
            val owner = if (state.preview) state.username.takeUnless { state.needsLogin } else session.username
            viewModel.bindPresentation(owner, state.preview, session.generation)
            avatarModel.accountChanged(owner.orEmpty(), state.preview, session.generation)
            feeModel.accountChanged(owner.orEmpty(), state.preview)
            rechargeModel.accountChanged(owner.orEmpty(), state.preview)
            cardModel.accountChanged(owner.orEmpty(), state.preview)
            passwordModel.accountChanged(owner.orEmpty(), state.preview)
            if (state.preview || previewWasActive) {
                billViewModel.accountChanged(owner)
                myModel.accountChanged(owner.orEmpty(), state.preview)
                dormModel.accountChanged(owner.orEmpty(), state.preview)
            }
            previewWasActive = state.preview
        }
    }
    WechatLaunchEffect(rechargeModel.events, rechargeModel::canLaunchWechat, rechargeModel::wechatLaunched)
    WechatLaunchEffect(feeModel.events, feeModel::canLaunchWechat, feeModel::wechatLaunched)
    LaunchedEffect(rechargeModel) {
        rechargeModel.messages.collect { message -> platformShowToast(context, message) }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> platformShowToast(context, message) }
    }
    LaunchedEffect(cardModel) {
        cardModel.messages.collect { message -> platformShowToast(context, message) }
    }
    LaunchedEffect(passwordModel) {
        passwordModel.messages.collect { message -> platformShowToast(context, message) }
    }
    LaunchedEffect(cardModel, rechargeModel) {
        cardModel.rechargeRequests.collect { request ->
            if (cardModel.accepts(request)) {
                cardModel.dismiss()
                rechargeModel.openOthers(request.username, request.config, request.preview)
                rechargeModel.submit(request.amountCents)
            }
        }
    }
    val authPage = when {
        state.restoringLogin -> AuthPage.Restoring
        !authenticated -> AuthPage.Login
        else -> AuthPage.Main
    }
    LaunchedEffect(authPage) { updateModel.dismiss() }
    val authBackStack = remember { navBackStackOf(authPage) }
    val shellViewModelOwner = checkNotNull(LocalViewModelStoreOwner.current)
    SideEffect { authBackStack[0] = authPage }
    NavDisplay(
        backStack = authBackStack,
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
        onBack = {},
        transition = miuixNavigationTransition(settings.navTransitionStyle.value),
        effects = rememberMiuixNavigationEffects(transitionStyle = settings.navTransitionStyle.value),
    ) {
        entry<AuthPage>(swipeDismiss = NavSwipeDirection.None) { page ->
            val interactive = page == authPage
            Box(
                Modifier.fillMaxSize()
                    .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
                    .pointerInput(interactive) {
                        if (!interactive) awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            ) {
                when (page) {
                    AuthPage.Restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    AuthPage.Login -> LoginPage(if (agreed) state else PaymentUiState(username = state.username, busy = state.busy, restoringLogin = state.restoringLogin),
                        onLogin = { username, password -> if (interactive && agreed) viewModel.login(username, password) },
                        consent = consent, onInputEdited = viewModel::loginInputEdited,
                        updateNotice = {
                            InlineUpdateNotice(updateState.copy(noticeVisible = interactive && agreed && updateState.noticeVisible),
                                updateModel::openDetails, updateModel::dismissNotice, bottomSpacing = 18.dp)
                        },
                        updateDialog = {
                            AppUpdateDialog(updateState.copy(visible = interactive && agreed && updateState.visible),
                                onSkip = updateModel::skip, onDownload = onInstallUpdate, onDismiss = updateModel::ignore)
                        })
                    AuthPage.Main -> {
                        // Keep only shell identity for the outgoing animation.
                        // Latest logged-out state has already removed payment codes.
                        // Scope survives process recreation, but changes on every real account replacement.
                        key(navigation.scope) {
                            // Service models remain owned by the app across navigation and login changes.
                            CompositionLocalProvider(LocalViewModelStoreOwner provides shellViewModelOwner) {
                                // One overlay host above both tabs and secondary page layers.
                                Scaffold {
                                    if (!navigation.readyFor(state.username, state.preview)) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                                    } else MainContent(
                                        settings, state,
                                        if (interactive) billState else BillUiState(),
                                        viewModel, billViewModel, rechargeModel, feeModel, cardModel, passwordModel, myModel, dormModel, avatarModel,
                                        isActive = interactive, navigation = navigation,
                                        onLogout = { consent?.revoke(); viewModel.logout() },
                                        updateModel = updateModel, updateState = updateState,
                                        onInstallUpdate = onInstallUpdate,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentEntryPage(settings: ThemeSettings, state: PaymentUiState, authenticated: Boolean) {
    Box(Modifier.fillMaxSize().testTag(if (authenticated) "consent-main-shell" else "consent-login-shell")) {
        // This local page never exposes retained codes or interactive accessibility nodes.
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }) {
            when {
                state.restoringLogin -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                authenticated -> BarBlurHost(settings.blurBottomBar.value, false) {
                    MainNavigationScaffold(settings, 0, {}) { padding ->
                        BarBackdropContent(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                            PaymentPage(PaymentUiState(needsLogin = false, username = state.username, busy = true),
                                settings, padding.calculateBottomPadding() + 28.dp, onRefresh = {},
                                isActive = false, scanEnabled = false)
                        }
                    }
                }
                else -> LoginPage(PaymentUiState(username = state.username, restoringLogin = true)) { _, _ -> }
            }
        }
    }
}

@Composable
private fun RequiredUsageConsent(consent: UsageConsent, onExit: () -> Unit) {
    val context = currentPlatformContext()
    var hintShown by rememberSaveable(UsageNotice.hash) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(consent, consent.accepted) {
        if (!hintShown) consent.confirmationHint?.let {
            platformShowToast(context, it, long = true)
            hintShown = true
        }
    }
    fun exit() { if (!saving && !consent.accepted) onExit() }
    fun agree() {
        if (!saving && !consent.accepted) {
            saving = true; error = null
            scope.launch {
                try { consent.accept() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = "无法保存确认记录，请重试" }
                finally { saving = false }
            }
        }
    }
    UsageNoticeSheet(show = !consent.accepted, onDismiss = ::exit, saving = saving, error = error, onAgree = ::agree)
    platformBackHandler(enabled = !consent.accepted) { exit() }
}

/** Shared allowlisted launch for recharge and living fees; payment results are server-queried. */
@Composable
private fun WechatLaunchEffect(events: Flow<WechatRechargeLaunch>, canLaunch: () -> Boolean,
    onLaunched: () -> (Boolean) -> Unit) {
    val openWechat by rememberUpdatedState(platformRememberWechatLauncher())
    val allowed by rememberUpdatedState(canLaunch)
    val launched by rememberUpdatedState(onLaunched)
    LaunchedEffect(events) {
        events.collect { request ->
            if (allowed()) openWechat(request.uri, launched())
        }
    }
}

/** Only composed after authentication, so tabs and their navigation cannot leak into login. */
@Composable
private fun MainContent(
    settings: ThemeSettings,
    state: PaymentUiState,
    billState: BillUiState,
    viewModel: PaymentViewModel,
    billViewModel: BillViewModel,
    rechargeModel: RechargeViewModel,
    feeModel: FeeViewModel,
    cardModel: CardServiceViewModel,
    passwordModel: CardPasswordViewModel,
    myModel: MyViewModel,
    dormModel: HallViewModel,
    avatarModel: AvatarViewModel,
    isActive: Boolean,
    navigation: AppNavigationViewModel,
    onLogout: () -> Unit,
    updateModel: AppUpdateViewModel,
    updateState: AppUpdateUiState,
    onInstallUpdate: () -> Unit,
) {
    val context = currentPlatformContext()
    var scannerScope by rememberSaveable { mutableStateOf<String?>(null) }
    var scannerOpen by rememberSaveable(navigation.scope) { mutableStateOf(false) }
    var scannerResult by rememberSaveable(stateSaver = LifeScannerResult.StateSaver) { mutableStateOf<LifeScannerResult?>(null) }
    var inlineScannerError by rememberSaveable(navigation.scope) { mutableStateOf<String?>(null) }
    val transitionStyle = settings.navTransitionStyle.value.coerceIn(0, 2)
    val scannerAppearance = ScannerStyle(settings.themeMode.value, settings.accentMode.value, settings.glassStyle.value)
    val externalScannerLauncher = platformRememberScannerLauncher(transitionStyle, scannerAppearance) { payload ->
        scannerOpen = false
        scannerResult = payload
    }
    val paymentSuccess by viewModel.paymentSuccess.collectAsStateWithLifecycle()
    val rechargeState by rechargeModel.state.collectAsStateWithLifecycle()
    val feeState by feeModel.state.collectAsStateWithLifecycle()
    val feeEntry by feeModel.entry.collectAsStateWithLifecycle()
    val feeDraft by feeModel.form.collectAsStateWithLifecycle()
    val cardState by cardModel.state.collectAsStateWithLifecycle()
    val passwordState by passwordModel.state.collectAsStateWithLifecycle()
    val collectedMyState by myModel.state.collectAsStateWithLifecycle()
    val avatarState by avatarModel.state.collectAsStateWithLifecycle()
    val collectedDormState by dormModel.state.collectAsStateWithLifecycle()
    val lifeModel = appViewModel<LifeDevicesViewModel>()
    val lifeCollected = lifeModel.state.collectAsStateWithLifecycle()
    val lifeState by lifeCollected
    val hui798Model = appViewModel<Hui798ViewModel>()
    val hui798Collected = hui798Model.state.collectAsStateWithLifecycle()
    val hui798State by hui798Collected
    val hellobikeModel = appViewModel<HellobikeViewModel>(key = "hellobike-${state.preview}")
    LaunchedEffect(hellobikeModel, state.preview) { hellobikeModel.initialize(state.preview) }
    val hellobikeCollected = hellobikeModel.state.collectAsStateWithLifecycle()
    val hellobikeState by hellobikeCollected
    val hellobikeCardsState by hellobikeModel.cards.state.collectAsStateWithLifecycle()
    val pangguiConnection by lifeModel.accountConnection.collectAsStateWithLifecycle()
    val hui798Connection by hui798Model.accountConnection.collectAsStateWithLifecycle()
    val hellobikeConnection by hellobikeModel.accountConnection.collectAsStateWithLifecycle()
    val managedAccounts = listOf(
        ManagedLifeAccount(LifeProvider.Hui798, hui798Connection, hui798State.restoring,
            hui798State.accountBusy || hui798State.loggingIn, hui798State.accountError, hui798Model.restorationOwner),
        ManagedLifeAccount(LifeProvider.Panggui, pangguiConnection, lifeState.restoring,
            lifeState.accountBusy || lifeState.loggingIn, lifeState.accountError, lifeModel.restorationOwner),
        ManagedLifeAccount(LifeProvider.Hellobike, hellobikeConnection, hellobikeState.restoring,
            hellobikeState.accountBusy || hellobikeState.loggingIn || hellobikeState.paymentInFlight || hellobikeCardsState.busy || hellobikeCardsState.paymentInFlight, hellobikeState.accountError,
            hellobikeModel.restorationOwner))
    LifePaymentEffect(lifeState.paymentLaunch, isActive && !state.preview && !state.needsLogin,
        lifeModel::claimLaundryPayment, lifeModel::laundryPaymentReturned)
    val customAvatar = avatarState.bytes != null && avatarState.owner == state.username && avatarState.preview == state.preview && !state.needsLogin
    val avatarPending = !state.needsLogin && (avatarState.owner != state.username || avatarState.preview != state.preview || avatarState.restoring)
    val avatarImage = avatarState.image.takeIf { customAvatar }
    val myState = if (state.needsLogin) MyUiState() else if (customAvatar)
        collectedMyState.copy(avatar = avatarState.bytes, avatarError = null)
        else if (avatarPending) collectedMyState.copy(avatar = null) else collectedMyState
    val dormState = if (state.needsLogin) DormUiState() else collectedDormState
    val feeProject = feeState.config?.project ?: feeEntry?.project
    val dormPaymentVisible = feeEntry != null
    val feeOpening = feeProject.takeIf { dormPaymentVisible && feeState.loading && feeState.config == null && feeState.stage == FeeStage.Query }
    val feeTarget = feeState.currentRoom?.takeIf { it.selections == feeEntry?.fixed }
    val feeSaveOnly = feeEntry?.saveOnly == true
    val pagerState = rememberPagerState(initialPage = navigation.tab, pageCount = { 4 })
    val scope = rememberCoroutineScope()
    val tabs = remember(pagerState, scope) { MainTabsPagerState(pagerState, scope) }
    LaunchedEffect(pagerState.currentPage) { tabs.syncPage(); navigation.tab = pagerState.currentPage }
    val backStack = navigation.backStack
    val layers = backStack.filterIsInstance<Screen>().drop(1)
    val scannerRouteActive = layers.lastOrNull() == Screen.Scanner
    LaunchedEffect(externalScannerLauncher, scannerRouteActive, navigation.scope) {
        if (externalScannerLauncher == null) {
            scannerOpen = scannerRouteActive
            if (scannerRouteActive) scannerScope = navigation.scope else inlineScannerError = null
        }
    }
    val lifeRoute = layers.lastOrNull() as? Screen.LifeDevice
    val lifeProvider = lifeRoute?.provider ?: LifeProvider.Panggui
    val paymentPageSelected = isActive && pagerState.currentPage == 0 && layers.isEmpty()
    val paymentPageCovered = paymentPageSelected &&
        (dormPaymentVisible || rechargeState.visible || cardState.visible || passwordState.visible ||
            lifeState.loginVisible || hui798State.loginVisible || hellobikeState.loginVisible)
    val accountPageSelected = isActive && (layers.lastOrNull() == Screen.Account ||
        pagerState.currentPage == 3 && layers.isEmpty())
    val networkState = rememberNetworkState(state.preview)
    val network by networkState
    val foregroundState by rememberForegroundState()
    val foreground = foregroundState.active
    LifePaymentEffect(hellobikeState.paymentLaunch, foreground && isActive && !state.preview && !state.needsLogin,
        hellobikeModel::claimPayment, hellobikeModel::paymentReturned)
    LifePaymentEffect(hellobikeCardsState.paymentLaunch, foreground && isActive && !state.preview && !state.needsLogin,
        hellobikeModel.cards::claimPayment, hellobikeModel.cards::paymentReturned)
    HellobikeLocationPermissionEffect(hellobikeState.locationPermissionRequest,
        foreground && isActive && !state.preview && !state.needsLogin, hellobikeModel)
    val analytics = LocalAppKoin.current.get<AppAnalytics>()
    val analyticsActive by analytics.active.collectAsStateWithLifecycle()
    val analyticsPage = when {
        !isActive || state.preview || state.needsLogin || layers.isNotEmpty() -> null
        pagerState.settledPage == 0 -> AnalyticsPage.Payment
        pagerState.settledPage == 2 -> if (billState.statsVisible) AnalyticsPage.BillStats else AnalyticsPage.BillList
        else -> null
    }
    val validPaymentCode = state.code != null && state.problem == null && !state.busy && state.error == null
    LaunchedEffect(analyticsActive, foreground, foregroundState.epoch, analyticsPage, validPaymentCode, state.busy,
        state.errorKind, state.error, paymentPageCovered) {
        if (analyticsActive && foreground && !state.preview) {
            analytics.pageVisible(analyticsPage)
            if (analyticsPage == AnalyticsPage.Payment && !paymentPageCovered) {
                val failure = if (!validPaymentCode && !state.busy && !state.restoringLogin && state.error != null)
                    when (state.errorKind) {
                        com.mercury.yktwx.data.ReadFailureKind.Network -> if (network.online == false) AnalyticsError.Offline else AnalyticsError.Network
                        com.mercury.yktwx.data.ReadFailureKind.Authentication -> AnalyticsError.Auth
                        else -> AnalyticsError.Business
                    } else null
                analytics.paymentCodeStatus(validPaymentCode, failure)
            }
        }
    }
    LaunchedEffect(foreground, isActive, state.preview) {
        lifeModel.environment(foreground && isActive && !state.preview)
        hui798Model.environment(foreground && isActive && !state.preview)
        hellobikeModel.environment(foreground && isActive && !state.preview)
    }
    val campusSession by viewModel.sessionState.collectAsStateWithLifecycle()
    LaunchedEffect(state.username, state.preview, campusSession.generation, lifeState.restoring, hui798State.restoring, hellobikeState.restoring,
        lifeModel.restorationOwner, hui798Model.restorationOwner, hellobikeModel.restorationOwner) {
        val generation = campusSession.generation
        lifeModel.bindPresentation(state.username, state.preview, generation)
        hui798Model.bindPresentation(state.username, state.preview, generation)
        hellobikeModel.bindPresentation(state.username, state.preview, generation)
    }
    LaunchedEffect(isActive, foreground, network.online, lifeState.loginVisible, hui798State.loginVisible,
        hellobikeState.loginVisible, lifeState.laundry?.sessionId, lifeState.device?.id, lifeState.selectedSkuId,
        hellobikeState.selectedSessionId, lifeState.paymentRestorePending, hellobikeState.paymentRestorePending, layers.lastOrNull()) {
        val active = isActive && foreground && !state.preview
        val paymentPage = layers.lastOrNull() is Screen.LifeDevice
        lifeModel.resumePresentation(active && paymentPage, network.online == true)
        hui798Model.resumePresentation(active, network.online == true)
        hellobikeModel.resumePresentation(active, network.online == true, paymentPage)
    }
    DisposableEffect(lifeModel, hui798Model, hellobikeModel) { onDispose {
        lifeModel.environment(false); hui798Model.environment(false); hellobikeModel.environment(false)
    } }
    val hellobikeAccountPageVisible = layers.lastOrNull() == Screen.HellobikeAccount
    LaunchedEffect(isActive, state.preview, state.needsLogin, network.online, hellobikeAccountPageVisible) {
        hellobikeModel.cards.pageVisible(isActive && !state.preview && !state.needsLogin && network.online == true && hellobikeAccountPageVisible)
    }
    val lifeAccountPageVisible = layers.lastOrNull() == Screen.Settings || hellobikeAccountPageVisible
    LaunchedEffect(foreground, foregroundState.epoch, isActive, state.preview, network.online, lifeAccountPageVisible,
        paymentPageSelected, lifeState.restoring, hui798State.restoring, hellobikeState.restoring) {
        if (foreground && isActive && !state.preview && network.online == true && (lifeAccountPageVisible || paymentPageSelected)) {
            lifeModel.checkAccount(); hui798Model.checkAccount(); hellobikeModel.checkAccount()
        }
    }
    val readPage = when {
        !isActive || paymentSuccess != null || dormPaymentVisible || rechargeState.visible || cardState.visible || passwordState.visible ||
            rechargeState.loading || cardState.loading || passwordState.loading || feeOpening != null -> null
        layers.lastOrNull() == Screen.Profile -> ReadPage.Profile
        layers.lastOrNull() == Screen.Account -> ReadPage.Account
        layers.isNotEmpty() -> null
        else -> ReadPage.entries[pagerState.currentPage]
    }
    val activeReadPage = readPage.takeIf { foreground }
    val readEnvironment = ReadEnvironment(
        page = activeReadPage,
        foreground = foreground,
        online = network.online,
        epoch = network.epoch,
        paymentVisible = paymentPageSelected && !paymentPageCovered,
        paymentCovered = paymentPageCovered,
        accountVisible = accountPageSelected,
        resumeEpoch = foregroundState.epoch,
    )

    val readLifecycle = LocalLifecycleOwner.current.lifecycle
    val latestReadEnvironment by rememberUpdatedState(readEnvironment)
    val publishReadEnvironment = remember(viewModel, myModel, dormModel, billViewModel) {
        { environment: ReadEnvironment ->
            viewModel.onReadEnvironment(environment)
            myModel.onReadEnvironment(environment)
            dormModel.onReadEnvironment(environment)
            billViewModel.onReadEnvironment(environment)
        }
    }
    // Publish normal page/query changes from composition, but revoke reads synchronously at
    // ON_STOP: a stopped Activity may not render another frame to run this LaunchedEffect.
    LaunchedEffect(readEnvironment, state.username, billState.readIdentity, readLifecycle) {
        publishReadEnvironment(if (readLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) readEnvironment
            else readEnvironment.copy(page = null, foreground = false))
    }
    DisposableEffect(publishReadEnvironment, readLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                publishReadEnvironment(latestReadEnvironment.copy(page = null, foreground = false))
            }
        }
        readLifecycle.addObserver(observer)
        onDispose {
            readLifecycle.removeObserver(observer)
            publishReadEnvironment(ReadEnvironment.Inactive)
        }
    }
    LaunchedEffect(isActive) {
        if (!isActive) feeModel.dismiss()
    }
    LaunchedEffect(isActive, foregroundState, networkState.value.online, feeEntry) {
        feeModel.restoreIfNeeded(isActive && foreground, state.preview || networkState.value.online == true)
    }
    LaunchedEffect(isActive, foregroundState, networkState.value.online, rechargeState.visible, rechargeState.loading) {
        rechargeModel.restoreIfNeeded(isActive && foreground, state.preview || networkState.value.online == true)
    }
    LaunchedEffect(isActive, foregroundState, networkState.value.online, cardState.visible, cardState.loading,
        passwordState.visible, passwordState.loading) {
        val allowed = state.preview || networkState.value.online == true
        cardModel.restoreIfNeeded(isActive && foreground, allowed)
        passwordModel.restoreIfNeeded(isActive && foreground, allowed)
    }
    PaymentMotionEffect(
        enabled = settings.paymentMotionDetection.value && isActive && pagerState.currentPage == 0 &&
            !pagerState.isScrollInProgress && layers.isEmpty() &&
            feeOpening == null && !dormPaymentVisible && !rechargeState.visible && !rechargeState.loading && !cardState.visible &&
            !cardState.loading && !passwordState.visible && !passwordState.loading &&
            !state.preview && !state.needsLogin && state.account != null && state.problem == null && paymentSuccess == null,
        username = state.username, model = viewModel,
    )
    // Automatic results stay inline; user-opened details are confined to pages with an update entry.
    val updatePromptAllowed = isActive &&
        (layers.lastOrNull() == Screen.Settings || layers.isEmpty())
    LaunchedEffect(updatePromptAllowed, updateState.detailsPending) {
        updateModel.presentIfAllowed(updatePromptAllowed)
    }
    val updateNotice: @Composable () -> Unit = {
        InlineUpdateNotice(updateState, updateModel::openDetails, updateModel::dismissNotice)
    }
    fun open(screen: Screen) {
        if (isActive) navigation.open(screen)
    }
    fun close() {
        if (isActive) navigation.close()
    }
    fun lifeCommandRunning(): Boolean {
        val panggui = lifeModel.state.value
        val bike = hellobikeModel.state.value
        return panggui.waterBusy || panggui.laundryBusy || panggui.paymentLaunch != null ||
            hui798Model.state.value.busy || bike.busy || bike.paymentInFlight
    }
    fun openLifeScanner(replaceRoute: Boolean = false): Boolean {
        if (!isActive || scannerOpen || lifeCommandRunning()) return false
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return false
        scannerOpen = true
        scannerScope = navigation.scope
        if (externalScannerLauncher == null) {
            inlineScannerError = null
            if (replaceRoute) navigation.close()
            open(Screen.Scanner)
            return true
        }
        return try {
            externalScannerLauncher.invoke()
            if (replaceRoute) navigation.close()
            true
        } catch (_: Exception) {
            scannerOpen = false
            scannerScope = null
            platformShowToast(context, "无法启动相机")
            false
        }
    }
    fun connectLifeAccount() {
        if (!isActive || layers.isNotEmpty()) return
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
        hui798Model.dismissLogin()
        hellobikeModel.dismissLogin()
        lifeModel.connectAccount()
    }
    fun connectHui798Account() {
        if (!isActive || layers.isNotEmpty()) return
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
        lifeModel.dismissLogin()
        hellobikeModel.dismissLogin()
        hui798Model.connectAccount()
    }
    fun connectHellobikeAccount() {
        if (!isActive || layers.isNotEmpty() || !allowOnlineEntry(context, networkState.value.online, state.preview)) return
        lifeModel.dismissLogin(); hui798Model.dismissLogin()
        hellobikeModel.connectAccount()
    }
    fun manageLifeLogin(provider: LifeProvider, change: Boolean) {
        if (!isActive || !allowOnlineEntry(context, networkState.value.online, state.preview)) return
        val opened = when (provider) {
            LifeProvider.Hui798 -> { lifeModel.dismissLogin(); hellobikeModel.dismissLogin(); hui798Model.manageLogin(change) }
            LifeProvider.Panggui -> { hui798Model.dismissLogin(); hellobikeModel.dismissLogin(); lifeModel.manageLogin(change) }
            LifeProvider.Hellobike -> { lifeModel.dismissLogin(); hui798Model.dismissLogin(); hellobikeModel.manageLogin(change) }
        }
        if (!opened) platformShowToast(context, "正在处理请求，请稍后重试")
    }
    fun checkLifeAccount(provider: LifeProvider) {
        if (!isActive || !allowOnlineEntry(context, networkState.value.online, state.preview)) return
        when (provider) {
            LifeProvider.Hui798 -> hui798Model.checkAccount(force = true)
            LifeProvider.Panggui -> lifeModel.checkAccount(force = true)
            LifeProvider.Hellobike -> hellobikeModel.checkAccount(force = true)
        }
    }
    // Sources and navigation must use the same complete key; expansion matches routes by value.
    fun lifeSessionRoute(provider: LifeProvider, feature: LifeFeature, sessionId: String): Screen.LifeDevice =
        Screen.LifeDevice(provider, feature, sessionId = sessionId,
            account = when (provider) {
                LifeProvider.Panggui -> lifeModel.restorationOwner
                LifeProvider.Hui798 -> hui798Model.restorationOwner
                LifeProvider.Hellobike -> hellobikeModel.restorationOwner
            }, skuId = if (provider == LifeProvider.Panggui) when (feature) {
                LifeFeature.Water -> lifeState.waterSessions.firstOrNull { it.sessionId == sessionId }?.skuId
                LifeFeature.Laundry -> lifeState.laundrySessions.firstOrNull { it.sessionId == sessionId }?.skuId
                LifeFeature.Ride -> null
            }?.takeIf(String::isNotBlank) else null)
    fun openLifeSession(feature: LifeFeature, sessionId: String) {
        if (!isActive) return
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
        if (!lifeModel.openSession(feature, sessionId)) return
        navigation.showLife(lifeSessionRoute(LifeProvider.Panggui, feature, sessionId), LifeEntryOrigin.User)
    }
    fun openHui798Session(id: String) {
        if (!isActive || hui798State.busy) return
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
        if (!hui798Model.openSession(id)) return
        navigation.showLife(lifeSessionRoute(LifeProvider.Hui798, LifeFeature.Water, id), LifeEntryOrigin.User)
    }
    fun openHellobikeSession(id: String) {
        if (!isActive || hellobikeState.busy || hellobikeState.paymentInFlight || !allowOnlineEntry(context, networkState.value.online, state.preview)) return
        if (!hellobikeModel.openSession(id)) return
        navigation.showLife(lifeSessionRoute(LifeProvider.Hellobike, LifeFeature.Ride, id), LifeEntryOrigin.User)
    }
    LaunchedEffect(scannerResult, isActive, navigation.scope, foreground, lifeState.restoring, hui798State.restoring,
        hellobikeState.restoring) {
        val result = scannerResult ?: return@LaunchedEffect
        if (!isActive || !foreground) return@LaunchedEffect
        if (scannerScope != navigation.scope) {
            scannerResult = null
            return@LaunchedEffect
        }
        val route = result.route()
        if (route == null) {
            scannerResult = null
            platformShowToast(context, "未识别到支持的设备")
            return@LaunchedEffect
        }
        // An Activity result can arrive after process recreation, before the platform store loads.
        val restoring = when (route.provider) {
            LifeProvider.Panggui -> lifeModel.state.value.restoring
            LifeProvider.Hui798 -> hui798Model.state.value.restoring
            LifeProvider.Hellobike -> hellobikeModel.state.value.restoring
        }
        if (restoring) return@LaunchedEffect
        scannerResult = null
        val opened = !lifeCommandRunning() && when (route.provider) {
            LifeProvider.Panggui -> lifeModel.restoreDevice(route.feature, route.code, null)
            LifeProvider.Hui798 -> hui798Model.openDevice(route.code)
            LifeProvider.Hellobike -> hellobikeModel.openDevice(route.code)
        }
        if (!opened) {
            platformShowToast(context, "正在处理请求，请稍后重试")
            return@LaunchedEffect
        }
        navigation.showLife(Screen.LifeDevice(route.provider, route.feature, deviceId = route.code,
            account = when (route.provider) {
                LifeProvider.Panggui -> lifeModel.restorationOwner
                LifeProvider.Hui798 -> hui798Model.restorationOwner
                LifeProvider.Hellobike -> hellobikeModel.restorationOwner
            }), LifeEntryOrigin.Scanner)
    }
    // Apply a restored route only after its encrypted platform store is ready.
    val hostedLifeRoute = layers.lastOrNull { it != Screen.Scanner } as? Screen.LifeDevice
    LaunchedEffect(hostedLifeRoute, lifeState.paymentRestorePending, hellobikeState.paymentRestorePending, lifeState.cancelOrderConfirmation) {
        if (hostedLifeRoute?.provider != LifeProvider.Panggui) lifeModel.discardRestoredPayment()
        if (hostedLifeRoute?.provider != LifeProvider.Hellobike) hellobikeModel.discardRestoredPayment()
        if (hostedLifeRoute?.provider != LifeProvider.Panggui || hostedLifeRoute.sessionId != lifeState.cancelOrderConfirmation)
            lifeModel.dismissLaundryCancellation()
    }
    val lifeStoreReady = when (lifeProvider) {
        LifeProvider.Panggui -> !lifeState.restoring
        LifeProvider.Hui798 -> !hui798State.restoring
        LifeProvider.Hellobike -> !hellobikeState.restoring
    }
    val lifeOwner = when (lifeProvider) {
        LifeProvider.Panggui -> lifeModel.restorationOwner
        LifeProvider.Hui798 -> hui798Model.restorationOwner
        LifeProvider.Hellobike -> hellobikeModel.restorationOwner
    }
    // Provider state is part of the key so a temporary busy command is retried when it becomes idle;
    // a busy provider is a temporary refusal, not proof that the saved record is gone.
    LaunchedEffect(lifeRoute, lifeStoreReady, lifeOwner, foreground, isActive, network.online,
        lifeState, hui798State, hellobikeState) {
        val route = lifeRoute ?: return@LaunchedEffect
        if (!isActive || !foreground || !lifeStoreReady) return@LaunchedEffect
        if (!navigation.needsLifeRestore(route)) {
            if (route.account != null && route.account != lifeOwner) {
                lifeModel.discardRestoredPayment(); lifeModel.dismissLaundryCancellation(); hellobikeModel.discardRestoredPayment()
                navigation.close()
                platformShowToast(context, "生活服务账户已变化，请重新选择设备")
            }
            return@LaunchedEffect
        }
        val result = when (route.provider) {
            LifeProvider.Panggui -> restoreLifeRoute(route, network.online, lifeModel)
            LifeProvider.Hui798 -> restoreLifeRoute(route, network.online, hui798Model)
            LifeProvider.Hellobike -> restoreLifeRoute(route, network.online, hellobikeModel)
        }
        when (result) {
            LifeRouteRestore.Restored -> navigation.lifeRestored()
            LifeRouteRestore.WaitingForAccount, LifeRouteRestore.WaitingForNetwork, LifeRouteRestore.WaitingForIdle -> Unit
            LifeRouteRestore.AccountChanged, LifeRouteRestore.Missing -> {
                when (route.provider) {
                    LifeProvider.Panggui -> lifeModel.discardRestoredPayment()
                    LifeProvider.Hellobike -> hellobikeModel.discardRestoredPayment()
                    LifeProvider.Hui798 -> Unit
                }
                navigation.close()
                platformShowToast(context, if (result == LifeRouteRestore.AccountChanged) "生活服务账户已变化，请重新选择设备"
                    else "设备或订单记录已失效，请重新选择")
            }
        }
    }

    // Route is a one-way projection of state; it never gates rendering or state transitions.
    LaunchedEffect(lifeRoute, lifeStoreReady, lifeOwner, isActive, lifeState, hui798State, hellobikeState) {
        val route = lifeRoute ?: return@LaunchedEffect
        if (!isActive || !lifeStoreReady || navigation.needsLifeRestore(route) || route.account != null && route.account != lifeOwner) return@LaunchedEffect
        val current = when (route.provider) {
            LifeProvider.Panggui -> projectLifeRoute(route, lifeModel.state.value, lifeOwner)
            LifeProvider.Hui798 -> projectLifeRoute(route, hui798Model.state.value, lifeOwner)
            LifeProvider.Hellobike -> projectLifeRoute(route, hellobikeModel.state.value, lifeOwner)
        } ?: return@LaunchedEffect
        if (current != route) navigation.updateLife(current)
    }
    fun openFee(project: FeeProject, requestedRoom: FeeRoomBinding? = null, saveOnly: Boolean = false,
        meterKind: DormMeterKind? = null) {
        if (!isActive) return
        if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
        rechargeModel.dismiss()
        cardModel.dismiss()
        passwordModel.dismiss()
        feeModel.open(project, state.username, state.preview, requestedRoom, saveOnly, meterKind)
    }
    fun openBillStats() {
        if (!isActive) return
        billViewModel.openStats()
    }
    fun openBillDetail(record: BillRecord) {
        if (!isActive) return
        billViewModel.openDetail(record)
        open(Screen.BillDetail(billViewModel.reference(record)))
    }
    fun recharge() {
        if (isActive && feeOpening == null && !passwordState.loading && !cardState.loading && !rechargeState.loading) {
            if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
            cardModel.dismiss(); passwordModel.dismiss()
            rechargeModel.open(state.username, state.account?.account, state.preview)
        }
    }
    fun cardAction(action: CampusCardAction) {
        if (isActive) {
            if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return
            feeModel.dismiss()
            rechargeModel.dismiss()
            if (action == CampusCardAction.ChangePassword) {
                cardModel.dismiss(); passwordModel.open(state.username, state.preview)
            } else {
                passwordModel.dismiss(); cardModel.dismiss(); cardModel.open(action, state.username, state.preview)
            }
        }
    }
    // Root tabs return to payment; secondary pages and popups keep their own back handling.
    platformBackHandler(
        enabled = isActive && layers.isEmpty() && !dormPaymentVisible &&
            (tabs.selectedPage != 0 || pagerState.currentPage != 0),
    ) {
        tabs.animateToPage(0)
    }

    val wideScreen = isMainNavigationWideScreen()
    val swipeDirection = when {
        !settings.swipeBack.value -> NavSwipeDirection.None
        LocalLayoutDirection.current == LayoutDirection.Rtl -> NavSwipeDirection.RightToLeft
        else -> NavSwipeDirection.LeftToRight
    }
    val navigationTransition = miuixNavigationTransition(settings.navTransitionStyle.value)
    val lifeTransition = remember(navigationTransition, navigation.lifeEntryOrigin) {
        when (navigation.lifeEntryOrigin) {
            LifeEntryOrigin.Scanner, LifeEntryOrigin.Restored -> scannerNavigationTransition(navigationTransition)
            LifeEntryOrigin.User, null -> navigationTransition
        }
    }
    val navigationEffects = rememberMiuixNavigationEffects(wideScreen = wideScreen, transitionStyle = settings.navTransitionStyle.value)
    CompositionLocalProvider(LocalReadOffline provides (network.online == false)) {
        // Chrome stays outside page transitions; glass chrome samples the pane beneath it.
        MainNavigationHost(settings, tabs.selectedPage, { page ->
            if (isActive) {
                navigation.returnToMain()
                tabs.animateToPage(page)
            }
        }) {
            NavDisplay(
                backStack = backStack,
                onBack = ::close,
                transition = navigationTransition,
                effects = navigationEffects,
            ) {
                appEntries(swipeDirection, lifeTransition) { screen ->
                    Box(Modifier.fillMaxSize().mainNavigationPageInsets()
                        .then(if (screen is Screen.LifeDevice) Modifier.testTag("life-device-route") else Modifier)) {
                        if (screen == Screen.Main) {
                            BarBlurHost(settings.blurBottomBar.value, false) {
                                MainNavigationScaffold(settings, tabs.selectedPage, tabs::animateToPage, railOutside = true,
                                    onScan = { openLifeScanner() },
                                    scanEnabled = isActive && !lifeState.waterBusy && !lifeState.laundryBusy && !hui798State.busy &&
                                        !hellobikeState.busy && lifeState.paymentLaunch == null && !hellobikeState.paymentInFlight)
                                    { padding ->
                                    // Match SonyPods: full-bleed content and a constant 28dp scroll margin.
                                    BarBackdropContent(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                                        val bottom = padding.calculateBottomPadding() + 28.dp
                                        val fling = PagerDefaults.flingBehavior(pagerState,
                                            snapAnimationSpec = PagerNavigationSpringSpec)
                                        HorizontalPager(
                                            state = pagerState, modifier = Modifier.fillMaxSize()
                                                .pagerGestureOverride(pagerState, fling).then(
                                                if (!pagerState.isScrollInProgress)
                                                    Modifier.testTag("main-pager-ready-${pagerState.settledPage}")
                                                else Modifier),
                                            verticalAlignment = Alignment.Top,
                                            userScrollEnabled = false,
                                            flingBehavior = fling,
                                            pageNestedScrollConnection = PagerGestureNestedScrollConnection,
                                        ) { page ->
                                            when (page) {
                                                0 -> PaymentPage(
                                                    state, settings, bottom,
                                                    updateNotice = updateNotice,
                                                    onRefresh = { if (isActive) viewModel.refresh(manual = true) },
                                                    onRecharge = ::recharge,
                                                    rechargeLoading = rechargeState.loading && !rechargeState.visible,
                                                    isActive = paymentPageSelected && !paymentPageCovered,
                                                    isVisible = paymentPageSelected,
                                                    onScan = { openLifeScanner() },
                                                    showScanAction = !settings.floatingBottomBar.value || shouldShowMainNavigationRail(settings),
                                                    scanEnabled = !lifeState.waterBusy && !lifeState.laundryBusy && !hui798State.busy && !hellobikeState.busy &&
                                                        lifeState.paymentLaunch == null && !hellobikeState.paymentInFlight,
                                                    lifeLoginExpired = pangguiConnection.status == LifeAccountStatus.Expired,
                                                    onLifeLogin = ::connectLifeAccount,
                                                    hui798LoginExpired = hui798Connection.status == LifeAccountStatus.Expired,
                                                    onHui798Login = ::connectHui798Account,
                                                    hellobikeLoginExpired = hellobikeConnection.status == LifeAccountStatus.Expired,
                                                    onHellobikeLogin = ::connectHellobikeAccount,
                                                    additionalLifeEntries = hui798State.sessions.filter { it.active }.map { session -> LifeDeviceStatusEntry(LifeFeature.Water,
                                                        hui798State.sessionErrors[session.sessionId]?.let { "状态异常" } ?: when (session.phase) {
                                                            WaterPhase.Ended -> "已完成"
                                                            WaterPhase.Starting -> if (session.uncertain) "启动结果未知" else "正在启动"
                                                            WaterPhase.Stopping -> "正在结束"
                                                            else -> "用水中"
                                                        }, session.device.name, "慧生活798", "hui798-${session.sessionId}", !session.active,
                                                        progress = if (session.active) null else 1f, dismissible = session.canDismissRecord(hui798State.sessionErrors[session.sessionId]),
                                                        onOpen = { openHui798Session(session.sessionId) },
                                                        route = lifeSessionRoute(LifeProvider.Hui798, LifeFeature.Water, session.sessionId),
                                                        onDismiss = { hui798Model.dismissSession(session.sessionId) }) } +
                                                        hellobikeState.sessions.map { session -> LifeDeviceStatusEntry(LifeFeature.Ride,
                                                            hellobikeState.sessionErrors[session.sessionId]?.let { "状态异常" } ?: session.title,
                                                            "哈啰单车", session.region?.label.orEmpty().ifBlank { "哈啰" }, "hellobike-${session.sessionId}",
                                                            completed = session.dismissible, progress = if (session.dismissible) 1f else null,
                                                            dismissible = session.canDismissRecord(hellobikeState.sessionErrors[session.sessionId]),
                                                            onOpen = { openHellobikeSession(session.sessionId) },
                                                            route = lifeSessionRoute(LifeProvider.Hellobike, LifeFeature.Ride, session.sessionId),
                                                            onDismiss = { hellobikeModel.dismissSession(session.sessionId) }) },
                                                    waterSessions = lifeState.waterSessions, laundrySessions = lifeState.laundrySessions,
                                                    lifeSessionErrors = lifeState.sessionErrors,
                                                    lifeSessionRoute = { feature, sessionId -> lifeSessionRoute(LifeProvider.Panggui, feature, sessionId) },
                                                    onOpenLifeSession = ::openLifeSession,
                                                    onDismissLifeSession = lifeModel::dismissSession,
                                                    onUnlost = {
                                                        val account = state.account?.account
                                                        if (isActive && account != null && state.accountCard?.let { it.account == account && it.lost && !it.frozen } == true &&
                                                            feeOpening == null && !rechargeState.loading && !cardState.loading && !passwordState.loading) {
                                                            if (!allowOnlineEntry(context, networkState.value.online, state.preview)) return@PaymentPage
                                                            rechargeModel.dismiss()
                                                            passwordModel.dismiss()
                                                            cardModel.openUnlost(state.username, account, state.preview)
                                                        }
                                                    },
                                                    unlostLoading = cardState.action == CampusCardAction.Unlost && cardState.loading,
                                                    unlostEnabled = feeOpening == null && !rechargeState.loading && !cardState.loading && !passwordState.loading,
                                                )
                                                1 -> HallPage(
                                                    updateNotice = updateNotice,
                                                    settings = settings,
                                                    bottomPadding = bottom,
                                                    onOpenFee = { openFee(it) },
                                                    dorm = dormState,
                                                    isActive = isActive && pagerState.currentPage == 1 && layers.isEmpty(),
                                                    onRefreshDorm = dormModel::refresh,
                                                    onOpenDormFee = { project, target, kind ->
                                                        openFee(project, target, meterKind = kind)
                                                    },
                                                    onSelectRoom = dormModel::selectRoom, onRemoveRoom = dormModel::remove,
                                                    onAddRoom = { openFee(it, saveOnly = true) },
                                                    feeOpening = feeOpening, feeOpeningTarget = feeTarget,
                                                    onOpenCardService = ::cardAction,
                                                    othersRechargeLoading = cardState.loading && cardState.action == CampusCardAction.OthersRecharge,
                                                )
                                                2 -> BillPage(
                                                    updateNotice = updateNotice,
                                                    state = billState,
                                                    settings = settings,
                                                    onBack = { tabs.animateToPage(0) },
                                                    onRefresh = billViewModel::refresh,
                                                    onLoadMore = billViewModel::loadMore,
                                                    onDateSelected = { filter ->
                                                        if (filter != billState.dateFilter) analytics.filterApplied(AnalyticsFilter.Date)
                                                        billViewModel.selectDate(filter)
                                                    },
                                                    onFiltersApplied = billViewModel::applyFilters,
                                                    onSearch = billViewModel::search,
                                                    onSearchConfirmed = { cleared -> analytics.filterApplied(if (cleared) AnalyticsFilter.Clear else AnalyticsFilter.Search) },
                                                    onOpenStats = ::openBillStats,
                                                    onShowDetails = billViewModel::showDetails,
                                                    onStatsTypeChange = billViewModel::selectStatsType,
                                                    onRefreshStats = billViewModel::refreshStats,
                                                    onOpenDetail = ::openBillDetail,
                                                    isActive = isActive && pagerState.currentPage == 2 && layers.isEmpty(),
                                                    showBack = false,
                                                    bottomPadding = bottom,
                                                )
                                                3 -> MyPage(
                                                    updateNotice = updateNotice,
                                                    state = myState, payment = state, settings = settings, bottomPadding = bottom,
                                                    customAvatar = customAvatar,
                                                    avatarImage = avatarImage, avatarPending = avatarPending,
                                                    isActive = isActive && pagerState.currentPage == 3 && layers.isEmpty(),
                                                    onRefresh = { myModel.refresh(); viewModel.refreshAccount(manual = true) },
                                                    onProfile = { open(Screen.Profile) }, onAccount = { open(Screen.Account) },
                                                    onBills = { billViewModel.showCurrentMonth(); tabs.animateToPage(2) },
                                                    onRecharge = ::recharge, rechargeLoading = rechargeState.loading && !rechargeState.visible,
                                                    onCardAction = ::cardAction,
                                                    manageLoading = cardState.loading && cardState.action == CampusCardAction.ManageState,
                                                    passwordLoading = passwordState.loading,
                                                    onSettings = { open(Screen.Settings) }, onAbout = { open(Screen.About) },
                                                )
                                            }
                                        }
                                    }
                                    PaymentSuccessDialog(paymentSuccess, viewModel::dismissPaymentSuccess)
                                    CardServiceDialog(
                                        cardState, cardModel::dismiss, cardModel::selectCard, cardModel::changeCard,
                                        cardModel::refreshCaptcha, cardModel::clearRecipient, cardModel::queryRecipient,
                                        cardModel::selectRecipient, cardModel::continueRecharge, cardModel::retryRecipientConfig, cardModel::inputEdited,
                                        savedDraft = cardModel.form.collectAsStateWithLifecycle().value,
                                        onDraftChanged = cardModel::updateForm, onRetryRestore = cardModel::retryRestore,
                                    )
                                    CardPasswordDialog(passwordState, passwordModel::dismiss, passwordModel::selectCard,
                                        passwordModel::submit, passwordModel::inputEdited, passwordModel::retryRestore)
                                    // Keep recharge under the root Scaffold so its overlay has a popup host.
                                    RechargeDialog(
                                        rechargeState, onDismiss = rechargeModel::dismiss, onSubmit = rechargeModel::submit,
                                        onCheck = rechargeModel::checkResult, onInputEdited = rechargeModel::inputEdited,
                                        savedDraft = rechargeModel.form.collectAsStateWithLifecycle().value,
                                        onDraftChanged = rechargeModel::updateForm, onRetry = rechargeModel::retryRestore,
                                        onFinish = {
                                            rechargeModel.finish()
                                        },
                                    )
                                    HallFeeDialog(
                                        state = feeState, visible = isActive && dormPaymentVisible,
                                        project = feeProject, fixedTarget = feeTarget, saveOnly = feeSaveOnly,
                                        meterKind = feeEntry?.meterKind,
                                        onDismiss = feeModel::dismiss,
                                        onSelect = feeModel::select,
                                        onRetry = feeModel::retry,
                                        onRoomAction = feeModel::requestRoomAction, onConfirmRoomAction = feeModel::confirmRoomAction,
                                        onDismissRoomDialog = feeModel::dismissRoomDialog, onConsumeRoomNotice = feeModel::consumeRoomNotice,
                                        onCreate = feeModel::createWithMethod, onMethod = feeModel::chooseMethod,
                                        onProject = {
                                            if (feeEntry?.fixed == null) feeModel.selectFamilyProject(it)
                                        }, onMeterKind = feeModel::selectDormMeterKind,
                                        bindingProjects = dormState.bindingProjects,
                                        onPayAccount = feeModel::payAccount, onCancelPayment = feeModel::cancelPayment, onInputEdited = feeModel::inputEdited,
                                        onContinuePayment = feeModel::continuePayment,
                                        onCheck = feeModel::checkResult,
                                        onFinish = feeModel::dismiss,
                                        savedDraft = feeDraft, onDraftChanged = feeModel::updateForm,
                                        fixedSelection = feeEntry?.fixed,
                                    )
                                }
                            }
                        } else {
                            when (screen) {
                                Screen.Profile -> PersonalProfilePage(myState, settings, ::close, myModel::refresh,
                                    onAvatar = if (isActive && layers.lastOrNull() == Screen.Profile) avatarModel::open else null,
                                    customAvatar = customAvatar, avatarImage = avatarImage, avatarPending = avatarPending)
                                Screen.Account -> AccountDetailPage(state, settings, ::close, ::recharge,
                                    rechargeLoading = rechargeState.loading && !rechargeState.visible,
                                    onRefresh = { viewModel.refreshAccount(manual = true) })
                                Screen.About -> AboutPage(PaddingValues(bottom = 28.dp), isActive && layers.lastOrNull() == Screen.About,
                                    onOpenReferences = { open(Screen.References) }, onBack = ::close,
                                    blurTopBar = settings.blurTopBar.value)
                                Screen.Scanner -> {
                                    val attempt = navigation.scannerAttempt
                                    val scanActive = isActive && foreground && navigation.scannerActive(attempt)
                                    fun finishScan(result: LifeScannerResult?) {
                                        if (!scanActive || !navigation.finishScanner(attempt)) return
                                        inlineScannerError = null
                                        scannerOpen = false
                                        scannerResult = result
                                    }
                                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                                        LifeScannerPage(
                                            state = LifeDevicesUiState(restoring = false, scanning = true, error = inlineScannerError),
                                            active = scanActive,
                                            onBack = { finishScan(null) },
                                            onScanned = { raw ->
                                                if (scanActive && navigation.scannerActive(attempt)) {
                                                    val result = LifeScannerResult(raw)
                                                    if (result.route() == null) inlineScannerError = "未知设备"
                                                    else finishScan(result)
                                                }
                                            },
                                            recognitionStartAllowed = scanActive,
                                            onManualScanned = { route -> finishScan(LifeScannerResult(route.code, route.provider)) },
                                        )
                                    }
                                }
                                is Screen.BillDetail -> {
                                    val detailActive = isActive && foreground && backStack.lastOrNull() == screen
                                    LaunchedEffect(screen, detailActive, network.online, billState.needsLogin, billState.restoringSelection) {
                                        billViewModel.restoreDetail(screen.bill, detailActive, network.online)
                                    }
                                    DisposableEffect(screen) { onDispose { billViewModel.restoreDetail(screen.bill, false, null) } }
                                    BillDetailPage(billState.detail?.takeIf { it.stableId == screen.bill.id }, settings,
                                        loading = billState.detailLoading, error = billState.detailError,
                                        onRetry = { billViewModel.restoreDetail(screen.bill, detailActive, network.online, retry = true) }) { close() }
                                }
                                is Screen.LifeDevice -> if (navigation.needsLifeRestore(screen)) {
                                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (network.online == false) Text("联网后继续恢复设备") else CircularProgressIndicator()
                                        Spacer(Modifier.height(24.dp))
                                        Button(::close) { Text("返回") }
                                    }
                                } else when (screen.provider) {
                                    LifeProvider.Hui798 -> Hui798DevicePage(hui798Model.state.observeLatest(hui798Collected), settings, hui798Model,
                                        active = isActive && backStack.lastOrNull() == screen, onScan = { openLifeScanner() }, onBack = ::close)
                                    LifeProvider.Hellobike -> HellobikeDevicePage(hellobikeModel.state.observeLatest(hellobikeCollected), settings, hellobikeModel,
                                        active = isActive && backStack.lastOrNull() == screen, onScan = { openLifeScanner() }, onBack = ::close)
                                    LifeProvider.Panggui -> {
                                        val state = lifeModel.state.observeLatest(lifeCollected)
                                        if (state.scanning) {
                                            // Old saved scan routes and exception rescans use the same Activity entry.
                                            // Only leave the page once the camera really opened; otherwise keep a retry.
                                            var scannerFailed by remember(screen) { mutableStateOf(false) }
                                            fun requestScanner() {
                                                scannerFailed = !openLifeScanner(replaceRoute = true)
                                            }
                                            LaunchedEffect(screen, isActive, foreground) {
                                                if (isActive && foreground && backStack.lastOrNull() == screen) requestScanner()
                                            }
                                            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
                                                contentAlignment = Alignment.Center) {
                                                if (scannerFailed) Button(onClick = {
                                                    // A restored true from a dead process must not block an explicit retry.
                                                    scannerOpen = false
                                                    requestScanner()
                                                }) { Text("重新扫码") }
                                            }
                                        } else LifeDevicePage(state, settings, lifeModel,
                                            active = isActive && backStack.lastOrNull() == screen, onBack = ::close,
                                            onRequestScan = { openLifeScanner() })
                                    }
                                }
                                else -> SecondaryPage(
                                    screen = screen,
                                    settings = settings,
                                    onBack = { close() },
                                    onTheme = { open(Screen.Theme) },
                                    onLogout = { if (isActive) onLogout() },
                                    updateState = updateState,
                                    onCheckUpdates = updateModel::checkManually,
                                    lifeAccounts = managedAccounts,
                                    active = isActive && layers.lastOrNull() == screen,
                                    onCheckLifeAccount = ::checkLifeAccount,
                                    onLoginLifeAccount = { manageLifeLogin(it, false) },
                                    onRemoveLifeAccount = { provider ->
                                        if (isActive) {
                                            when (provider) {
                                                LifeProvider.Hui798 -> hui798Model.removeAccount()
                                                LifeProvider.Panggui -> lifeModel.removeAccount()
                                                LifeProvider.Hellobike -> hellobikeModel.removeAccount()
                                            }
                                        }
                                    },
                                    onHellobikeAccount = { open(Screen.HellobikeAccount) },
                                    hellobikeModel = hellobikeModel, hellobikeCardsState = hellobikeCardsState,
                                    onChangeHellobike = { manageLifeLogin(LifeProvider.Hellobike, true) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    LifeDeviceLoginSheet(lifeState, lifeModel, active = isActive && !state.needsLogin)
    Hui798LoginSheet(hui798State, hui798Model, active = isActive && !state.needsLogin)
    HellobikeLoginSheet(hellobikeState, hellobikeModel, active = isActive && !state.needsLogin && !state.preview)
    AppUpdateDialog(updateState.copy(visible = isActive && !state.needsLogin && updateState.visible),
        onSkip = updateModel::skip, onDownload = onInstallUpdate, onDismiss = updateModel::ignore)
    AvatarEditor(avatarModel, avatarState, collectedMyState.avatar,
        active = isActive && !state.needsLogin && layers.lastOrNull() == Screen.Profile &&
            avatarState.owner == state.username && avatarState.preview == state.preview)
}

@Composable
private fun SecondaryPage(
    screen: Screen,
    settings: ThemeSettings,
    onBack: () -> Unit,
    onTheme: () -> Unit,
    onLogout: () -> Unit,
    updateState: AppUpdateUiState,
    onCheckUpdates: () -> Unit,
    lifeAccounts: List<ManagedLifeAccount>,
    active: Boolean,
    onCheckLifeAccount: (LifeProvider) -> Unit,
    onLoginLifeAccount: (LifeProvider) -> Unit,
    onRemoveLifeAccount: (LifeProvider) -> Unit,
    onHellobikeAccount: () -> Unit,
    hellobikeModel: HellobikeViewModel,
    hellobikeCardsState: HellobikeCardsState,
    onChangeHellobike: () -> Unit,
) {
    var showLogout by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) showLogout = false }
    val title = when (screen) {
        Screen.Settings -> stringResource(Res.string.settings_title)
        Screen.HellobikeAccount -> "哈啰"
        Screen.Theme -> stringResource(Res.string.theme_title)
        Screen.References -> stringResource(Res.string.about_references)
        else -> ""
    }
    val scroll = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    BarBlurHost(false, settings.blurTopBar.value) {
        Scaffold(topBar = {
            BlurredBar(topGradient = true) {
                TopAppBar(title = title, largeTitle = title, color = Color.Transparent, scrollBehavior = scroll,
                    modifier = if (screen == Screen.Theme) Modifier.testTag("theme-top-bar") else Modifier,
                    isContentScrolled = listState.canScrollBackward,
                    navigationIcon = { IconButton(onClick = onBack) { AppBackIcon(contentDescription = "返回") } })
            }
        }) { padding ->
            BarBackdropContent(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                val modifier = Modifier.fillMaxSize().topBarOverscroll(scroll).nestedScroll(scroll.nestedScrollConnection)
                val contentPadding = PaddingValues(top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 28.dp, start = 16.dp, end = 16.dp)
                when (screen) {
                    Screen.Settings -> AppSettingsContent(modifier, contentPadding, settings, updateState,
                        onCheckUpdates, onTheme, lifeAccounts, active, onLogout = { showLogout = true },
                        onCheckAccount = onCheckLifeAccount, onLoginAccount = onLoginLifeAccount,
                        onRemoveAccount = onRemoveLifeAccount, scrollBehavior = scroll, onOpenHellobikeAccount = onHellobikeAccount,
                        listState = listState)
                    Screen.HellobikeAccount -> HellobikeAccountContent(modifier, contentPadding,
                        lifeAccounts.first { it.provider == LifeProvider.Hellobike }, hellobikeCardsState, hellobikeModel, active,
                        onLogin = { onLoginLifeAccount(LifeProvider.Hellobike) }, onChange = onChangeHellobike, scroll = scroll,
                        listState = listState)
                    Screen.Theme -> ThemeSettingsPage(
                        modifier = modifier, listState = listState, contentPadding = contentPadding,
                        themeMode = settings.themeMode, accentMode = settings.accentMode,
                        onThemeSelectionChange = settings::setThemeSelection,
                        floatingBottomBar = settings.floatingBottomBar, onFloatingBottomBarChange = settings::setFloating,
                        floatingBottomBarStyle = settings.floatingBottomBarStyle, onFloatingBottomBarStyleChange = settings::setFloatingStyle,
                        blurBottomBar = settings.blurBottomBar, onBlurBottomBarChange = settings::setBlurBottom,
                        blurTopBar = settings.blurTopBar, onBlurTopBarChange = settings::setBlurTop,
                        glassStyle = settings.glassStyle, onGlassStyleChange = settings::setGlassStyle,
                        swipeBack = settings.swipeBack, onSwipeBackChange = settings::setSwipeBack,
                        navTransitionStyle = settings.navTransitionStyle, onNavTransitionStyleChange = settings::setNavTransitionStyle,
                    )
                    Screen.References -> ReferencesPage(modifier, contentPadding, listState)
                    else -> Unit
                }
            }
            OverlayDialog(show = active && showLogout, title = "退出校园卡登录", summary = "退出后将清除本机保存的校园卡登录信息。生活服务账户可在设置中单独管理。",
                onDismissRequest = { showLogout = false }, renderInRootScaffold = true) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { showLogout = false }, modifier = Modifier.weight(1f)) { Text("取消") }
                    Button(onClick = { showLogout = false; onLogout() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确定") }
                }
            }
        }
    }
}
