package com.mercury.yktwx.preview

import androidx.compose.runtime.Composable
import com.mercury.yktwx.*
import com.mercury.yktwx.data.*

interface PreviewFixtures {
    fun paymentState(lost: Boolean): PaymentUiState
    fun myState(): MyUiState
    fun rechargeConfiguration(): RechargeConfiguration
    fun recipientConfiguration(recipient: RechargeRecipient): RechargeConfiguration
    fun recipients(): List<RechargeRecipient>
    fun cardConfiguration(targetAccount: String?): CardServiceConfiguration
    fun passwordConfiguration(): CardPasswordConfiguration
    fun feeConfiguration(project: FeeProject): FeeConfiguration
    fun hallState(multiple: Boolean = false): DormUiState
    fun feeQuery(project: FeeProject, detail: Boolean, level: Int, selections: Map<String, String>): FeeQuery
    fun billState(period: BillDateFilter = BillDateFilter.currentMonth(), statsType: Int = 2): BillUiState
    fun billStats(period: BillDateFilter, type: Int): BillStatsState
    @Composable fun Payment(hasProblem: Boolean)
    @Composable fun Recharge()
    @Composable fun Bill()
    @Composable fun CardPassword()
    @Composable fun Captcha()
}

object UiPreview {
    internal var fixtures: PreviewFixtures? = null
        private set
    val enabled: Boolean get() = fixtures != null

    fun install(provider: PreviewFixtures) {
        fixtures = provider
    }
}

internal val PreviewData: PreviewFixtures get() = checkNotNull(UiPreview.fixtures)
internal val PreviewNotes: PreviewFixtures get() = PreviewData
