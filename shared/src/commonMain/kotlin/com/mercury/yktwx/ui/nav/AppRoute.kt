package com.mercury.yktwx.ui.nav

import com.mercury.yktwx.data.life.LifeFeature
import com.mercury.yktwx.data.life.LifeProvider
import com.mercury.yktwx.state.BillReference
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable data object Main : AppRoute
    @Serializable data object Profile : AppRoute
    @Serializable data object Account : AppRoute
    @Serializable data object About : AppRoute
    @Serializable data object Settings : AppRoute
    @Serializable data object HellobikeAccount : AppRoute
    @Serializable data object Theme : AppRoute
    @Serializable data object References : AppRoute
    @Serializable data object Scanner : AppRoute
    @Serializable data class BillDetail(val bill: BillReference) : AppRoute
    @Serializable data class LifeDevice(
        val provider: LifeProvider = LifeProvider.Panggui,
        val feature: LifeFeature = LifeFeature.Water,
        val deviceId: String? = null,
        val sessionId: String? = null,
        /** Platform identity, never a credential. A mismatching account cannot reopen a device operation. */
        val account: String? = null,
        val skuId: String? = null,
    ) : AppRoute {
        val scanning get() = deviceId == null && sessionId == null
        val valid get() = (deviceId == null || deviceId.length in 1..256 && deviceId.none(Char::isISOControl)) &&
            (sessionId == null || sessionId.length in 1..256) && (account == null || account.length in 1..256) && (skuId == null || skuId.length in 1..256) &&
            !(sessionId != null && deviceId != null) && (provider == LifeProvider.Panggui && feature != LifeFeature.Ride ||
                provider == LifeProvider.Hui798 && feature == LifeFeature.Water || provider == LifeProvider.Hellobike && feature == LifeFeature.Ride)
    }
}

/**
 * Miuix registers concrete runtime types; the sealed serializer alone does not register entries.
 * [lifeTransition] is selected from the LifeDevice entry origin, not from the route type.
 */
internal fun NavEntryBuilder.appEntries(
    swipe: NavSwipeDirection,
    lifeTransition: NavTransition,
    content: @Composable (AppRoute) -> Unit,
) {
    val hostedContent: @Composable (AppRoute) -> Unit = { route ->
        CompositionLocalProvider(LocalInNavDisplay provides true) {
            content(route)
        }
    }
    entry<AppRoute.Main>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.Profile>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.Account>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.About>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.Settings>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.HellobikeAccount>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.Theme>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.References>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.Scanner>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.BillDetail>(swipeDismiss = swipe, content = hostedContent)
    entry<AppRoute.LifeDevice>(
        contentKey = { "life-device" },
        transition = lifeTransition,
        swipeDismiss = swipe,
        content = hostedContent,
    )
}
