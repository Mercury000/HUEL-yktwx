package com.mercury.yktwx.data

import com.mercury.yktwx.platform.ParsedUrl
import com.mercury.yktwx.platform.currentLocalDateTime
import com.mercury.yktwx.platform.formatCompactTimestamp
import com.mercury.yktwx.platform.randomUuid
import com.mercury.yktwx.platform.sha256Hex
import com.mercury.yktwx.platform.urlDecode

/** Parses only allowlisted protocol fields; never evaluates the returned HTML or JavaScript. */
object RechargeProtocol {
    const val SCHOOL = "https://yktwx2.huel.edu.cn"
    private const val PUBLIC_APP_ID = "56321"
    // Public integration value shipped by the school frontend, NOT a WeChat merchant private key.
    private const val PUBLIC_FRONTEND_KEY = "0osTIhce7uPvDKHz6aa67bhCukaKoYl4"
    fun signed(fields: Map<String, String>, time: String = currentLocalDateTime().formatCompactTimestamp(), nonce: String = randomUuid().replace("-", "")): Map<String, String> {
        val params = fields + mapOf("APP_ID" to PUBLIC_APP_ID, "TIMESTAMP" to time, "SIGN_TYPE" to "SHA256", "NONCE" to nonce)
        val raw = params.entries.sortedBy { it.key }.filter { (k, v) -> k !in listOf("SIGN", "SECRET_KEY") && v.isNotEmpty() }
            .joinToString("") { "${it.key}=${it.value}&" } + "SECRET_KEY=" + PUBLIC_FRONTEND_KEY
        val sign = sha256Hex(raw).uppercase()
        return params + ("SIGN" to sign)
    }
    fun query(uri: ParsedUrl): Map<String, String> {
        val pairs = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map {
            val p = it.split('=', limit = 2)
            urlDecode(p[0]) to urlDecode(p.getOrElse(1) { "" })
        }
        require(pairs.map { it.first }.distinct().size == pairs.size)
        return pairs.toMap()
    }
    fun orderFromLocation(location: String): RechargeOrder = runCatching {
        val uri = ParsedUrl.resolve(SCHOOL + "/", location)
        require(uri.scheme == "https" && uri.host == "yktwx2.huel.edu.cn" && uri.port == 0 && !uri.hasUserInfo && uri.fragment == null)
        require(uri.path == "/payment/" && location.length < 16_384)
        val q = query(uri)
        val order = q["orderid"].orEmpty()
        require(validId(order) && q["paytype"] == "CAMPUSCARD")
        RechargeOrder(order, q["paytypeid"]?.also { require(it.matches(Regex("[0-9]{1,12}"))) })
    }.getOrElse { throw YktException("充值下单响应异常") }
    fun validId(value: String) = value.matches(Regex("[A-Za-z0-9_-]{1,128}"))
    private fun htmlDecode(value: String) = value.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    private fun attributes(tag: String): Map<String, String> {
        val matches = Regex("([A-Za-z][A-Za-z0-9_-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").findAll(tag).toList()
        require(matches.map { it.groupValues[1].lowercase() }.distinct().size == matches.size)
        return matches.associate { it.groupValues[1].lowercase() to htmlDecode(it.groupValues[2].ifEmpty { it.groupValues[3] }) }
    }
    fun paymentFormAction(html: String, pending: PendingRecharge, feePayment: Boolean = false): ParsedUrl = runCatching {
        require(html.length <= 65_536)
        val forms = Regex("<form\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).toList()
        require(forms.size == 1)
        val attrs = attributes(forms.single().value)
        require(attrs["method"].equals("post", ignoreCase = true))
        // Only the observed empty hidden input is supported. Never forward school credentials.
        Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach {
            val input = attributes(it.value)
            require(input["name"].isNullOrEmpty() && input["value"].isNullOrEmpty())
        }
        val uri = ParsedUrl.parse(attrs["action"] ?: error("No action"))
        require(uri.scheme == "https" && uri.host == "wx.tenpay.com" && uri.port == 0 && !uri.hasUserInfo && uri.fragment == null)
        require(uri.path == "/cgi-bin/mmpayweb-bin/checkmweb")
        val q = query(uri)
        require(q.keys == setOf("prepay_id", "ct", "sign", "package", "redirect_url"))
        require(q.values.all { it.isNotBlank() })
        val back = ParsedUrl.parse(q.getValue("redirect_url"))
        val returnPath = if (feePayment) "/charge-app" else "/payment/"
        require(back.scheme == "https" && back.host == "yktwx2.huel.edu.cn" && back.port == 0 && !back.hasUserInfo && back.fragment == null && back.path == returnPath)
        val bq = query(back)
        require(bq.keys == setOf("name", "orderid", "payid") && bq["name"] == (if (feePayment) "payResult" else "result") && bq["orderid"] == pending.orderId && bq["payid"] == pending.payId)
        uri
    }.getOrElse { throw YktException("暂不支持该微信支付响应") }
    fun wechatUri(html: String, expectedPrepayId: String? = null): WechatRechargeLaunch = runCatching {
        require(html.length <= 262_144)
        val uris = Regex("weixin://wap/pay\\?[^\\s\"'<>]+", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.distinct().toList()
        require(uris.size == 1)
        val raw = uris.single()
        require(raw.length <= 4096 && !raw.contains('\\'))
        val uri = ParsedUrl.parse(raw)
        require(uri.scheme == "weixin" && uri.host == "wap" && uri.path == "/pay" && !uri.hasUserInfo && uri.port == 0 && uri.fragment == null)
        // The observed bridge encodes the first '=' as %3D. Preserve the original signed URI.
        val decoded = urlDecode(uri.rawQuery.orEmpty())
        val q = query(ParsedUrl.parse("https://placeholder.invalid/?" + decoded))
        require(q.keys == setOf("prepayid", "package", "noncestr", "sign") && q.values.all { it.isNotBlank() })
        require(expectedPrepayId == null || q["prepayid"] == expectedPrepayId)
        WechatRechargeLaunch(raw)
    }.getOrElse { throw YktException("未取得受支持的微信跳转") }
}
