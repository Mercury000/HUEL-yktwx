package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.ui.components.AppCard as Card
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mercury.yktwx.BillStatsState
import com.mercury.yktwx.data.BillDateMode
import com.mercury.yktwx.data.BillRecord
import com.mercury.yktwx.ui.components.*
import com.mercury.yktwx.ui.nav.AppRoute
import com.mercury.yktwx.ui.nav.appNavTransitionSource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.nav.transition.NavTransitionCorners
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun LazyListScope.billStatsTabs(stats: BillStatsState, onTypeChange: (Int) -> Unit,
    motion: BillContentMotion?, selectedType: Int) {
    billMotionItem("tabs", motion) {
        Column {
        BillStatsTypeTabs(selectedType, onTypeChange)
        ReadNotice(readError(stats.error.takeIf { stats.loaded }, stats.errorKind), cached = true, topSpacing = 20.dp)
        }
    }
}

@Composable
internal fun BillStatsTypeTabs(selectedType: Int, onTypeChange: (Int) -> Unit) {
    AppTabRow(
        tabs = listOf("支出", "收入"),
        selectedTabIndex = if (selectedType == 2) 0 else 1,
        onTabSelected = { index -> onTypeChange(if (index == 0) 2 else 1) },
        modifier = Modifier.fillMaxWidth().testTag("bill-type-tabs"),
    )
}

internal fun LazyListScope.billStatsContent(stats: BillStatsState, onTypeChange: (Int) -> Unit, onRetry: () -> Unit,
    onOpenDetail: (BillRecord) -> Unit, motion: BillContentMotion? = null, selectedType: Int = stats.type,
    includeTabs: Boolean = true, detailRoute: ((BillRecord) -> AppRoute.BillDetail)? = null) {
    if (includeTabs) billStatsTabs(stats, onTypeChange, motion, selectedType)
    else if (stats.error != null && stats.loaded) billMotionItem("stats-notice", motion) {
        ReadNotice(readError(stats.error, stats.errorKind), cached = true, topSpacing = 0.dp)
    }
    if (stats.error != null) {
        if (!stats.loaded) {
            billMotionItem("error", motion) {
                BillErrorCard(checkNotNull(readError(stats.error, stats.errorKind)))
            }
            return
        }
    }
    billMotionItem("overview", motion) { StatsOverview(stats) }
    if (stats.period.trendSupported) billMotionItem("trend", motion) {
        Card(Modifier.fillMaxWidth().testTag("bill-stats-trend")) {
            Column(Modifier.padding(20.dp)) {
                key(stats.period, stats.type) {
                    ReadContent(stats, pending = { !it.dailyLoaded && it.dailyError == null },
                        contentKey = { if (it.dailyLoaded) "content" else if (it.dailyError != null) "error" else "pending" }) { displayed ->
                        when {
                            displayed.dailyLoaded -> DailyBillChart(displayed.daily, displayed.period.mode)
                            displayed.dailyError != null -> ReadUnavailable(checkNotNull(readError(displayed.dailyError, displayed.dailyErrorKind)))
                            else -> DailyBillChartPlaceholder()
                        }
                    }
                }
                ReadNotice(readError(stats.dailyError.takeIf { stats.dailyLoaded }, stats.dailyErrorKind), cached = true)
            }
        }
    }
    billMotionItem("category", motion) {
        ReadLayout(Modifier.fillMaxWidth()) {
        Card(Modifier.fillMaxWidth().testTag("bill-stats-category")) {
            Column(Modifier.padding(20.dp)) {
                key(stats.period, stats.type) {
                    ReadContent(stats, pending = { !it.categoriesLoaded && it.categoriesError == null },
                        contentKey = { if (it.categoriesLoaded) "content" else if (it.categoriesError != null) "error" else "pending" }) { displayed ->
                        when {
                            displayed.categoriesLoaded -> CategoryDonutChart(displayed.categories, displayed.type)
                            displayed.categoriesError != null -> ReadUnavailable(checkNotNull(readError(displayed.categoriesError, displayed.categoriesErrorKind)))
                            else -> CategoryDonutChartPlaceholder()
                        }
                    }
                }
                ReadNotice(readError(stats.categoriesError.takeIf { stats.categoriesLoaded }, stats.categoriesErrorKind), cached = true)
            }
        }
        }
    }
    if (!stats.rankingLoaded && stats.rankingError == null) billMotionItem("ranking", motion) {
        BillLoadingCard("正在加载单笔排行")
    } else if (stats.ranking.isNotEmpty() || stats.rankingError != null) billMotionItem("ranking", motion) {
        Column {
            if (stats.ranking.isNotEmpty()) StatsRanking(stats.ranking, onOpenDetail, detailRoute)
            ReadNotice(readError(stats.rankingError.takeIf { stats.ranking.isNotEmpty() }, stats.rankingErrorKind), cached = true)
            if (stats.ranking.isEmpty() && stats.rankingError != null)
                Card(Modifier.fillMaxWidth()) { ReadUnavailable(checkNotNull(readError(stats.rankingError, stats.rankingErrorKind))) }
        }
    }
}

@Composable
private fun StatsOverview(stats: BillStatsState) {
    // Categories cover every supported date range. Never switch the total between partial sources.
    val total = stats.categories.takeIf { stats.categoriesLoaded }?.sumOf { it.amountCents }
    val amountPending = !stats.categoriesLoaded && stats.categoriesError == null
    val detailPending = stats.period.trendSupported && !stats.dailyLoaded && stats.dailyError == null
    val typeLabel = if (stats.type == 2) "支出" else "收入"
    val activeDays = stats.daily.count { it.amountCents > 0 }
    val periodLabel = billDateScopeLabel(stats.period)
    val heading = when (stats.period.mode) {
        BillDateMode.Day, BillDateMode.Range -> "${typeLabel}合计"
        BillDateMode.Month, BillDateMode.Year -> "${periodLabel}${typeLabel}合计"
    }
    val detail = when (stats.period.mode) {
        BillDateMode.Month -> "${fullDate(stats.period.start)} 至 ${stats.period.end.dayOfMonth}日" +
            if (stats.dailyLoaded) " · $activeDays 天有记录" else ""
        BillDateMode.Year -> if (stats.dailyLoaded) if (activeDays > 0) "共 $activeDays 个月有记录" else "暂无记录"
            else "${fullDate(stats.period.start)} 至 ${fullDate(stats.period.end)}"
        BillDateMode.Day -> fullDate(stats.period.start)
        BillDateMode.Range -> "${fullDate(stats.period.start)} 至 ${fullDate(stats.period.end)}"
    }
    Card(Modifier.fillMaxWidth().testTag("bill-stats-overview").then(
        if (amountPending) Modifier.semantics { contentDescription = "正在加载统计" } else Modifier)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UpdatedText(heading, numeric = false, fontSize = 13.sp, lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            // Reset the outer snapshot as well as the number when changing queries.
            key(stats.period, stats.type) {
                ReadContent(amountPending to total, pending = { it.first }, contentKey = { it.first }) { (reading, amount) ->
                    if (reading) DashboardPlaceholder(30.sp, Modifier.fillMaxWidth(), fraction = .58f, lineHeight = 38.sp, sample = "¥ 0.00")
                    else UpdatedText(
                        amount?.let(::money) ?: "—", Modifier.testTag("bill-stats-amount"), prefix = "¥ ",
                        fontSize = 30.sp, lineHeight = 38.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stats.type == 1) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            ReadText(
                if (detailPending) null else detail, Modifier.fillMaxWidth(), fraction = .68f,
                fontSize = 12.sp, lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private fun fullDate(date: kotlinx.datetime.LocalDate): String =
    "${date.year}年${date.monthNumber}月${date.dayOfMonth}日"

@Composable
private fun StatsRanking(ranking: List<BillRecord>, onOpenDetail: (BillRecord) -> Unit,
    detailRoute: ((BillRecord) -> AppRoute.BillDetail)?) {
    Card(Modifier.fillMaxWidth().testTag("bill-stats-ranking")) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "单笔排行",
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            ranking.forEachIndexed { index, record ->
                val route = detailRoute?.invoke(record)
                val bottomCorner = if (index == ranking.lastIndex) CardDefaults.CornerRadius else 0.dp
                ActionSurface(onClick = { onOpenDetail(record) }, shape = RectangleShape,
                    modifier = Modifier.fillMaxWidth().then(if (route != null) Modifier.appNavTransitionSource(route,
                        cornerRadius = 0.dp, containerColor = MiuixTheme.colorScheme.surfaceContainer,
                        corners = NavTransitionCorners(0.dp, 0.dp, bottomCorner, bottomCorner),
                        sourceKey = "bill-ranking-${record.stableId}") else Modifier)) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${index + 1}",
                                modifier = Modifier.width(24.dp),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (index < 3) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            BillIcon(record.icon, size = 34.dp, income = record.income)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                UpdatedText(
                                    record.resume.ifBlank { record.payName.ifBlank { "校园卡交易" } },
                                    numeric = false, fontSize = 14.sp,
                                )
                                UpdatedText(
                                    billTimeLabel(record), numeric = false, fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            UpdatedText(
                                money(record.amountCents), prefix = if (record.income) "+¥ " else "-¥ ", identity = record.stableId,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = if (record.income) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        // Keep the original inset inside both press feedback and the source outline.
                        if (index == ranking.lastIndex) Spacer(Modifier.height(4.dp))
                    }
                }
                if (index != ranking.lastIndex) HorizontalDivider(Modifier.padding(start = 74.dp))
            }
        }
    }
}
