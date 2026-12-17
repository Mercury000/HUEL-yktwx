package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.ui.components.AppCard as Card
import com.mercury.yktwx.ui.components.AppButton as Button
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mercury.yktwx.data.life.LifeFeature
import com.mercury.yktwx.data.life.LifeProvider
import com.mercury.yktwx.data.life.WaterPhase
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.components.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import com.mercury.yktwx.platform.formatMinutesSeconds

/** Presentation only: each provider keeps its own account, commands and confirmation rules. */
internal data class WaterDeviceUiState(
    val provider: LifeProvider, val name: String, val location: String = "", val deviceId: String? = null,
    val phase: WaterPhase = WaterPhase.Ready, val startedAtMillis: Long? = null, val endedAtMillis: Long? = null,
    val paymentMethod: String? = null, val supportsFinish: Boolean? = true,
    val status: WaterDeviceStatus? = null, val error: String? = null, val shower: Boolean = false,
    val checking: Boolean = false,
) {
    val action: String get() = if (shower) "淋浴" else if (provider == LifeProvider.Panggui) "接水" else "用水"
    val providerName: String get() = if (provider == LifeProvider.Panggui) "胖乖生活" else "慧生活798"
    val tag: String get() = if (provider == LifeProvider.Panggui) "water" else "hui798"
    val feeNotice: String get() = "费用可在" + if (provider == LifeProvider.Panggui) "胖乖生活或支付宝查询" else "慧生活798查询"
    val feeDetail: String get() = if (provider == LifeProvider.Panggui) "支付宝免密后付，实际费用与扣款情况请查看对应记录。"
        else "实际费用与扣款情况请在慧生活798查看。"
    val help: String get() = if (shower)
        "扫码后核对淋浴设备和出水口，再点击开始淋浴。用完后点击结束淋浴；离开页面不会自动停止设备，可从付款页状态卡返回。费用请在胖乖生活或支付宝查询。"
        else if (provider == LifeProvider.Panggui)
        "扫码后核对饮水设备，放稳容器再开始。接好后点击结束接水；离开页面不会自动停止设备。费用请在胖乖生活或支付宝查询。"
        else "扫码后核对生活用水设备，再点击开始用水。用完后点击结束用水；离开页面不会自动停止设备。签约、绑定和费用请在慧生活798查看。"
}

internal data class WaterDeviceStatus(val title: String, val detail: String?)
internal data class WaterDeviceAction(val label: String, val enabled: Boolean, val onClick: () -> Unit)

private val WaterPhase.pageStage: String get() = when (this) {
    WaterPhase.Ended -> "ended"
    WaterPhase.Running, WaterPhase.Stopping -> "running"
    else -> "ready"
}

private data class WaterDevicePresentation(val state: WaterDeviceUiState, val paymentContent: (@Composable (Boolean) -> Unit)?)

/** Drinking water, showers and domestic water share this page and its stage transitions. */
@Composable
internal fun WaterDevicePage(state: WaterDeviceUiState, settings: ThemeSettings, active: Boolean,
    primaryAction: WaterDeviceAction, scanAction: WaterDeviceAction, refreshAction: WaterDeviceAction,
    onBack: () -> Unit, footerNote: String, nowMillis: () -> Long = ::currentTimeMillis,
    loginAction: WaterDeviceAction? = null, retryAction: WaterDeviceAction? = null, showRescan: Boolean = false,
    feedbackIdentity: Any? = state.provider to state.deviceId,
    primaryReadsState: Boolean = primaryAction == retryAction,
    primaryLoading: Boolean = state.checking,
    paymentContent: (@Composable (Boolean) -> Unit)? = null) {
    var help by rememberSaveable { mutableStateOf(false) }
    val retryFeedback = rememberRetryFeedbackState(feedbackIdentity)
    val loading = primaryLoading || retryFeedback.dispatching
    val primary = primaryAction.copy(enabled = primaryAction.enabled && !retryFeedback.dispatching,
        label = if (retryFeedback.dispatching && !primaryLoading) "正在检查…" else primaryAction.label,
        onClick = { if (primaryReadsState) retryFeedback.dispatch(primaryAction.onClick) else primaryAction.onClick() })
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    var topBarListState by remember { mutableStateOf<LazyListState?>(null) }
    val title = when (state.phase) {
        WaterPhase.Ended -> "${state.action}结束"
        WaterPhase.Running, WaterPhase.Stopping -> "${state.action}进度"
        else -> "扫码${state.action}"
    }
    LifeDeviceShell(title, settings, scrollBehavior, onBack, { help = true }, true,
        listState = topBarListState,
        footer = { WaterDeviceActions(state, active, primary, scanAction, onBack, footerNote, showRescan, loading) }) { padding ->
        AnimatedContent(WaterDevicePresentation(state, paymentContent), contentKey = { it.state.phase.pageStage },
            modifier = Modifier.fillMaxSize(), transitionSpec = {
            ((fadeIn(tween(ContentMotion.Append, delayMillis = 120)) +
                slideInVertically(tween(ContentMotion.Append, delayMillis = 120, easing = ContentMotion.Easing)) { it / 45 })
                togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false))
        }, label = "water-device-stage") { presentation ->
            val display = presentation.state
            val payment = presentation.paymentContent
            val stageActive = active && display.phase.pageStage == state.phase.pageStage
            val listState = rememberLazyListState()
            SideEffect { if (display.phase.pageStage == state.phase.pageStage) topBarListState = listState }
            val pullAction = retryAction ?: refreshAction
            DashboardPullToRefresh(
                loading = display.checking,
                onRefresh = { if (stageActive && pullAction.enabled) pullAction.onClick() },
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp),
                scrollBehavior = scrollBehavior,
                readIdentity = feedbackIdentity,
            ) {
                LazyColumn(Modifier.fillMaxSize().topBarOverscroll(scrollBehavior).nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag(if (display.provider == LifeProvider.Panggui) "life-device-page" else "hui798-device-page"),
                    state = listState,
                    contentPadding = PaddingValues(top = padding.calculateTopPadding() + 16.dp,
                        bottom = padding.calculateBottomPadding() + 20.dp, start = 16.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (loginAction != null) item {
                    InlineLifeLoginNotice(true, loginAction.onClick, enabled = stageActive && loginAction.enabled,
                        text = "登录${display.providerName}，继续扫码${display.action}", tag = "${display.tag}-device-login-notice")
                }
                when (display.phase) {
                    WaterPhase.Ended -> {
                        item { LifeWaterProgress(display.phase, display.startedAtMillis, display.endedAtMillis, display.action, display.tag, nowMillis) }
                        item { WaterFeeNotice(display) }
                        item { WaterDeviceFacts(display) }
                    }
                    WaterPhase.Running, WaterPhase.Stopping -> {
                        item { LifeWaterProgress(display.phase, display.startedAtMillis, display.endedAtMillis, display.action, display.tag, nowMillis) }
                        item { WaterDeviceFacts(display, paymentContent = payment) }
                        item { WaterUsageNotice(display) }
                    }
                    else -> {
                        item { LifeDeviceHero(display.name.ifBlank {
                            if (display.shower) "淋浴设备" else if (display.provider == LifeProvider.Panggui) "饮水设备" else "生活用水设备"
                        }, display.location, LifeFeature.Water) }
                        item { WaterDeviceFacts(display, stageActive, payment) }
                        if (display.phase != WaterPhase.Ready || display.status != null || display.error == null)
                            item { WaterUsageNotice(display) }
                    }
                }
                    item(key = "${display.tag}-device-error-slot") {
                        AnimatedInlineError(display.error, Modifier.testTag("${display.tag}-device-error"), preserveMessage = true)
                    }
                }
            }
        }
    }
    AppScrollableBottomSheet(show = active && help, startAction = { SheetTitle("${state.action}帮助") },
        onDismissRequest = { help = false }) { headerPadding ->
        Column(Modifier.fillMaxWidth().bottomSheetSafeArea().verticalScroll(rememberScrollState()).padding(headerPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(state.help, fontSize = 13.sp, lineHeight = 22.sp, color = DashboardPalette.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({ help = false; scanAction.onClick() }, Modifier.weight(1f), enabled = active && scanAction.enabled) { Text(scanAction.label) }
                Button({ help = false; retryFeedback.dispatch(refreshAction.onClick) }, Modifier.weight(1f),
                    enabled = active && refreshAction.enabled && !retryFeedback.dispatching) { Text(refreshAction.label) }
            }
            Button({ help = false }, Modifier.fillMaxWidth(), enabled = active && help, colors = ButtonDefaults.buttonColorsPrimary()) { Text("知道了") }
        }
    }
}

@Composable
private fun WaterDeviceFacts(state: WaterDeviceUiState, paymentEnabled: Boolean = false,
    paymentContent: (@Composable (Boolean) -> Unit)? = null) {
    val rows = buildList {
        if (state.phase in setOf(WaterPhase.Running, WaterPhase.Stopping, WaterPhase.Ended) && state.name.isNotBlank()) add("设备" to state.name)
        if (state.phase in setOf(WaterPhase.Running, WaterPhase.Stopping, WaterPhase.Ended) && state.location.isNotBlank()) add("位置" to state.location)
        state.deviceId?.let { add("设备编号" to it) }
        if (state.phase == WaterPhase.Ended) {
            state.startedAtMillis?.let { start -> state.endedAtMillis?.let { end -> add("本地参考时长" to waterDuration(end - start)) } }
        }
        if (state.phase == WaterPhase.Ended && state.paymentMethod != null) add("支付方式" to state.paymentMethod)
        add("服务提供方" to state.providerName)
    }
    LifeDeviceInfoCard(rows, if (state.provider == LifeProvider.Panggui) "life-device-info" else "hui798-device-info",
        extra = paymentContent?.let { content -> { content(paymentEnabled) } })
}

@Composable
private fun WaterUsageNotice(state: WaterDeviceUiState) {
    val running = state.phase in setOf(WaterPhase.Running, WaterPhase.Stopping)
    val status = when {
        state.phase == WaterPhase.Starting -> state.status ?: WaterDeviceStatus(
            if (state.error == null) "正在启动设备" else "暂未确认设备状态", "请等待设备响应，留意现场出水情况")
        state.phase == WaterPhase.Stopping -> WaterDeviceStatus(
            if (state.error == null) "正在结束设备" else "暂未确认设备状态", "请等待设备响应，确认现场已停止出水")
        state.checking -> WaterDeviceStatus("正在检查设备", "请稍候")
        else -> state.status
    }
    Card(Modifier.fillMaxWidth().testTag("${state.tag}-usage-notice"), cornerRadius = 24.dp) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(status?.title ?: when {
                    state.supportsFinish == false -> "请按设备说明操作"
                    running -> if (state.provider == LifeProvider.Panggui && !state.shower) "接好后及时结束" else "用完后及时结束"
                    else -> if (state.provider == LifeProvider.Panggui && !state.shower) "接好后，点结束接水" else "用完后，点结束${state.action}"
                }, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            val detail = if (status != null) status.detail else if (running)
                "离开此页不会自动结束${state.action}，可从付款页状态卡返回${state.action}进度。"
                else (if (state.shower) "开始前请核对淋浴设备和出水口。" else if (state.provider == LifeProvider.Panggui) "请先放稳容器。" else "开始前请核对生活用水设备。") + state.feeNotice + "。"
            if (detail != null) Text(detail, fontSize = 12.sp, lineHeight = 20.sp, color = DashboardPalette.muted)
        }
    }
}

@Composable
private fun WaterFeeNotice(state: WaterDeviceUiState) {
    Card(Modifier.fillMaxWidth().testTag("${state.tag}-fee-notice"), cornerRadius = 24.dp) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(AppIcons.Bill, null, Modifier.size(17.dp), tint = MiuixTheme.colorScheme.primary)
                Text(state.feeNotice, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(state.feeDetail, fontSize = 11.sp, lineHeight = 19.sp, color = DashboardPalette.muted)
        }
    }
}

@Composable
private fun WaterDeviceActions(state: WaterDeviceUiState, active: Boolean, primary: WaterDeviceAction,
    scan: WaterDeviceAction, onBack: () -> Unit, footerNote: String, showRescan: Boolean, loading: Boolean) {
    LifeDeviceActionFooter("${state.tag}-action-footer") {
        Text(footerNote, fontSize = 12.sp, lineHeight = 17.sp, color = DashboardPalette.muted, textAlign = TextAlign.Center)
        if (state.phase == WaterPhase.Running && state.supportsFinish == false && !loading) {
            Text("请按设备说明结束${state.action}", Modifier.fillMaxWidth(), fontSize = 13.sp, textAlign = TextAlign.Center, color = DashboardPalette.muted)
        } else Button(primary.onClick, enabled = active && primary.enabled,
            modifier = Modifier.fillMaxWidth().testTag("${state.tag}-primary-action"), colors = ButtonDefaults.buttonColorsPrimary()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp,
                    modifier = Modifier.testTag("${state.tag}-action-progress"))
                AnimatedContent(primary.label, transitionSpec = { fadeIn(tween(120, delayMillis = 100)) togetherWith fadeOut(tween(100)) },
                    label = "water-button-label") { Text(it) }
            }
        }
        if (showRescan && state.phase == WaterPhase.Ready) DashboardLink(scan.label, scan.onClick,
            enabled = active && scan.enabled, modifier = Modifier.testTag("${state.tag}-rescan"), arrow = false, color = DashboardPalette.muted)
        if (state.phase == WaterPhase.Ended) Button(onBack, Modifier.fillMaxWidth(), enabled = active) { Text("返回") }
    }
}

private fun waterDuration(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return formatMinutesSeconds(seconds)
}

@Composable
internal fun LifeWaterProgress(phase: WaterPhase, startedAt: Long?, endedAt: Long?, action: String, tag: String,
    nowMillis: () -> Long = ::currentTimeMillis) {
    LifeDeviceProgress(phase == WaterPhase.Ended, if (phase == WaterPhase.Stopping) "正在结束" else "${action}中",
        "${action}已结束", "设备已结束本次${action}", startedAt, endedAt, tag, "本地参考计时", "费用以实际扣款记录为准", nowMillis)
}
