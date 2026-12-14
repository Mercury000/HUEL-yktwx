package com.mercury.yktwx.platform

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse as KtorResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal suspend fun KtorResponse.readBodyWithOverflowByte(limit: Int): ByteArray =
    bodyAsChannel().readBuffer(limit.toLong() + 1).readByteArray()

internal class KtorTransport(
    internal val client: HttpClient,
    private val policy: HttpPolicy,
    private val deadlineMillis: Long = policy.deadlineMillis,
) : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = read(request) { response ->
        val headers = linkedMapOf<String, String>()
        val status = response.status.value
        val bytes = if (request.acceptBody(status, response.headers.getAll("Content-Type")?.lastOrNull())) {
            response.readBodyWithOverflowByte(request.maxResponseBytes)
        } else ByteArray(0)
        response.headers.forEach { key, values ->
            val value = values.lastOrNull() ?: return@forEach
            if (key.equals("Retry-After", ignoreCase = true)) {
                if (status == 503 && policy == HttpPolicy.Service) return@forEach
                if ((status == 408 || status == 503) && value.isNotEmpty() &&
                    value.all { it in '0'..'9' } && value.toIntOrNull() == null
                ) {
                    headers[key] = Int.MAX_VALUE.toString()
                    return@forEach
                }
            }
            headers[key] = value
        }
        HttpResponse(status, bytes, headers)
    }

    internal suspend fun <Result> read(
        request: HttpRequest,
        consume: suspend (KtorResponse) -> Result,
    ): Result {
        val parsed = ParsedUrl.parse(request.url)
        require(parsed.isHttps && parsed.host.isNotEmpty() && !parsed.hasUserInfo)
        currentCoroutineContext().ensureActive()
        val statement = client.prepareRequest(request.url) {
            method = HttpMethod.parse(request.method)
            headers["Cache-Control"] = "no-store"
            headers["Accept"] = "application/json"
            request.headers.forEach { (name, value) -> headers[name] = value }
            request.body?.let { body ->
                headers[HttpHeaders.ContentType] = body.contentType ?: "application/x-www-form-urlencoded"
                setBody(body.asContent())
            }
        }
        suspend fun perform(): Result = statement.execute { response ->
            if (policy == HttpPolicy.Service && response.status.value == 421) {
                throw PlatformIoException("Misdirected service request (HTTP 421)")
            }
            consume(response).also { currentCoroutineContext().ensureActive() }
        }
        try {
            return if (deadlineMillis > 0) withTimeout(deadlineMillis) { perform() } else perform()
        } catch (error: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (error !is TimeoutCancellationException) throw error
            throw PlatformIoException("timeout", error, PlatformIoFailure.Timeout)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            val timeout = error is ConnectTimeoutException || error is HttpRequestTimeoutException || platformHttpTimeout(error)
            val failure = if (timeout) PlatformIoFailure.Timeout else PlatformIoFailure.Network
            throw PlatformIoException(error.message, error, failure)
        }
    }
}

internal fun HttpClientConfig<*>.configureAppHttp() {
    followRedirects = false
    expectSuccess = false
}

private fun HttpBody.asContent(): ByteArrayContent = when (this) {
    is HttpBody.Bytes -> ByteArrayContent(content)
    is HttpBody.Text -> ByteArrayContent(content.encodeToByteArray())
    is HttpBody.Form -> {
        val text = fields.entries.joinToString("&") { (name, value) ->
            "${encodeParameter(name, form = true)}=${encodeParameter(value, form = true)}"
        }
        ByteArrayContent(text.encodeToByteArray())
    }
}
