package com.mercury.yktwx.platform

enum class PlatformIoFailure { Network, Timeout }

class PlatformIoException(
    message: String? = null,
    cause: Throwable? = null,
    val failure: PlatformIoFailure = PlatformIoFailure.Network,
) : Exception(message, cause)

sealed interface HttpBody {
    val contentType: String?
    data class Form(val fields: Map<String, String>, override val contentType: String? = null) : HttpBody
    data class Text(val content: String, override val contentType: String) : HttpBody
    data class Bytes(val content: ByteArray, override val contentType: String) : HttpBody
}

data class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: HttpBody? = null,
    val maxResponseBytes: Int = 1_048_576,
    val acceptBody: (status: Int, contentType: String?) -> Boolean = { _, _ -> true },
)

class HttpResponse(
    val status: Int,
    val bytes: ByteArray,
    val headers: Map<String, String> = emptyMap(),
) {
    val text: String get() = bytes.decodeToString()

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

fun interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}

internal enum class HttpPolicy(val idleSeconds: Int, val deadlineMillis: Long) {
    Service(15, 30_000), PublicRead(15, 30_000), Update(10, 0),
}

internal class AppHttpClients(
    val service: KtorTransport,
    val publicRead: KtorTransport,
    val update: KtorTransport,
)

internal expect fun createAppHttpClients(): AppHttpClients
internal expect fun platformHttpTimeout(error: Throwable): Boolean
internal expect fun platformIsSocketTimeout(error: Throwable): Boolean
internal expect fun socketTimeout(message: String): okio.IOException
