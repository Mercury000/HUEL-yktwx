package com.mercury.yktwx.data

import kotlinx.serialization.json.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.net.URLDecoder
import kotlinx.datetime.LocalDate
import com.mercury.yktwx.platform.YearMonthValue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Exercises bill request construction and parsing without contacting the real server. */
class BillApiTest {
    private class FakeResponse(url: URL, private val status: Int, body: JsonObject) : HttpFixture(url) {
        private val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val sent = ByteArrayOutputStream()
        var disconnected = false

        override fun close() { disconnected = true }

        override fun statusCode() = status
        override fun bodyStream(): InputStream = ByteArrayInputStream(bytes)
        override fun errorBodyStream(): InputStream = ByteArrayInputStream(bytes)
        override fun requestBodyStream(): OutputStream = sent

    }

    private class ScriptedBillsApi(private val status: Int = 200) {
        val calls = mutableListOf<FakeResponse>()
        private val record = jsonObjectOf("orderId" to ("BILL-01"), "resume" to ("第一餐厅-扫码支付"), "payName" to ("扫码支付"), "turnoverType" to ("二维码支付"), "icon" to ("qrCode-payment"), "typeId" to ("4"), "typeFrom" to ("2"), "tranamt" to (800.6), "cardBalance" to (8236.5), "feeAmt" to (0.4), "effectdateStr" to ("2026-10-20 12:05:00"), "jndatetimeStr" to ("2026-10-20 12:06:00"), "fromAccount" to ("校园卡"), "posCode" to ("POS-01"), "remark" to (JsonNull), "toMerchant" to ("第一餐厅"), "sno" to ("20260001"), "labelName" to (JsonNull))
        private val page = jsonObjectOf("records" to (jsonArrayOf(listOf(record))), "total" to (1), "size" to (8), "current" to (2), "pages" to (1))
        private val summary = jsonObjectOf("income" to (20000.0), "expenses" to (20540.4))
        private val types = jsonArrayOf(listOf(jsonObjectOf("id" to ("4"), "name" to ("二维码支付"), "icon" to ("qrCode-payment"))))
        private val categories = jsonArrayOf(listOf(jsonObjectOf("turnoverType" to ("餐饮"), "amount" to (300.0), "typeId" to ("4"), "icon" to ("consume")), jsonObjectOf("turnoverType" to ("超市"), "amount" to (1000.0), "typeId" to ("5"), "icon" to ("consume"))))
        private val daily = jsonObjectOf("2026-10-02" to (500.0), "2026-10-01" to (300.4), "not-a-date" to (99.0))
        private val yearlyDaily = jsonObjectOf("2026-02" to (2000.0), "2026-01" to (1000.4), "not-a-month" to (99.0))

        val api = fixtureYktApi { url ->
            check(url.protocol == "https" && url.host == "yktwx2.huel.edu.cn")
            val data = when (url.path) {
                "/berserker-search/search/personal/turnover" -> page
                "/berserker-search/statistics/turnover/count" -> summary
                "/berserker-search/search/turnoverType" -> types
                "/berserker-search/statistics/turnover" -> categories
                "/berserker-search/statistics/turnover/sum/user" ->
                    if (url.query.contains("dateType=year")) yearlyDaily else daily
                else -> error("Unexpected request path: ${url.path}")
            }
            val body = jsonObjectOf("code" to (200), "data" to (data))
            FakeResponse(url, status, body).also { calls.add(it) }
        }
    }

    private fun query(url: URL): Map<String, String> = url.query.split('&').associate {
        val pair = it.split('=', limit = 2)
        URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
    }

    @Test fun billListAndRankingUseWebsitePagingAndSortParameters() = runBlocking {
        val fake = ScriptedBillsApi()
        val page = fake.api.bills(
            "fake-token", 2, 8, "2026-10-01", "2026-10-31", "4", 100, 5000, " 食堂 ",
        )
        assertEquals(1, page.items.size)
        assertEquals(2, page.current)
        assertEquals(1, page.pages)

        val list = fake.calls[0]
        assertEquals("/berserker-search/search/personal/turnover", list.url.path)
        assertEquals("bearer fake-token", list.request.header("synjones-auth"))
        assertNull(list.request.header("Cookie"))
        assertEquals(
            mapOf(
                "current" to "2", "size" to "8", "timeFrom" to "2026-10-01", "timeTo" to "2026-10-31",
                "typeId" to "4", "amountFrom" to "100", "amountTo" to "5000", "info" to "食堂",
                "synAccessSource" to "h5",
            ),
            query(list.url),
        )
        assertTrue(list.disconnected)

        val ranking = fake.api.billRanking("fake-token", 2, "2026-10-01", "2026-10-31", 5)
        assertEquals(1, ranking.size)
        val rank = fake.calls[1]
        assertEquals("/berserker-search/search/personal/turnover", rank.url.path)
        val rankQuery = query(rank.url)
        assertEquals("1", rankQuery["current"])
        assertEquals("5", rankQuery["size"])
        assertEquals("2", rankQuery["type"])
        assertEquals("tranamt", rankQuery["sortFields"])
        assertEquals("desc", rankQuery["sortType"])
        assertTrue(rank.disconnected)
    }

    @Test fun billStatisticsRequestsUseMonthAndTypeParameters() = runBlocking {
        val fake = ScriptedBillsApi()
        fake.api.billSummary("fake-token", "2026-10-01", "2026-10-31")
        fake.api.billTypes("fake-token")
        fake.api.billCategories("fake-token", 2, "2026-10-01", "2026-10-31")
        fake.api.billTrend("fake-token", 2, BillDateFilter.month(YearMonthValue(2026, 10)))
        fake.api.billTrend("fake-token", 2, BillDateFilter.year(2026))

        assertEquals("/berserker-search/statistics/turnover/count", fake.calls[0].url.path)
        assertEquals(
            mapOf("timeFrom" to "2026-10-01", "timeTo" to "2026-10-31", "synAccessSource" to "h5"),
            query(fake.calls[0].url),
        )
        assertEquals("/berserker-search/search/turnoverType", fake.calls[1].url.path)
        assertEquals(
            mapOf("type" to "2", "timeFrom" to "2026-10-01", "timeTo" to "2026-10-31", "synAccessSource" to "h5"),
            query(fake.calls[2].url),
        )
        assertEquals("/berserker-search/statistics/turnover/sum/user", fake.calls[3].url.path)
        assertEquals(
            mapOf(
                "dateStr" to "2026-10", "dateType" to "month", "statisticsDateStr" to "day",
                "type" to "2", "synAccessSource" to "h5",
            ),
            query(fake.calls[3].url),
        )
        assertEquals(
            mapOf(
                "dateStr" to "2026", "dateType" to "year", "statisticsDateStr" to "month",
                "type" to "2", "synAccessSource" to "h5",
            ),
            query(fake.calls[4].url),
        )
        assertTrue(fake.calls.all { it.request.header("synjones-auth") == "bearer fake-token" })
        assertTrue(fake.calls.all { it.disconnected })
    }

    @Test fun billCountUsesDirectionFilterAndReadsTotal() = runBlocking {
        val fake = ScriptedBillsApi()
        val count = fake.api.billCount("fake-token", "2026-10-01", "2026-10-31", 2)
        assertEquals(1, count)

        val call = fake.calls.single()
        assertEquals("/berserker-search/search/personal/turnover", call.url.path)
        assertEquals(
            mapOf(
                "current" to "1", "size" to "1", "timeFrom" to "2026-10-01", "timeTo" to "2026-10-31",
                "type" to "2", "synAccessSource" to "h5",
            ),
            query(call.url),
        )
        assertTrue(call.disconnected)
    }

    @Test fun billPayloadsAreParsedWithoutNullStringsOrLostCents() = runBlocking {
        val fake = ScriptedBillsApi()
        val record = fake.api.bills("fake-token", 1, 8, "2026-10-01", "2026-10-31", null, null, null, null).items.single()
        assertEquals("BILL-01", record.orderId)
        assertEquals("第一餐厅-扫码支付", record.resume)
        assertEquals(801, record.amountCents)
        assertEquals(8237, record.balanceCents)
        assertEquals(0, record.feeCents)
        assertEquals("", record.remark)
        assertEquals("", record.labelName)
        assertFalse(record.income)

        val summary = fake.api.billSummary("fake-token", "2026-10-01", "2026-10-31")
        assertEquals(20000, summary.incomeCents)
        assertEquals(20540, summary.expensesCents)

        val type = fake.api.billTypes("fake-token").single()
        assertEquals(BillType("4", "二维码支付"), type)

        val categories = fake.api.billCategories("fake-token", 2, "2026-10-01", "2026-10-31")
        assertEquals(listOf("超市", "餐饮"), categories.map { it.name })
        assertEquals(1000, categories[0].amountCents)

        val daily = fake.api.billTrend("fake-token", 2, BillDateFilter.month(YearMonthValue(2026, 10)))
        assertEquals(listOf(LocalDate(2026, 10, 1), LocalDate(2026, 10, 2)), daily.map { it.date })
        assertEquals(listOf(300L, 500L), daily.map { it.amountCents })

        val yearly = fake.api.billTrend("fake-token", 2, BillDateFilter.year(2026))
        assertEquals(listOf(YearMonthValue(2026, 1), YearMonthValue(2026, 2)), yearly.map { YearMonthValue.from(it.date) })
        assertEquals(listOf(1000L, 2000L), yearly.map { it.amountCents })
    }

    @Test fun rejectedBillRequestMapsToAuthenticationRequired() = runBlocking {
        val fake = ScriptedBillsApi(status = 401)
        try {
            fake.api.bills("fake-token", 1, 8, "2026-10-01", "2026-10-31", null, null, null, null)
            fail("Expected authentication failure")
        } catch (_: AuthenticationRequired) {
        }
        assertTrue(fake.calls.single().disconnected)
    }
}
