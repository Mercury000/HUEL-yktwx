package com.mercury.yktwx.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

internal class AndroidHttpEngines {
    private val noServiceReplay = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        when {
            response.code == 421 -> {
                response.close()
                throw IOException("Misdirected service request (HTTP 421)")
            }
            response.code == 503 -> response.newBuilder().removeHeader("Retry-After").build()
            else -> response
        }
    }

    private val boundedPublicRetryDelay = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val delay = response.header("Retry-After")
        if (response.code in setOf(408, 503) && !delay.isNullOrEmpty() &&
            delay.all { it in '0'..'9' } && delay.toIntOrNull() == null
        ) {
            response.newBuilder().header("Retry-After", Int.MAX_VALUE.toString()).build()
        } else {
            response
        }
    }

    private val disposableServicePool = ConnectionPool(0, 1, TimeUnit.SECONDS)
    private val reusableReadPool = ConnectionPool()

    val service: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectionPool(disposableServicePool)
        .addNetworkInterceptor(noServiceReplay)
        .connectTimeout(HttpPolicy.Service.idleSeconds.toLong(), TimeUnit.SECONDS)
        .readTimeout(HttpPolicy.Service.idleSeconds.toLong(), TimeUnit.SECONDS)
        .writeTimeout(HttpPolicy.Service.idleSeconds.toLong(), TimeUnit.SECONDS)
        .callTimeout(HttpPolicy.Service.deadlineMillis, TimeUnit.MILLISECONDS)
        .build()

    val publicRead: OkHttpClient = service.newBuilder()
        .apply { networkInterceptors().remove(noServiceReplay) }
        .addNetworkInterceptor(boundedPublicRetryDelay)
        .connectionPool(reusableReadPool)
        .retryOnConnectionFailure(true)
        .build()

    val update: OkHttpClient = publicRead.newBuilder()
        .connectTimeout(HttpPolicy.Update.idleSeconds.toLong(), TimeUnit.SECONDS)
        .readTimeout(HttpPolicy.Update.idleSeconds.toLong(), TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()
}

internal fun OkHttpClient.asTransport(policy: HttpPolicy): KtorTransport {
    val delegate = this
    val client = HttpClient(OkHttp) {
        configureAppHttp()
        engine {
            preconfigured = delegate
            config {
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(delegate.retryOnConnectionFailure)
            }
        }
    }
    return KtorTransport(client, policy, callTimeoutMillis.toLong())
}

internal actual fun platformHttpTimeout(error: Throwable) = error is InterruptedIOException
internal actual fun platformIsSocketTimeout(error: Throwable) = error is java.net.SocketTimeoutException
internal actual fun socketTimeout(message: String): IOException = java.net.SocketTimeoutException(message)

internal actual fun createAppHttpClients(): AppHttpClients {
    val engines = AndroidHttpEngines()
    return AppHttpClients(
        engines.service.asTransport(HttpPolicy.Service),
        engines.publicRead.asTransport(HttpPolicy.PublicRead),
        engines.update.asTransport(HttpPolicy.Update),
    )
}
