package com.mercury.yktwx.analytics

import kotlinx.serialization.json.*
import kotlinx.serialization.SerializationException
import com.mercury.yktwx.data.*
import com.mercury.yktwx.data.life.Hui798Exception
import com.mercury.yktwx.data.life.HellobikeException
import com.mercury.yktwx.data.life.LifeDeviceException
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.PlatformIoException
import com.mercury.yktwx.platform.PlatformLock
import com.mercury.yktwx.platform.platformIsPermissionFailure
import com.mercury.yktwx.platform.platformIsSocketTimeout
import com.mercury.yktwx.platform.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class AnalyticsFeature(val id: String, val event: String?) {
    PaymentCode("payment_code", null),
    RechargeSelf("recharge_self", "recharge_self_submitted"),
    RechargeOther("recharge_other", "recharge_other_submitted"),
    Electricity("fee_electricity", "fee_electricity_submitted"),
    Water("fee_water", "fee_water_submitted"),
    Network("fee_network", "fee_network_submitted"),
    Utility("fee_utility", "fee_utility_submitted"),
    PangguiWater("panggui_water", "panggui_water_start_requested"),
    PangguiShower("panggui_shower", "panggui_shower_start_requested"),
    PangguiLaundry("panggui_laundry", "panggui_laundry_pay_submitted"),
    Hui798Water("hui798_water", "hui798_water_start_requested"),
    HellobikeRide("hellobike_ride", "hellobike_unlock_requested"),
    HellobikePayment("hellobike_payment", "hellobike_pay_submitted"),
}

internal enum class AnalyticsPlatform(val id: String) { Campus("campus"), Panggui("panggui"), Hui798("hui798"), Hellobike("hellobike") }
internal enum class AnalyticsPage { Payment, BillList, BillStats }
internal enum class AnalyticsFilter(val id: String) {
    Search("search"), Type("type"), Amount("amount"), Date("date"), Combined("combined"), Clear("clear")
}
internal enum class AnalyticsError(val id: String) {
    Offline("offline"), Network("network"), Timeout("timeout"), Auth("auth"), Business("business"),
    Parse("parse"), Integrity("integrity"), Permission("permission"), External("external"), Unknown("unknown");

    companion object {
        fun from(error: Throwable): AnalyticsError {
            if (error is CancellationException) throw error
            val causes = generateSequence(error) { it.cause?.takeUnless { cause -> cause === it } }.take(8).toList()
            return when {
                causes.any(::platformIsSocketTimeout) -> Timeout
                causes.any { it.isAuthenticationFailure() || it is LifeDeviceException && it.loginExpired || it is Hui798Exception && it.loginExpired || it is HellobikeException && it.loginExpired } -> Auth
                causes.any { it is HellobikeException && it.storageFailure } -> Integrity
                causes.any(::platformIsPermissionFailure) -> Permission
                causes.any { it is SerializationException } -> Parse
                causes.any { it is NetworkFailure || it is PlatformIoException || it is okio.IOException } -> Network
                causes.any { it is YktException || it is LifeDeviceException && it.businessRejected || it is Hui798Exception && it.rejected || it is HellobikeException && (it.rejected || it.officialRequired) } -> Business
                else -> Unknown
            }
        }
    }
}

internal class AnalyticsAttempt internal constructor(internal val authorization: Long) {
    internal var finished = false
    internal var submitted = false
}

interface AnalyticsBackend {
    fun initialize(): Boolean
    fun resume(context: PlatformContext)
    fun pause(context: PlatformContext)
    fun disable()
    fun event(id: String, properties: Map<String, String>)
}

object NoOpAnalyticsBackend : AnalyticsBackend {
    override fun initialize(): Boolean = false
    override fun resume(context: PlatformContext) = Unit
    override fun pause(context: PlatformContext) = Unit
    override fun disable() = Unit
    override fun event(id: String, properties: Map<String, String>) = Unit
}

class AppAnalytics(private val backend: AnalyticsBackend = NoOpAnalyticsBackend) {
    private val lock = PlatformLock()
    private val activeState = MutableStateFlow(false)
    val active = activeState.asStateFlow()
    private var initialized = false
    private var disabled = false
    private var accepted = false
    private var foreground = false
    private var authorization = 0L
    private var page: AnalyticsPage? = null
    private var codeFailure = false
    private val updates = mutableSetOf<Pair<String, String>>()

    /** Initialize before Activity creation on authorized cold starts, without starting foreground events. */
    fun initialize(agreed: Boolean) = lock.withLock {
        if (!agreed) {
            if (accepted) revoke()
            return@withLock
        }
        if (disabled) return@withLock
        accepted = true
        if (!initialized) initialized = runCatching { backend.initialize() }.getOrDefault(false)
    }

    fun resume(context: PlatformContext, agreed: Boolean, preview: Boolean = false) = lock.withLock {
        if (!agreed) {
            if (accepted) revoke()
            return@withLock
        }
        if (preview) {
            pause(context)
            accepted = false
            authorization++
            return@withLock
        }
        if (disabled) return@withLock
        initialize(agreed)
        if (initialized && !foreground) {
            foreground = runCatching { backend.resume(context) }.isSuccess
            activeState.value = foreground
        }
    }

    fun pause(context: PlatformContext) = lock.withLock {
        if (foreground) runCatching { backend.pause(context) }
        foreground = false
        activeState.value = false
    }

    fun background() = lock.withLock { updates.clear() }

    fun revoke() = lock.withLock {
        accepted = false
        foreground = false
        activeState.value = false
        authorization++
        page = null
        codeFailure = false
        updates.clear()
        if (initialized) {
            disabled = true
            runCatching { backend.disable() }
        }
    }

    internal fun begin(): AnalyticsAttempt? = lock.withLock {
        if (accepted && foreground && initialized && !disabled) AnalyticsAttempt(authorization) else null
    }

    internal fun submit(feature: AnalyticsFeature): AnalyticsAttempt? = lock.withLock {
        val attempt = begin() ?: return@withLock null
        submitted(attempt, feature)
        attempt
    }

    internal fun submitted(attempt: AnalyticsAttempt?, feature: AnalyticsFeature) = lock.withLock {
        if (attempt == null || attempt.submitted || !valid(attempt)) return@withLock
        attempt.submitted = true
        feature.event?.let { send(it) }
    }

    internal fun pageVisible(value: AnalyticsPage?) = lock.withLock {
        if (begin() == null || page == value) return@withLock
        page = value
        codeFailure = false
        when (value) {
            AnalyticsPage.BillList -> send("bill_list_viewed")
            AnalyticsPage.BillStats -> send("bill_stats_viewed")
            else -> Unit
        }
    }

    internal fun paymentCodeFetched(attempt: AnalyticsAttempt?) = lock.withLock {
        if (consume(attempt)) send("payment_code_fetched")
    }

    internal fun paymentCodeStatus(valid: Boolean, failure: AnalyticsError? = null) = lock.withLock {
        if (page != AnalyticsPage.Payment || begin() == null) return@withLock
        if (valid) {
            codeFailure = false
        } else if (failure != null && !codeFailure) {
            codeFailure = true
            send("operation_failed", mapOf("feature" to AnalyticsFeature.PaymentCode.id, "error_kind" to failure.id))
        }
    }

    internal fun retryPaymentCode() = lock.withLock { codeFailure = false }

    internal fun filterApplied(kind: AnalyticsFilter) = lock.withLock {
        if (begin() != null) send("bill_filter_applied", mapOf("filter_kind" to kind.id))
    }

    internal fun loginResult(attempt: AnalyticsAttempt?, platform: AnalyticsPlatform, error: AnalyticsError? = null) = lock.withLock {
        if (!consume(attempt)) return@withLock
        send("login_result", mapOf("platform" to platform.id, "outcome" to if (error == null) "success" else "failure") +
            (error?.let { mapOf("error_kind" to it.id) } ?: emptyMap()))
    }

    internal fun operationFailed(attempt: AnalyticsAttempt?, feature: AnalyticsFeature, error: AnalyticsError) = lock.withLock {
        if (attempt?.submitted == true && consume(attempt)) send("operation_failed", mapOf("feature" to feature.id, "error_kind" to error.id))
    }

    internal fun updateAvailable(attempt: AnalyticsAttempt?, version: String, channel: String) = lock.withLock {
        if (!consume(attempt) || !foreground || channel !in setOf("stable", "beta") ||
            !version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:-beta(?:\\.[0-9]+)?)?"))) return@withLock
        if (updates.add(version to channel)) send("update_available", mapOf("target_version" to version, "update_channel" to channel))
    }

    internal fun downloadResult(attempt: AnalyticsAttempt?, error: AnalyticsError? = null) = lock.withLock {
        if (!consume(attempt)) return@withLock
        send("update_download_result", mapOf("outcome" to if (error == null) "success" else "failure") +
            (error?.let { mapOf("error_kind" to it.id) } ?: emptyMap()))
    }

    internal fun installHandoff() = lock.withLock { if (begin() != null) send("update_install_handoff") }

    private fun consume(attempt: AnalyticsAttempt?): Boolean {
        if (attempt == null || !valid(attempt)) return false
        attempt.finished = true
        return true
    }

    private fun valid(attempt: AnalyticsAttempt) =
        !attempt.finished && accepted && !disabled && attempt.authorization == authorization

    private fun send(event: String, properties: Map<String, String> = emptyMap()) {
        runCatching { backend.event(event, properties) }
    }

}

internal fun FeeProject.analyticsFeature() = when (this) {
    FeeProject.Network -> AnalyticsFeature.Network
    FeeProject.FamilyWater -> AnalyticsFeature.Water
    FeeProject.Commercial -> AnalyticsFeature.Utility
    else -> AnalyticsFeature.Electricity
}
