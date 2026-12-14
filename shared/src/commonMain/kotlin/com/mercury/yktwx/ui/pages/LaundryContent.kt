package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.platform.formatMinutesSeconds
import com.mercury.yktwx.ui.components.AppCard as Card
import com.mercury.yktwx.ui.components.AppButton as Button
import com.mercury.yktwx.ui.components.AppOverlayDialog as OverlayDialog
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mercury.yktwx.LifeDevicesUiState
import com.mercury.yktwx.LifeDevicesViewModel
import com.mercury.yktwx.RechargePhase
import com.mercury.yktwx.data.FeeMethod
import com.mercury.yktwx.data.life.*
import com.mercury.yktwx.ui.components.*
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mercury.yktwx.platform.ShanghaiTimeZone
import com.mercury.yktwx.platform.platformFormatInt2
import com.mercury.yktwx.platform.platformFormatYuanExactOrNull
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal fun LazyListScope.laundryContent(state: LifeDevicesUiState, model: LifeDevicesViewModel,
    active: Boolean, nowMillis: () -> Long, retryFeedback: RetryFeedbackState? = null) {
    val session = state.laundry
    if (session == null) {
        if (state.device == null) {
            item { LifeDeviceHero("洗衣设备", "", LifeFeature.Laundry) }
            item { LifeDeviceInfoCard(listOf("设备编号" to state.scannedSerial.orEmpty()), "laundry-device-info") }
        }
        if (state.loadingDevice) item {
            LifeDeviceNoticeCard("正在检查设备", "正在读取设备状态与可用程序", "laundry-device-check")
        }
        state.device?.let { device ->
            item { LaundryDeviceIdentity(device) }
            item {
                Column(Modifier.fillMaxWidth().testTag("laundry-programs"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    device.skus.forEach { sku ->
                        val selected = sku.id == state.selectedSkuId
                        val enabled = active && sku.available != false && !state.laundryBusy && !state.loadingDevice
                        val minutes = state.laundryQuote?.takeIf { it.skuId == sku.id }?.minutes ?: sku.minutes
                        val summary = listOfNotNull(sku.feature.takeIf { it.isNotBlank() }, minutes?.let { "约 $it 分钟" },
                            when (sku.available) { false -> "暂不可用"; null -> "可用状态未知"; else -> null }).joinToString(" · ")
                        Card(Modifier.fillMaxWidth()) {
                            RadioButtonPreference(title = sku.name, summary = summary, selected = selected,
                                onClick = { model.selectSku(sku.id) }, enabled = enabled,
                                modifier = Modifier.testTag("laundry-program-${sku.id}").semantics {
                                    this.selected = selected
                                    if (!enabled) disabled()
                                },
                                endActions = {
                                    platformFormatYuanExactOrNull(sku.price)?.let {
                                        Text("¥$it", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = when {
                                            !enabled -> MiuixTheme.colorScheme.disabledOnSurface
                                            selected -> MiuixTheme.colorScheme.primary
                                            else -> MiuixTheme.colorScheme.onSurface
                                        })
                                    }
                                })
                        }
                    }
                }
            }
            if (device.skus.any { it.id == state.selectedSkuId }) item {
                Text("放好衣物并关好门后再支付。", Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    fontSize = 12.sp, lineHeight = 20.sp, color = DashboardPalette.muted)
            }
        }
    } else {
        item { LaundryProgress(session, state.laundryBusy, nowMillis) }
        item { LaundryFacts(session) }
        if (session.phase == LaundryPhase.Running) item {
            Card(Modifier.fillMaxWidth().testTag("laundry-usage-notice"), cornerRadius = 24.dp) {
                Text("预计时间仅供参考，以设备实际完成为准。", Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    fontSize = 12.sp, lineHeight = 20.sp, color = DashboardPalette.muted)
            }
        }
    }
    item(key = "laundry-device-error-slot") {
        if (session == null || session.phase in setOf(LaundryPhase.Running, LaundryPhase.Refunding, LaundryPhase.Ended)) {
            InlineRetryFeedback(state.error.takeUnless { state.paymentVisible }, state.loadingDevice || state.laundryBusy,
                if (session == null) "重新检查" else "刷新状态", { if (session == null) model.refreshDevice() else model.retryLaundry() },
                Modifier.testTag("laundry-device-error"), enabled = active && !state.paymentVisible,
                actionModifier = Modifier.testTag("laundry-device-retry"),
                identity = model.restorationOwner to (session?.sessionId ?: state.scannedSerial ?: state.device?.id),
                retryFeedback = retryFeedback, showProgress = false)
        } else AnimatedInlineError(state.error.takeUnless { state.paymentVisible }, preserveMessage = true)
    }
}

@Composable
private fun LaundryDeviceIdentity(device: LifeDevice) {
    Card(Modifier.fillMaxWidth().testTag("life-device-hero"), cornerRadius = 24.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LifeDeviceGlyph(LifeFeature.Laundry)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(device.name.ifBlank { "洗衣设备" }, Modifier.testTag("life-device-name"), fontSize = 19.sp,
                    lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                if (device.shopName.isNotBlank()) Text(device.shopName, fontSize = 12.sp, lineHeight = 20.sp, color = DashboardPalette.muted)
            }
        }
    }
}

@Composable
private fun LaundryProgress(session: LaundrySession, busy: Boolean, nowMillis: () -> Long) {
    var now by remember(session.orderNo) { mutableLongStateOf(nowMillis()) }
    LaunchedEffect(session.phase, nowMillis) {
        while (session.phase == LaundryPhase.Running) { now = nowMillis(); delay(1000) }
    }
    val ended = session.phase == LaundryPhase.Ended
    Column(Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 20.dp).testTag("laundry-progress"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (session.phase == LaundryPhase.Closed) {
            LifeDeviceGlyph(LifeFeature.Laundry)
            Text(if (session.serverStatus == 5) "订单已退款" else "订单已关闭", Modifier.padding(top = 18.dp), fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
        } else if (ended) {
            DeviceCompletedIcon("laundry-ended-icon")
            Text("洗衣已完成", Modifier.padding(top = 18.dp), fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
            if (session.program.isNotBlank()) Text("${session.program}已结束", Modifier.padding(top = 7.dp), fontSize = 12.sp, color = DashboardPalette.muted)
        } else if (session.phase == LaundryPhase.Running) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(6.dp).background(lifeSuccessInk(), CircleShape))
                Text("${session.program}进行中", fontSize = 12.sp, color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            }
            session.expectedEndMillis?.let { end ->
                val seconds = ((end - now).coerceAtLeast(0) + 999) / 1000
                Text(formatMinutesSeconds(seconds),
                    Modifier.padding(top = 22.dp, bottom = 9.dp).testTag("laundry-remaining"),
                    fontSize = 60.sp, lineHeight = 72.sp, fontWeight = FontWeight.SemiBold)
                Text(if (end > now) "预计剩余时间" else "预计时间已到，正在读取完成状态", fontSize = 12.sp, color = DashboardPalette.muted)
            } ?: Text("设备运行中", Modifier.padding(top = 22.dp), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        } else {
            LifeDeviceGlyph(LifeFeature.Laundry)
            val label = when (session.phase) {
                LaundryPhase.Checking -> "正在检查设备"
                LaundryPhase.Creating -> if (busy) "正在创建订单" else "下单结果未知"
                LaundryPhase.Paying -> "完成支付后启动设备"
                LaundryPhase.Refunding -> "订单退款中"
                else -> if (busy) "正在读取设备启动结果" else "等待设备启动确认"
            }
            Text(label, Modifier.padding(top = 22.dp), fontSize = 20.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center)
            val seconds = rememberLaundryPaymentSeconds(session, nowMillis = nowMillis)
            if (seconds != null) LaundryPaymentCountdown(seconds, Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
internal fun DeviceCompletedIcon(tag: String) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (entered) 1f else .82f,
        tween(ContentMotion.Insert, easing = ContentMotion.Easing), label = "device-completed-scale")
    Box(Modifier.size(64.dp).background(MiuixTheme.colorScheme.primary.copy(alpha = .1f), CircleShape).testTag(tag), contentAlignment = Alignment.Center) {
        Icon(AppIcons.Check, null, Modifier.size(30.dp * scale), tint = MiuixTheme.colorScheme.primary)
    }
}

@Composable
private fun LaundryFacts(session: LaundrySession) {
    val rows = buildList {
        if (session.device.name.isNotBlank()) add("设备" to session.device.name)
        if (session.device.shopName.isNotBlank()) add("位置" to session.device.shopName)
        if (session.program.isNotBlank()) add("程序" to session.program)
        add((if (session.paid) "支付金额" else "应付金额") to (platformFormatYuanExactOrNull(session.price)?.let { "¥$it" } ?: "—"))
        val payName = session.payTypeName.ifBlank {
            session.device.channels.firstOrNull { it.method == session.payMethod }?.name.orEmpty()
        }
        if (payName.isNotBlank()) add("支付方式" to payName)
        if (session.phase == LaundryPhase.Ended) session.finishedAtMillis?.let { add("完成时间" to laundryTime(it)) }
        else session.expectedEndMillis?.let { add("预计完成" to laundryTime(it)) }
    }
    LifeDeviceInfoCard(rows, "laundry-info")
}

private fun laundryTime(millis: Long): String {
    val dt = Instant.fromEpochMilliseconds(millis).toLocalDateTime(ShanghaiTimeZone)
    return "${platformFormatInt2(dt.month.number)}-${platformFormatInt2(dt.day)} ${platformFormatInt2(dt.hour)}:${platformFormatInt2(dt.minute)}"
}

@Composable
internal fun LaundryActions(state: LifeDevicesUiState, model: LifeDevicesViewModel, active: Boolean, onBack: () -> Unit,
    nowMillis: () -> Long = ::currentTimeMillis, retryFeedback: RetryFeedbackState? = null,
    onRequestScan: () -> Unit = model::scan) {
    val session = state.laundry
    val feedback = retryFeedback ?: rememberRetryFeedbackState(model.restorationOwner to (session?.sessionId ?: state.scannedSerial))
    val loading = state.loadingDevice || state.laundryBusy || feedback.dispatching
    val ended = session != null && !session.active
    val canCancel = session?.canCancel == true && state.paymentLaunch == null
    val confirmingCancel = state.cancelOrderConfirmation != null && state.cancelOrderConfirmation == session?.sessionId &&
        active && canCancel && !state.paymentVisible && !state.laundryBusy
    val retry = state.error != null
    val label = when {
        state.loadingDevice -> "正在查询设备…"
        state.laundryBusy -> "正在处理…"
        feedback.dispatching -> "正在检查…"
        ended -> "再次扫码洗衣"
        session?.phase == LaundryPhase.Paying -> "继续支付"
        session?.canDismissUnknownCreation == true -> "重新扫码"
        session?.phase == LaundryPhase.Creating -> "正在创建订单"
        session?.phase == LaundryPhase.Starting -> "查询启动结果"
        session?.phase == LaundryPhase.Refunding -> "查询退款状态"
        retry -> "重试"
        session?.phase == LaundryPhase.Running -> "刷新进度"
        session != null -> "正在处理…"
        else -> "选择支付方式"
    }
    LifeDeviceActionFooter("laundry-action-footer") {
        if (session != null) Text(when {
            session.phase == LaundryPhase.Closed -> "可重新扫码下单"
            ended -> "本次服务已结束"
            session.phase == LaundryPhase.Paying -> "离开页面不会取消订单"
            session.phase == LaundryPhase.Creating -> "重新扫码将移除本条异常提醒"
            session.phase == LaundryPhase.Refunding -> "退款状态以平台返回为准"
            else -> "离开页面不会停止设备"
        },
            fontSize = 12.sp, color = DashboardPalette.muted)
        Button(onClick = {
            when {
                ended -> onRequestScan()
                session?.canDismissUnknownCreation == true -> model.rescanLaundryException()
                session?.phase == LaundryPhase.Paying -> model.showLaundryPayment()
                session?.phase == LaundryPhase.Checking && !session.createSent -> model.showLaundryPayment()
                retry || session != null -> feedback.dispatch(model::retryLaundry)
                else -> model.showLaundryPayment()
            }
        }, enabled = active && !loading && when {
            session?.phase == LaundryPhase.Creating -> session.canDismissUnknownCreation
            session != null -> ended || retry || session.phase in setOf(LaundryPhase.Running, LaundryPhase.Paying, LaundryPhase.Starting, LaundryPhase.Refunding)
            retry -> true
            else -> state.device != null && state.selectedSkuId.isNotBlank()
        }, modifier = Modifier.fillMaxWidth().testTag("laundry-primary-action"), colors = ButtonDefaults.buttonColorsPrimary()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) CircularProgressIndicator(Modifier.testTag("laundry-action-progress"), size = 16.dp, strokeWidth = 2.dp)
                if (loading) Text(label)
                else AnimatedContent(label, transitionSpec = { fadeIn(tween(120, delayMillis = 100)) togetherWith fadeOut(tween(100)) },
                    label = "laundry-button-label") { Text(it) }
            }
        }
        if (canCancel) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = model::requestLaundryCancellation, modifier = Modifier.weight(1f).testTag("laundry-cancel-order"),
                enabled = active && !state.laundryBusy && !state.quoteLoading && !state.paymentVisible) { Text("取消订单") }
            Button(onClick = onBack, modifier = Modifier.weight(1f), enabled = active) { Text("返回") }
        } else if (session != null) Button(onClick = onBack, modifier = Modifier.fillMaxWidth(), enabled = active) { Text("返回") }
    }
    OverlayDialog(show = confirmingCancel, title = "取消洗衣订单", summary = "取消后需重新扫码下单。",
        onDismissRequest = model::dismissLaundryCancellation, renderInRootScaffold = true) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = model::dismissLaundryCancellation, modifier = Modifier.weight(1f), enabled = confirmingCancel) { Text("暂不取消") }
            Button(onClick = {
                if (confirmingCancel) { model.dismissLaundryCancellation(); model.cancelLaundry() }
            }, modifier = Modifier.weight(1f).testTag("laundry-confirm-cancel"), enabled = confirmingCancel,
                colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认取消") }
        }
    }
}

@Composable
internal fun LaundryPaymentSheet(show: Boolean, state: LifeDevicesUiState, model: LifeDevicesViewModel,
    nowMillis: () -> Long = ::currentTimeMillis) {
    val seconds = rememberLaundryPaymentSeconds(state.laundry, show, nowMillis)
    val closed = state.laundry?.phase == LaundryPhase.Closed
    val feedback = state.paymentFeedback
    val isResult = feedback != null && feedback.phase != RechargePhase.Creating
    val targetPage = rememberWhileShown(show, if (isResult) LaundrySheetPage.Result else LaundrySheetPage.Method)
    val title = rememberWhileShown(show, if (isResult) null else "付款")
    PaymentSheetPages(show, targetPage, { it == LaundrySheetPage.Result }, title, model::dismissLaundryPayment,
        Modifier.testTag("laundry-payment-sheet")) { page, enabled ->
        val resultPage = page == LaundrySheetPage.Result
        if (resultPage) {
            val result = rememberWhileShown(show && isResult, LaundryResultDisplay(
                feedback?.phase ?: RechargePhase.Checking, feedback?.loading == true, feedback?.detail,
                state.laundry?.price ?: state.laundryQuote?.price,
                state.laundryQuote?.channels.orEmpty()))
            val methods = remember(result.channels) {
                result.channels.filter { it.laundryUnavailableReason() == null }.map {
                    FeeMethod(it.method, it.method, it.name, false, 0)
                }
            }
            if (seconds != null) LaundryPaymentCountdown(seconds)
            PaymentResultContent(result.phase, result.loading, 0,
                result.detail, { if (enabled && isResult) model.dismissLaundryPayment() }, subject = "支付",
                amountYuan = result.price?.let(::platformFormatYuanExactOrNull) ?: "—",
                retryMethods = methods.takeUnless { closed }.orEmpty(),
                selectedRetryId = state.paymentMethod, selectedRetryCode = state.paymentMethod,
                onRetrySelection = { model.selectPaymentMethod(it?.id) },
                onContinuePayment = { if (enabled && isResult) model.payLaundry(it.id) },
                enabled = enabled && isResult && (!state.laundryBusy || result.phase == RechargePhase.Paid),
                onCheck = { if (enabled && isResult) model.checkLaundryPayment() },
                paymentApp = if (state.laundry?.payMethod == "52") "银联" else "支付宝",
                retryMethodLabel = { it.name }, preserveError = true)
        } else {
            // Keep display-only form values during the transition; never retain SDK payloads.
            val quote = rememberWhileShown(show && !isResult, state.laundryQuote)
            val busy = rememberWhileShown(show && !isResult, state.laundryBusy)
            val loading = rememberWhileShown(show && !isResult, state.quoteLoading)
            val error = rememberWhileShown(show && !isResult, state.error)
            val channels = quote?.channels.orEmpty().filter { it.laundrySupported }
            val selected = channels.indexOfFirst { it.method == state.paymentMethod }.takeIf { it >= 0 }
                ?: channels.indexOfFirst { it.laundryUnavailableReason() == null }.coerceAtLeast(0)
            PaymentFixedAmount(quote?.price?.let(::platformFormatYuanExactOrNull), loading || busy && quote == null,
                Modifier.testTag("laundry-payment-loading"))
            if (seconds != null) LaundryPaymentCountdown(seconds)
            val method = channels.getOrNull(selected)
            val reason = if (quote == null || loading) null else if (channels.isEmpty()) "暂无支持的支付方式" else method?.laundryUnavailableReason()
            val canPay = state.laundry?.let { !it.active || it.phase == LaundryPhase.Paying ||
                it.phase == LaundryPhase.Checking && !it.createSent } ?: true
            PaymentMethodActions(channels.map { it.name }, selected, { model.selectPaymentMethod(channels[it].method) },
                label = if (busy) "正在发起…" else when (method?.method) {
                    "13" -> "支付宝支付"
                    "52" -> "银联支付"
                    else -> "确认支付"
                },
                onSubmit = { method?.let { model.payLaundry(it.method) } },
                enabled = enabled && !isResult && !busy && !loading && state.paymentLaunch == null,
                canSubmit = !closed && canPay && method != null && reason == null, error = error ?: reason, preserveError = true,
                modifier = Modifier.testTag("laundry-pay-submit"), onCancel = model::dismissLaundryPayment)
            if (quote == null && error != null && !loading && !busy) Button(onClick = model::showLaundryPayment,
                enabled = enabled && !isResult, modifier = Modifier.fillMaxWidth().testTag("laundry-payment-retry")) { Text("重试") }
        }
    }
}

@Composable
private fun rememberLaundryPaymentSeconds(session: LaundrySession?, active: Boolean = true,
    nowMillis: () -> Long = ::currentTimeMillis): Long? {
    val remaining by produceState(session?.paymentRemainingSeconds(nowMillis()), session, active, nowMillis) {
        do {
            value = session?.paymentRemainingSeconds(nowMillis())
            if (!active || value == null || value == 0L) break
            delay(1000)
        } while (true)
    }
    return remaining
}

@Composable
private fun LaundryPaymentCountdown(seconds: Long, modifier: Modifier = Modifier) {
    Text(if (seconds == 0L) "建议付款时间已到" else "剩余支付时间 ${formatMinutesSeconds(seconds)}",
        modifier.fillMaxWidth().testTag("laundry-payment-remaining"), fontSize = 12.sp,
        textAlign = TextAlign.Center, color = DashboardPalette.muted)
}

private enum class LaundrySheetPage { Method, Result }
private data class LaundryResultDisplay(val phase: RechargePhase, val loading: Boolean, val detail: String?,
    val price: String?, val channels: List<LifePayChannel>)
