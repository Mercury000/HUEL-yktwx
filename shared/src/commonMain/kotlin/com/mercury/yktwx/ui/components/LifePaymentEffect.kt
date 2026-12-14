package com.mercury.yktwx.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.mercury.yktwx.data.life.LifePaymentLaunch
import com.mercury.yktwx.platform.platformRememberExternalPaymentLauncher

/** SDK parameters are transient; only the backend confirms the order payment. */
@Composable
internal fun LifePaymentEffect(request: LifePaymentLaunch?, enabled: Boolean,
    claimPayment: (Long) -> Boolean,
    paymentReturned: (Long, String?) -> Unit) {
    val launcher = platformRememberExternalPaymentLauncher(paymentReturned)
    LaunchedEffect(request?.id, enabled) {
        val launch = request ?: return@LaunchedEffect
        if (!enabled) return@LaunchedEffect
        if (launch.method == "13" || launch.method == "52") {
            if (claimPayment(launch.id)) {
                if (!launcher(launch)) paymentReturned(launch.id, "launch_failed")
            }
        }
    }
}
