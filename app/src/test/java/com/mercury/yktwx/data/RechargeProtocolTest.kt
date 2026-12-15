package com.mercury.yktwx.data

import com.mercury.yktwx.platform.PlatformDecimal
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class RechargeProtocolTest {
    @Test fun sharedAmountsMatchAndroidDecimalArithmetic() {
        val values = listOf("0", "0.00", "0e2", "-0.0009", "0.0009", "-0.005", "0.01", "-0.01", "9.995", "1.20", "99999999999999999999")
        for (raw in values) {
            val expected = BigDecimal(raw)
            val value = PlatformDecimal.parse(raw)
            assertEquals(expected.signum(), value.signum())
            assertEquals(expected.setScale(2, RoundingMode.HALF_UP).toPlainString(), value.setScale(2).toPlainString())
            for (other in values) {
                val operand = PlatformDecimal.parse(other)
                assertEquals((expected + BigDecimal(other)).toPlainString(), (value + operand).toPlainString())
                assertEquals((expected - BigDecimal(other)).toPlainString(), (value - operand).toPlainString())
            }
        }
        assertEquals(12L, PlatformDecimal.parse("12.00").toLongExact())
        assertEquals(1200L, PlatformDecimal.parse("12.00").toCentsExact())
        assertTrue(runCatching { PlatformDecimal.parse("0.01").toIntExact() }.isFailure)
        assertNull(PlatformDecimal.parseOrNull("1e2147483647"))
        assertNull(PlatformDecimal.parseOrNull("1e-2147483648"))
    }

    private fun pending() = PendingRecharge("123456", "fake-account", "401", 1000, "FAKE-ORDER", "81")
    private fun form(order: String = "FAKE-ORDER", host: String = "wx.tenpay.com", extra: String = ""): String {
        val redirect = URLEncoder.encode("https://yktwx2.huel.edu.cn/payment/?name=result&orderid=" + order + "&payid=81", StandardCharsets.UTF_8)
        return "<form method='POST' action='https://" + host + "/cgi-bin/mmpayweb-bin/checkmweb?prepay_id=fake-prepay&amp;ct=1&amp;sign=fake-sign&amp;package=fake&amp;redirect_url=" + redirect + "'><input name='' value='' type='hidden'>" + extra + "</form><script>DO_NOT_EXECUTE()</script>"
    }
    private fun rejected(action: () -> Unit) {
        try { action(); fail("Expected sanitized error") } catch (e: YktException) { assertFalse(e.message.orEmpty().contains("fake-sign")) }
    }
    @Test fun decimalInputUsesExactCentsWithoutFloatingPoint() {
        assertEquals(1000L, RechargeMoney.cents("10"))
        assertEquals(1L, RechargeMoney.cents("0.01"))
        assertEquals("10.00", RechargeMoney.yuan(1000))
        assertEquals("50", RechargeMoney.label(5000))
        listOf("", "0", "-1", "1e2", "1.001", "NaN", "1.", ".5", " 10").forEach { assertNull(RechargeMoney.cents(it)) }
        assertEquals(1000, RechargeMoney.responseCents(10))
        assertEquals(1001, RechargeMoney.responseCents("10.01"))
        rejected { RechargeMoney.responseCents("10.001") }
    }
    @Test fun amountRulesHonorConfiguredOptionsAndLimits() {
        val fixed = RechargeConfiguration("401", "fake", listOf(1000, 5000), 1000, 5000, false, false)
        assertNull(fixed.amountError(1000))
        assertNotNull(fixed.amountError(2000))
        assertNotNull(fixed.amountError(100))
        assertNotNull(fixed.amountError(6000))
        val ints = RechargeConfiguration("401", "fake", emptyList(), 1, 50000, true, true)
        assertEquals("请输入有效的整数金额", ints.amountError(null))
        assertEquals("仅支持整数金额", ints.amountError(1001))
        assertNull(ints.amountError(1000))
        val decimals = RechargeConfiguration("401", "fake", emptyList(), 1, 50000, true, false)
        assertEquals("请输入有效金额，最多两位小数", decimals.amountError(null))
        assertNull(decimals.amountError(1001))
    }
    @Test fun frontendSignatureMatchesOfflineFakeFixture() {
        val p = RechargeProtocol.signed(mapOf("amount" to "10.00", "empty" to "", "zero" to "0"), "20261021070000", "fake-nonce")
        assertEquals("FA3F6B67B782E184E69476952C3147405517C81FE761B48A67BEF0D6F332632E", p["SIGN"])
        assertFalse(p.containsKey("SECRET_KEY"))
        assertEquals("SHA256", p["SIGN_TYPE"])
    }
    @Test fun schoolRedirectOnlyExtractsOrderWithoutLeakingToken() {
        val order = RechargeProtocol.orderFromLocation("https://yktwx2.huel.edu.cn/payment/?orderid=FAKE-ORDER&paytypeid=81&paytype=CAMPUSCARD&chooseAccount=false&token=fake-token")
        assertEquals("FAKE-ORDER", order.orderId)
        assertEquals("FAKE-ORDER", RechargeProtocol.orderFromLocation("/payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD").orderId)
        assertEquals("FAKE-ORDER", RechargeProtocol.orderFromLocation("/pay%6Dent/?orderid=FAKE-ORDER&paytype=CAMPUSCARD").orderId)
        rejected { RechargeProtocol.orderFromLocation("${RechargeProtocol.SCHOOL}:443/payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD") }
        rejected { RechargeProtocol.orderFromLocation(" /payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD") }
        rejected { RechargeProtocol.orderFromLocation("${RechargeProtocol.SCHOOL}:0/payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD") }
        assertFalse(order.toString().contains("fake-token"))
        rejected { RechargeProtocol.orderFromLocation("https://evil.invalid/payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD") }
        rejected { RechargeProtocol.orderFromLocation("http://yktwx2.huel.edu.cn/payment/?orderid=FAKE-ORDER&paytype=CAMPUSCARD") }
        rejected { RechargeProtocol.orderFromLocation("https://yktwx2.huel.edu.cn/payment/?orderid=ONE&orderid=TWO&paytype=CAMPUSCARD") }
    }
    @Test fun paymentFormCanContainScriptsButNeverExecutesThem() {
        val action = RechargeProtocol.paymentFormAction(form(), pending())
        assertEquals("wx.tenpay.com", action.host)
        assertEquals("fake-prepay", RechargeProtocol.query(action)["prepay_id"])
        rejected { RechargeProtocol.paymentFormAction(form(host = "evil.invalid"), pending()) }
        rejected { RechargeProtocol.paymentFormAction(form(order = "OTHER"), pending()) }
        rejected { RechargeProtocol.paymentFormAction(form(extra = "<input name='token' value='fake-token'>"), pending()) }
        rejected { RechargeProtocol.paymentFormAction(form() + form(), pending()) }
    }
    @Test fun onlyMatchingWechatPaymentUriMayLaunch() {
        val uri = "weixin://wap/pay?prepayid%3Dfake-prepay&package=fake-package&noncestr=fake-nonce&sign=fake-sign"
        val launch = RechargeProtocol.wechatUri("<script>var url='" + uri + "';</script>", "fake-prepay")
        assertEquals(uri, launch.uri)
        assertFalse(launch.toString().contains("fake-sign"))
        rejected { RechargeProtocol.wechatUri("weixin://dl/chat?user=fake") }
        rejected { RechargeProtocol.wechatUri(uri, "other-prepay") }
        rejected { RechargeProtocol.wechatUri(uri + "&token=fake-token") }
        rejected { RechargeProtocol.wechatUri(uri + " " + uri.replace("fake-sign", "other-sign")) }
    }
}
