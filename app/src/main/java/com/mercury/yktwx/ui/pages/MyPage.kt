package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.ui.components.AppBackIcon
import com.mercury.yktwx.ui.components.AppCard as Card
import com.mercury.yktwx.ui.components.AppTextButton as TextButton
import com.mercury.yktwx.ui.components.AppIconButton as IconButton
import com.mercury.yktwx.ui.components.AppTopAppBar as TopAppBar
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mercury.yktwx.MyUiState
import com.mercury.yktwx.PaymentUiState
import com.mercury.yktwx.data.*
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.components.*
import com.mercury.yktwx.ui.nav.AppRoute
import com.mercury.yktwx.ui.nav.appNavTransitionSource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MyPage(
    state: MyUiState, payment: PaymentUiState, settings: ThemeSettings, bottomPadding: Dp,
    isActive: Boolean, onRefresh: () -> Unit,
    onProfile: () -> Unit, onAccount: () -> Unit, onBills: () -> Unit,
    onRecharge: () -> Unit, rechargeLoading: Boolean,
    onCardAction: (CampusCardAction) -> Unit, manageLoading: Boolean, passwordLoading: Boolean,
    onSettings: () -> Unit, onAbout: () -> Unit,
    customAvatar: Boolean = false,
    avatarImage: android.graphics.Bitmap? = null, avatarPending: Boolean = false,
    updateNotice: @Composable () -> Unit = {},
) {
    val state = if (LocalReadOffline.current) state.offlineDisplay() else state
    val payment = if (LocalReadOffline.current) payment.offlineDisplay() else payment
    val dark = isSystemInDarkTheme()
    val balancePending = payment.balanceLoading || payment.accountLoading
    val cardPending = payment.cardStatusLoading
    val balanceError = rememberInitialReadError(payment.account != null, readError(payment.accountError, payment.accountErrorKind), !balancePending)
    val hasContent = state.profile != null || state.homeIdentity != null ||
        state.summary != null || state.counts != null || payment.account != null
    val initialError = rememberInitialReadError(hasContent,
        FeedbackText.firstError(readError(state.profileError, state.profileErrorKind), readError(state.homeIdentityError, state.homeIdentityErrorKind),
            readError(state.summaryError, state.summaryErrorKind), readError(state.countsError, state.countsErrorKind), readError(payment.accountError, payment.accountErrorKind)),
        state.loaded && !state.loading && !balancePending)
    val networkError = key(state.month) { rememberPageNetworkError(state.loading || balancePending || cardPending,
        hasContent, initialError,
        ReadRegion("资料", FeedbackText.networkError(readError(state.profileError, state.profileErrorKind),
            readError(state.homeIdentityError, state.homeIdentityErrorKind), readError(state.avatarError, state.avatarErrorKind)),
            state.profile != null || state.homeIdentity != null, state.loading),
        ReadRegion("余额", FeedbackText.networkError(balanceError, readError(payment.accountError, payment.accountErrorKind)), payment.account != null,
            balancePending),
        ReadRegion("卡状态", readError(payment.cardStatusError, payment.cardStatusErrorKind), payment.accountCard != null, cardPending),
        ReadRegion("本月概览", FeedbackText.networkError(readError(state.summaryError, state.summaryErrorKind), readError(state.countsError, state.countsErrorKind)),
            state.summary != null || state.counts != null, state.loading), restoringDisplay = state.restoringDisplay) }
    val scroll = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    val failureListState = rememberLazyListState()
    val topBarListState = if (initialError != null) failureListState else listState
    BarBlurHost(false, settings.blurTopBar.value) {
        Scaffold(topBar = {
            BlurredBar(topGradient = true) {
                DashboardTopBar("我的", scrollBehavior = scroll,
                    isContentScrolled = topBarListState.canScrollBackward)
            }
        }) { padding ->
            BarBackdropContent(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                DashboardPullToRefresh(loading = state.loading || balancePending || cardPending, onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp),
                    scrollBehavior = scroll) {
                InitialReadTransition(initialError, networkError, state.displayRestored) { displayedError ->
                    val showFailure = displayedError != null
                    // Only an empty pending shell is retained for the outgoing skeleton.
                    val state = if (!showFailure && (initialError != null || state.loading &&
                        state.profile == null && state.homeIdentity == null && state.summary == null && state.counts == null))
                        MyUiState(loading = true, avatar = state.avatar) else state
                    val identityPending = !state.profileLoaded && state.profile == null && state.homeIdentity == null && state.profileError == null
                    val studyPending = identityPending || !state.homeIdentityLoaded && state.homeIdentity == null &&
                        state.profile?.professionName.isNullOrBlank() && state.homeIdentityError == null
                    val summaryPending = !state.summaryLoaded && state.summary == null && state.summaryError == null
                    val countsPending = !state.countsLoaded && state.counts == null && state.countsError == null
                    LazyColumn(Modifier.fillMaxSize().topBarOverscroll(scroll).testTag("my-page-list"),
                        state = if (showFailure) failureListState else listState,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding() + 10.dp, bottom = bottomPadding + 24.dp, start = 16.dp, end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (showFailure) {
                            item {
                                Column {
                                    updateNotice()
                                    ReadUnavailable(checkNotNull(displayedError), Modifier.fillParentMaxHeight())
                                }
                            }
                        } else {
                        item {
                            Column {
                            PageReadNotice(networkError.takeIf { initialError == null }, 10.dp, errorMaxLines = Int.MAX_VALUE, loading =
                                (state.loading || balancePending || cardPending || isActive && !state.loaded) && (state.loaded || state.displayRestored),
                                failed = state.profileError != null || state.homeIdentityError != null || state.avatarError != null ||
                                    state.summaryError != null || state.countsError != null || payment.accountError != null || payment.cardStatusError != null) {
                                updateNotice()
                                ActionSurface(onClick = onProfile, shape = RoundedCornerShape(20.dp),
                                    feedbackStyle = PressFeedbackStyle.Group,
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "个人信息" }
                                        .appNavTransitionSource(AppRoute.Profile, cornerRadius = 20.dp,
                                            containerColor = MiuixTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp),
                                            sourceKey = "my-profile")) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        key(payment.username, state.profile?.sno.takeUnless { customAvatar }) {
                                            ProfileAvatar(state.avatar, 66.dp, customAvatar, avatarImage, avatarPending)
                                        }
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            ReadText(if (identityPending) null else state.homeIdentity?.name?.takeIf { it.isNotBlank() }
                                                ?: state.profile?.name?.takeIf { it.isNotBlank() } ?: "校园账户",
                                                Modifier.fillMaxWidth(), fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                                            ReadText(if (identityPending) null else state.homeIdentity?.sno
                                                ?: state.profile?.sno?.takeIf { it.isNotBlank() } ?: payment.username,
                                                Modifier.fillMaxWidth(), fontSize = 12.sp, lineHeight = 18.sp, fraction = .5f,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, sample = "000000000000")
                                            val study = state.homeIdentity?.let { listOf(it.thirdLevelDepartment, it.fourthLevelDepartment).filter(String::isNotBlank).joinToString(" · ") }
                                                ?: state.profile?.professionName.orEmpty()
                                            ReadText(if (studyPending) null else study.ifBlank { "资料" },
                                                modifier = Modifier.fillMaxWidth().then(if (!studyPending && study.isBlank()) Modifier.clearAndSetSemantics {} else Modifier),
                                                fontSize = 11.sp, lineHeight = 16.sp,
                                                color = if (study.isBlank()) Color.Transparent else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                        }
                                        Icon(rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward), null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                }
                            }
                            val identityError = FeedbackText.firstError(readError(state.profileError, state.profileErrorKind),
                                readError(state.homeIdentityError, state.homeIdentityErrorKind), readError(state.avatarError, state.avatarErrorKind))
                            ReadNotice(identityError,
                                cached = state.profile != null || state.homeIdentity != null, topSpacing = 18.dp)
                            }
                        }
                        item {
                            if (balanceError != null) {
                                Card(Modifier.fillMaxWidth().testTag("my-balance-card"), cornerRadius = 24.dp) {
                                    Text("校园卡余额", Modifier.padding(start = 20.dp, top = 16.dp), fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    ReadUnavailable(balanceError)
                                }
                            } else Column {
                                val primary = MiuixTheme.colorScheme.primary
                                val foreground = MiuixTheme.colorScheme.onPrimary
                                val gradientEnd = if (dark) androidx.compose.ui.graphics.lerp(primary, MiuixTheme.colorScheme.surface, .10f)
                                    else androidx.compose.ui.graphics.lerp(primary, Color.White, .12f)
                                Card(Modifier.fillMaxWidth().testTag("my-balance-card"), cornerRadius = 24.dp, colors = CardDefaults.defaultColors(color = primary)) {
                                    Column(Modifier.fillMaxWidth().drawBehind {
                                        drawRect(Brush.linearGradient(listOf(primary, gradientEnd)))
                                        drawCircle(foreground.copy(alpha = .045f), radius = size.width * .46f,
                                            center = Offset(size.width * .96f, size.height * .32f), style = Stroke(size.width * .08f))
                                    }.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("校园卡余额", fontSize = 12.sp, color = if (dark) foreground else foreground.copy(alpha = .8f))
                                            Spacer(Modifier.weight(1f))
                                            val card = payment.accountCard?.takeIf { it.account == payment.account?.account }
                                            val restricted = !cardPending && card?.let { it.lost || it.frozen } == true
                                            val statusBackground = if (restricted) { if (dark) Color(0xFF3B3022) else Color(0xFFFFE0AE) } else foreground.copy(alpha = .14f)
                                            val statusForeground = if (restricted) { if (dark) Color(0xFFE7B775) else Color(0xFF804900) } else foreground
                                            Row(Modifier.clip(CircleShape).background(statusBackground).padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Box(Modifier.size(4.dp).background(statusForeground, CircleShape))
                                                UpdatedText(cardStatus(card, payment.account?.account, cardPending), numeric = false, fontSize = 10.sp, lineHeight = 14.sp, maxLines = 1,
                                                    fontWeight = if (restricted) FontWeight.SemiBold else FontWeight.Normal, color = statusForeground)
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            ReadContent(payment, Modifier.weight(1f), pending = { (it.balanceLoading || it.accountLoading) && it.account == null },
                                                contentKey = { (it.balanceLoading || it.accountLoading) && it.account == null }) { displayed ->
                                            if ((displayed.balanceLoading || displayed.accountLoading) && displayed.account == null) {
                                                DashboardPlaceholder(36.sp, Modifier.fillMaxWidth(), fraction = .58f,
                                                    lineHeight = 44.sp, sample = "¥ 0.00", color = foreground.copy(alpha = .18f))
                                            } else UpdatedText(displayed.account?.let { money(it.balanceCents) } ?: "—", Modifier.fillMaxWidth(), prefix = "¥ ", identity = displayed.account?.account,
                                                    fontSize = 36.sp, lineHeight = 44.sp,
                                                    fontWeight = FontWeight.SemiBold, color = foreground)
                                            }
                                            CompactButton("+ 充值", onClick = onRecharge, enabled = !rechargeLoading,
                                                color = foreground, textColor = primary)
                                        }
                                        HorizontalDivider(color = MiuixTheme.colorScheme.onPrimary.copy(alpha = .16f))
                                        ActionSurface(onClick = onAccount, shape = RoundedCornerShape(12.dp),
                                            feedbackStyle = PressFeedbackStyle.Group, feedbackColor = foreground,
                                            modifier = Modifier.fillMaxWidth().appNavTransitionSource(AppRoute.Account,
                                                cornerRadius = 12.dp, containerColor = primary, shape = RoundedCornerShape(12.dp),
                                                sourceKey = "my-account")) {
                                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(AppIcons.CampusCard, null, Modifier.size(15.dp), tint = if (dark) foreground else foreground.copy(alpha = .8f))
                                                UpdatedText(payment.account?.name ?: "统一账户", Modifier.padding(start = 6.dp).weight(1f),
                                                    numeric = false, fontSize = 11.sp, color = if (dark) foreground else foreground.copy(alpha = .8f))
                                                Text("账户详情", fontSize = 11.sp, color = foreground)
                                                Icon(rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward), null, Modifier.size(13.dp), tint = foreground)
                                            }
                                        }
                                    }
                                }
                                ReadNotice(readError(payment.accountError, payment.accountErrorKind), cached = payment.account != null)
                                ReadNotice(readError(payment.cardStatusError, payment.cardStatusErrorKind), cached = payment.accountCard != null)
                            }
                        }
                        item {
                            Card(Modifier.fillMaxWidth().testTag("my-summary-card"), cornerRadius = 24.dp) {
                                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth()) {
                                        Text("本月概览", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                        Text(monthTitle(state.month), fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                        key(state.month) { MyAmount("支出", state.summary?.expensesCents, Modifier.weight(1f), pending = summaryPending) }
                                        Box(Modifier.width(1.dp).height(46.dp).background(if (dark) MiuixTheme.colorScheme.dividerLine else MiuixTheme.colorScheme.onSurface.copy(alpha = .06f)))
                                        key(state.month) { MyAmount("收入", state.summary?.incomeCents, Modifier.weight(1f), income = true, pending = summaryPending) }
                                    }
                                    HorizontalDivider(color = if (dark) MiuixTheme.colorScheme.dividerLine else MiuixTheme.colorScheme.onSurface.copy(alpha = .06f))
                                    Column {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        ReadText(if (countsPending) null else state.counts?.let { "本月共 ${it.income + it.expenses} 笔交易" } ?: "当月全部交易",
                                            Modifier.weight(1f), fontSize = 11.sp, lineHeight = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                        DashboardLink("查看账单", onClick = onBills)
                                    }
                                    ReadNotice(FeedbackText.firstError(readError(state.summaryError, state.summaryErrorKind), readError(state.countsError, state.countsErrorKind)),
                                        cached = state.summary != null || state.counts != null, topSpacing = 16.dp)
                                    }
                                }
                            }
                        }
                        item {
                            Card(Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                                Text("校园卡管理", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                DashboardPreference(title = "挂失 / 解挂", startAction = { ServiceIcon(AppIcons.CampusCard) },
                                    enabled = !manageLoading, onClick = { onCardAction(CampusCardAction.ManageState) })
                                HorizontalDivider(Modifier.padding(start = 62.dp), color = if (dark) MiuixTheme.colorScheme.dividerLine else MiuixTheme.colorScheme.onSurface.copy(alpha = .06f))
                                DashboardPreference(title = "修改查询密码", startAction = { ServiceIcon(AppIcons.QueryPassword) },
                                    enabled = !passwordLoading, onClick = { onCardAction(CampusCardAction.ChangePassword) })
                            }
                        }
                        item { Card(Modifier.fillMaxWidth().appNavTransitionSource(AppRoute.Settings, cornerRadius = 24.dp,
                            containerColor = MiuixTheme.colorScheme.surfaceContainer, sourceKey = "my-settings"), cornerRadius = 24.dp) {
                            DashboardPreference(title = "应用设置", startAction = { ServiceIcon(AppIcons.Settings) }, onClick = onSettings) } }
                        item { Card(Modifier.fillMaxWidth().appNavTransitionSource(AppRoute.About, cornerRadius = 24.dp,
                            containerColor = MiuixTheme.colorScheme.surfaceContainer, sourceKey = "my-about"), cornerRadius = 24.dp) {
                            DashboardPreference(title = "关于财小通", startAction = { ServiceIcon(AppIcons.Info) }, onClick = onAbout) } }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun MyAmount(label: String, cents: Long?, modifier: Modifier, income: Boolean = false, pending: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        ReadContent(pending to cents, pending = { it.first }, contentKey = { it.first }) { (showPlaceholder, displayedCents) ->
        if (showPlaceholder) DashboardPlaceholder(24.sp, Modifier.fillMaxWidth(), lineHeight = 32.sp, sample = "0")
        else UpdatedText(displayedCents?.let { money(it) } ?: "—", prefix = "¥ ", fontSize = 24.sp, lineHeight = 32.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (income) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface)
        }
    }
}

internal fun cardStatus(card: CampusCard?, account: String?, busy: Boolean): String = when {
    busy -> "核验中"
    card == null || card.account != account -> "状态待确认"
    card.frozen -> "已冻结"
    card.lost -> "已挂失"
    card.status == 0 -> "正常"
    else -> "状态异常"
}

@Composable
internal fun ProfileAvatar(bytes: ByteArray?, size: Dp, custom: Boolean = false,
    prepared: android.graphics.Bitmap? = null, pending: Boolean = false) {
    // A refreshed response often supplies an equivalent byte array. Keep its decode identity.
    var source by remember { mutableStateOf(bytes) }
    if (!source.contentEquals(bytes)) source = bytes
    val decoded = if (prepared != null) remember(prepared) { SampledImageResult(prepared.asImageBitmap()) }
        else rememberSampledImageResult(source, size, size, crop = true)
    val bitmap = decoded.image
    var previousBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val displayed = if (source == null) null else bitmap ?: previousBitmap
    SideEffect { if (bitmap != null || source == null) previousBitmap = bitmap }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .28f)).background(MiuixTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        ContentFade(displayed, animate = previousBitmap != null) { image ->
            if (image != null) Image(image, if (custom) "自定义头像" else "校园系统头像", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (!pending && !decoded.loading) Icon(rememberSymbolPainter(MiuixIcons.Symbol.Contacts), "头像", Modifier.size(size * .55f), tint = DashboardPalette.iconAccent)
        }
    }
}

@Composable
internal fun PersonalProfilePage(state: MyUiState, settings: ThemeSettings, onBack: () -> Unit, onRefresh: () -> Unit,
    onAvatar: (() -> Unit)? = null, customAvatar: Boolean = false,
    avatarImage: android.graphics.Bitmap? = null, avatarPending: Boolean = false) {
    val state = if (LocalReadOffline.current) state.offlineDisplay() else state
    val initialError = rememberInitialReadError(state.profile != null, readError(state.profileError, state.profileErrorKind), !state.loading)
    val pending = state.profile == null && (initialError != null || !state.profileLoaded && state.profileError == null)
    val error = rememberCachedReadError(FeedbackText.firstError(readError(state.profileError, state.profileErrorKind),
        readError(state.homeIdentityError, state.homeIdentityErrorKind), readError(state.avatarError, state.avatarErrorKind)), state.loading || state.restoringDisplay, state.profile != null,
        offline = LocalReadOffline.current)
    ProfileDetailScaffold("个人信息", settings, onBack, state.loading, onRefresh, initialError, state.displayRestored) {
        item {
            PageReadNotice(error?.let { FeedbackText.read(it, cached = true) }, 14.dp,
                loading = state.loading && state.profile != null, errorTag = "read-notice") {
            ReadLayout(Modifier.fillMaxWidth().testTag("profile-details-card")) {
            Card(Modifier.fillMaxWidth()) {
                ActionSurface(onClick = { onAvatar?.invoke() }, enabled = onAvatar != null, shape = RectangleShape,
                    modifier = Modifier.fillMaxWidth().semantics { if (onAvatar != null) contentDescription = "更换头像" }) {
                    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("头像", Modifier.weight(1f), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        key(state.profile?.sno.takeUnless { customAvatar }) {
                            ProfileAvatar(state.avatar, 48.dp, customAvatar, avatarImage, avatarPending)
                        }
                        if (onAvatar != null) Icon(rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward), null,
                            Modifier.padding(start = 8.dp).size(16.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                ProfileField("学工号", state.profile?.sno, pending)
                ProfileField("姓名", state.profile?.name, pending)
                ProfileField("手机号", state.profile?.mobile, pending)
                state.profile?.departmentName?.takeIf { it.isNotBlank() }?.let { ProfileField("部门", it) }
            }
            }
            }
        }
    }
}

@Composable
internal fun AccountDetailPage(payment: PaymentUiState, settings: ThemeSettings, onBack: () -> Unit, onRecharge: () -> Unit,
    rechargeLoading: Boolean = false, onRefresh: (() -> Unit)? = null) {
    val balancePending = payment.balanceLoading || payment.accountLoading
    val reading = balancePending || payment.cardStatusLoading
    val initialError = rememberInitialReadError(payment.account != null, readError(payment.accountError, payment.accountErrorKind), !balancePending)
    val error = rememberCachedReadError(FeedbackText.firstError(readError(payment.accountError, payment.accountErrorKind), readError(payment.cardStatusError, payment.cardStatusErrorKind)), reading, payment.account != null,
        offline = LocalReadOffline.current)
    ProfileDetailScaffold("账户详情", settings, onBack, reading, onRefresh, initialError) {
        item {
            PageReadNotice(error?.let { FeedbackText.read(it, cached = true) }, 14.dp,
                loading = reading && payment.account != null, errorTag = "read-notice") {
            ReadLayout(Modifier.fillMaxWidth()) {
            Card(Modifier.fillMaxWidth()) {
                val pending = payment.account == null && (balancePending || initialError != null)
                ProfileField("账户", payment.account?.name, pending)
                ProfileField("余额", payment.account?.let { "¥ ${money(it.balanceCents)}" }, pending)
                ProfileField("校园卡状态", cardStatus(payment.accountCard, payment.account?.account, payment.cardStatusLoading))
            }
            }
            }
        }
        item { TextButton("充值", onClick = onRecharge, enabled = !rechargeLoading,
            modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary()) }
    }
}

@Composable
private fun ProfileField(label: String, value: String?, pending: Boolean = false) {
    Row(Modifier.fillMaxWidth().testTag("profile-field-$label").padding(18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        if (label == "余额") {
            ReadContent(pending to value, Modifier.weight(1f), pending = { it.first }, contentKey = { it.first }, animateSize = false) { (reading, amount) ->
                if (reading) DashboardPlaceholder(14.sp, Modifier.fillMaxWidth(), fraction = .55f, lineHeight = 20.sp)
                else UpdatedText(amount?.takeIf { it.isNotBlank() } ?: "未提供", Modifier.fillMaxWidth(),
                    fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.End, identity = label)
            }
        } else ReadText(if (pending) null else value?.takeIf { it.isNotBlank() } ?: "未提供",
            Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.End, fraction = .55f)
    }
}

@Composable
private fun ProfileDetailScaffold(title: String, settings: ThemeSettings, onBack: () -> Unit,
    loading: Boolean = false, onRefresh: (() -> Unit)? = null, initialError: ReadError? = null,
    displayRestored: Boolean = false,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val scroll = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    val failureListState = rememberLazyListState()
    val topBarListState = if (initialError != null) failureListState else listState
    BarBlurHost(false, settings.blurTopBar.value) {
        Scaffold(topBar = {
            BlurredBar(topGradient = true) { TopAppBar(title = title, largeTitle = title, scrollBehavior = scroll, color = Color.Transparent,
                isContentScrolled = topBarListState.canScrollBackward,
                navigationIcon = { IconButton(onClick = onBack) { AppBackIcon("返回") } }) }
        }) { padding ->
            BarBackdropContent(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                val list: @Composable () -> Unit = {
                    InitialReadTransition(initialError, displayRestored = displayRestored) { displayedError ->
                    LazyColumn(Modifier.fillMaxSize().topBarOverscroll(scroll).then(
                        if (onRefresh == null) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier),
                        state = if (displayedError != null) failureListState else listState,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding() + 16.dp,
                            bottom = padding.calculateBottomPadding() + 28.dp, start = 16.dp, end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (displayedError != null) item { ReadUnavailable(displayedError, Modifier.fillParentMaxHeight()) }
                        else content()
                    }
                    }
                }
                if (onRefresh != null) DashboardPullToRefresh(loading, onRefresh, Modifier.fillMaxSize(),
                    PaddingValues(top = padding.calculateTopPadding() + 16.dp), scroll, content = list)
                else list()
            }
        }
    }
}
