package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.ui.components.AppCard as Card
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mercury.yktwx.AppUpdateUiState
import com.mercury.yktwx.data.life.*
import com.mercury.yktwx.shared.resources.Res
import com.mercury.yktwx.shared.resources.payment_brightness
import com.mercury.yktwx.shared.resources.payment_motion_detection
import com.mercury.yktwx.shared.resources.payment_motion_detection_summary
import com.mercury.yktwx.shared.resources.theme_title
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.components.*
import com.mercury.yktwx.ui.nav.AppRoute
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.SmallTitle
import com.mercury.yktwx.ui.nav.appNavTransitionSource
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.nav.transition.NavTransitionCorners
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppSettingsContent(
    modifier: Modifier, contentPadding: PaddingValues, settings: ThemeSettings,
    updateState: AppUpdateUiState, onCheckUpdates: () -> Unit,
    onTheme: () -> Unit, accounts: List<ManagedLifeAccount>, active: Boolean, onLogout: () -> Unit,
    onCheckAccount: (LifeProvider) -> Unit, onLoginAccount: (LifeProvider) -> Unit,
    onRemoveAccount: (LifeProvider) -> Unit, scrollBehavior: ScrollBehavior? = null,
    onOpenHellobikeAccount: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
) {
    var selected by rememberSaveable { mutableStateOf<LifeProvider?>(null) }
    var selectedOwner by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedAccount = accounts.firstOrNull { it.provider == selected }
    LaunchedEffect(active, selectedAccount?.restoring, selectedAccount?.connection?.hasAccount, selectedAccount?.owner) {
        if (!active || selectedAccount?.restoring == false &&
            (selectedAccount.connection.hasAccount == false || selectedAccount.owner != selectedOwner)) {
            selected = null; selectedOwner = null
        }
    }
    DashboardPullToRefresh(loading = accounts.any { it.connection.status == LifeAccountStatus.Checking },
        onRefresh = {
            if (active) accounts.filter { it.connection.hasAccount && !it.restoring && !it.busy &&
                it.connection.status != LifeAccountStatus.Expired }.forEach { onCheckAccount(it.provider) }
        }, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = contentPadding.calculateTopPadding()),
        scrollBehavior = scrollBehavior) {
    LazyColumn(modifier.testTag("settings-page-list"), state = listState, contentPadding = PaddingValues(
        top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
        item { SmallTitle("生活服务账户") }
        item {
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                LifeAccountsSettingsCard(accounts, active) { account ->
                    if (account.provider == LifeProvider.Hellobike && onOpenHellobikeAccount != null) onOpenHellobikeAccount()
                    else if (!account.connection.hasAccount || account.connection.status == LifeAccountStatus.Expired)
                        onLoginAccount(account.provider)
                    else { selected = account.provider; selectedOwner = account.owner }
                }
            }
        }
        item { SmallTitle("通用") }
        item {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                ArrowPreference(title = stringResource(Res.string.theme_title), onClick = onTheme,
                    modifier = Modifier.appNavTransitionSource(AppRoute.Theme,
                        containerColor = MiuixTheme.colorScheme.surfaceContainer,
                        corners = NavTransitionCorners(CardDefaults.CornerRadius, CardDefaults.CornerRadius, 0.dp, 0.dp),
                        sourceKey = "settings-theme"))
                SwitchPreference(title = stringResource(Res.string.payment_brightness),
                    checked = settings.paymentBrightness.value, onCheckedChange = settings::setPaymentBrightness,
                    modifier = Modifier.testTag("payment-brightness-switch"))
                SwitchPreference(title = stringResource(Res.string.payment_motion_detection),
                    summary = stringResource(Res.string.payment_motion_detection_summary),
                    checked = settings.paymentMotionDetection.value, onCheckedChange = settings::setPaymentMotionDetection,
                    modifier = Modifier.testTag("payment-motion-detection-switch"))
            }
        }
        item { SmallTitle("应用更新") }
        item { Box(Modifier.padding(horizontal = 16.dp)) {
            UpdateSettingsCard(updateState, settings.automaticUpdates.value, settings::setAutomaticUpdates, onCheckUpdates,
                settings.updateChannel.value, settings::setUpdateChannel)
        } }
        item {
            Box(Modifier.padding(top = 20.dp, start = 16.dp, end = 16.dp)) {
                Card(Modifier.fillMaxWidth()) { ArrowPreference(title = "退出校园卡登录", onClick = onLogout) }
            }
        }
    }
    }
    LifeAccountLogoutDialog(selectedAccount?.takeIf { !it.restoring && it.owner == selectedOwner }, active,
        { selected = null; selectedOwner = null }, onRemoveAccount)
}
