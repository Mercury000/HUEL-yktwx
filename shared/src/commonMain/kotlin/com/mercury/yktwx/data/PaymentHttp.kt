package com.mercury.yktwx.data

import com.mercury.yktwx.platform.HttpBody
import com.mercury.yktwx.platform.HttpRequest
import com.mercury.yktwx.platform.HttpTransport
import com.mercury.yktwx.platform.ParsedUrl
import com.mercury.yktwx.platform.PlatformIoException
import com.mercury.yktwx.platform.base64Encode
import kotlinx.serialization.json.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared first-party transport; no Cookie jar, redirects or retries of POSTs. */
internal class PaymentHttp(private val client: HttpTransport) {
    internal class Response(val status: Int, val body: String, val location: String?)
    suspend fun request(path: String, token: String, params: Map<String, String> = emptyMap(), form: Map<String, String>? = null,
        chargeClient: Boolean = false, jsonBody: JsonObject? = null): Response {
        require(form == null || jsonBody == null)
        val url = if (form == null && jsonBody == null) {
            ParsedUrl.buildUrl(RechargeProtocol.SCHOOL + path, params + ("synAccessSource" to "h5"))
        } else {
            RechargeProtocol.SCHOOL + path
        }
        return exchange(ParsedUrl.parse(url), token, form, chargeClient = chargeClient, jsonBody = jsonBody)
    }
    private suspend fun exchange(uri: ParsedUrl, token: String?, form: Map<String, String>?, bridge: Boolean = false,
        chargeClient: Boolean = false, jsonBody: JsonObject? = null): Response {
        try {
            val headers = linkedMapOf<String, String>()
            if (bridge) {
                headers["Referer"] = RechargeProtocol.SCHOOL + "/"
                headers["Accept"] = "text/html"
                headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
            } else {
                headers["synAccessSource"] = "h5"
                headers["synjones-auth"] = "bearer " + token
                if (chargeClient) headers["Authorization"] = "Basic " + base64Encode("charge:charge_secret".encodeToByteArray())
            }
            val body = when {
                jsonBody != null -> HttpBody.Text(jsonBody.toString(), "application/json;charset=UTF-8")
                form != null -> HttpBody.Form(form)
                else -> null
            }
            val response = client.execute(
                HttpRequest(
                    url = uri.toString(),
                    method = if (body != null) "POST" else "GET",
                    headers = headers,
                    body = body,
                    maxResponseBytes = 1_048_576,
                )
            )
            if (response.bytes.size > 1_048_576) throw YktException("服务器响应异常")
            return Response(response.status, response.text, response.header("Location"))
        } catch (e: YktException) { throw e }
        catch (e: PlatformIoException) { throw NetworkFailure(cause = e) }
    }
    suspend fun json(response: Response, feePayment: Boolean = false, preserveAuthenticationMessage: Boolean = false,
        rechargePayment: Boolean = false): JsonObject = withContext(Dispatchers.Default) {
        if (feePayment) PaymentErrors.redirectMessage(response)?.let {
            throw FeePaymentRejected(FeeRejectionReason.Other, it)
        }
        val body = runCatching { parseObject(response.body) }.getOrNull()
        if (response.status in listOf(401, 403) || body?.intOrDefault("code") in listOf(401, 403, 4011, 4030, 4037, 4038)) {
            val msg = (body?.scalarOrElement("msg") as? String)?.takeIf { it.isNotEmpty() }
            throw AuthenticationRequired(if (preserveAuthenticationMessage || feePayment || rechargePayment)
                msg ?: "登录已失效，请重新登录" else "登录已失效，请重新登录")
        }
        if (feePayment && response.status == 200 && body != null) {
            FeePaymentErrors.rejection(body)?.let { throw it }
        }
        val accepted = body != null && when {
            feePayment -> response.status == 200 && PaymentErrors.feeSucceeded(body)
            rechargePayment -> response.status == 200 && PaymentErrors.rechargeSucceeded(body)
            else -> response.status in 200..299 && body.intOrDefault("code") == 200 && body.scalarOrElement("success") != false
        }
        if (!accepted) {
            // Show the official business message without deciding payment outcome from its text.
            val hint = (body?.scalarOrElement("msg") as? String)?.takeIf { it.isNotEmpty() }
            throw YktException(hint ?: if (body == null) "服务器响应异常" else "Error")
        }
        body
    }
    suspend fun wechatLaunch(html: String, pending: PendingRecharge, feePayment: Boolean = false): WechatRechargeLaunch = withContext(Dispatchers.Default) {
        val action = RechargeProtocol.paymentFormAction(html, pending, feePayment)
        val response = exchange(action, null, emptyMap(), bridge = true)
        if (response.status != 200) throw YktException("微信支付跳转失败")
        RechargeProtocol.wechatUri(response.body, RechargeProtocol.query(action).getValue("prepay_id"))
    }
}
