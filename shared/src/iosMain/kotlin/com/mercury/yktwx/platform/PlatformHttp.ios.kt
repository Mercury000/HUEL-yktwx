package com.mercury.yktwx.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLErrorTimedOut

private fun createTransport(policy: HttpPolicy): KtorTransport {
    val client = HttpClient(Darwin) {
        configureAppHttp()
        engine {
            configureRequest {
                setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
                setTimeoutInterval(policy.idleSeconds.toDouble())
            }
            configureSession {
                setHTTPShouldSetCookies(false)
                setHTTPCookieStorage(null)
                setURLCache(null)
                setTimeoutIntervalForRequest(policy.idleSeconds.toDouble())
                if (policy.deadlineMillis > 0) setTimeoutIntervalForResource(policy.deadlineMillis / 1000.0)
            }
        }
    }
    return KtorTransport(client, policy)
}

internal actual fun platformHttpTimeout(error: Throwable): Boolean =
    error is DarwinHttpRequestException && error.origin.code == NSURLErrorTimedOut.toLong()

private class SocketTimeout(message: String) : okio.IOException(message)

internal actual fun platformIsSocketTimeout(error: Throwable): Boolean = error is SocketTimeout || platformHttpTimeout(error)
internal actual fun socketTimeout(message: String): okio.IOException = SocketTimeout(message)

internal actual fun createAppHttpClients() = AppHttpClients(
    createTransport(HttpPolicy.Service),
    createTransport(HttpPolicy.PublicRead),
    createTransport(HttpPolicy.Update),
)
