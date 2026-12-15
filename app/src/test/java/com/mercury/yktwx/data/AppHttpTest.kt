package com.mercury.yktwx.data

import com.mercury.yktwx.platform.*
import io.ktor.client.statement.HttpResponse as KtorResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpProtocolVersion
import kotlinx.coroutines.*
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class AppHttpTest {
    private suspend fun <Result> OkHttpClient.readResponse(
        request: HttpRequest,
        consume: suspend (KtorResponse) -> Result,
    ): Result = asTransport(if (retryOnConnectionFailure) HttpPolicy.PublicRead else HttpPolicy.Service).read(request, consume)

    private fun <T> httpsServer(
        protocol: Protocol = Protocol.HTTP_1_1,
        reuseIdleConnections: Boolean = true,
        publicReads: Boolean = false,
        test: (MockWebServer, OkHttpClient) -> T,
    ): T {
        val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val builder = (if (publicReads) testHttpClients.publicRead else testHttpClients.service).newBuilder()
            .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
            .dispatcher(Dispatcher())
            .protocols(if (protocol == Protocol.HTTP_2) listOf(Protocol.HTTP_2, Protocol.HTTP_1_1) else listOf(protocol))
        if (reuseIdleConnections) builder.connectionPool(ConnectionPool())
        val client = builder.build()
        return MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory())
            server.protocols = client.protocols
            server.start()
            try { test(server, client) }
            finally { client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
        }
    }

    @Test fun serviceConnectionsAreNeverTakenFromAnIdlePool() = httpsServer(reuseIdleConnections = false) { server, client -> runBlocking {
        repeat(2) {
            server.enqueue(MockResponse.Builder().body("fresh").build())
            assertEquals("fresh", client.readResponse(HttpRequest(server.url("/operate").toString())) {
                it.bodyAsText()
            })
        }
        val connections = List(2) { server.takeRequest(2, TimeUnit.SECONDS)!!.connectionIndex }
        assertEquals(2, connections.distinct().size)
    } }

    @Test fun derivedClientsReuseTlsConnectionAndMultiplexHttp2() = httpsServer(Protocol.HTTP_2) { server, service -> runBlocking {
        val public = service.newBuilder().retryOnConnectionFailure(true).build()
        server.enqueue(MockResponse.Builder().body("first").build())
        assertEquals(HttpProtocolVersion.HTTP_2_0, service.readResponse(HttpRequest(server.url("/first").toString())) {
            it.bodyAsText(); it.version
        })
        repeat(2) { server.enqueue(MockResponse.Builder().body("next").build()) }
        listOf(service, public).map { client -> async {
            client.readResponse(HttpRequest(server.url("/next").toString())) { it.bodyAsText() }
        } }.awaitAll()
        val requests = List(3) { server.takeRequest(2, TimeUnit.SECONDS)!! }
        assertEquals(1, requests.map { it.connectionIndex }.distinct().size)
        assertEquals(listOf(0, 1, 2), requests.map { it.exchangeIndex }.sorted())
    } }

    @Test fun gzipIsTransparentAndSizeLimitsApplyAfterDecompression() = httpsServer { server, client -> runBlocking {
        fun compressed(text: String): Buffer {
            val output = ByteArrayOutputStream()
            GZIPOutputStream(output).use { it.write(text.toByteArray()) }
            return Buffer().write(output.toByteArray())
        }
        server.enqueue(MockResponse.Builder().body(compressed("响应数据")).addHeader("Content-Encoding", "gzip").build())
        val transport = client.asTransport(HttpPolicy.Service)
        val request = HttpRequest(server.url("/").toString())
        val result = transport.execute(request)
        assertNull(result.header("Content-Encoding"))
        assertEquals("响应数据", result.text)
        assertEquals("gzip", server.takeRequest(2, TimeUnit.SECONDS)!!.headers["Accept-Encoding"])
        server.enqueue(MockResponse.Builder().body(compressed("x".repeat(1_048_600))).addHeader("Content-Encoding", "gzip").build())
        assertEquals(1_048_577, transport.execute(request).bytes.size)
    } }

    @Test fun rejectedResponseHeadersSkipTheDelayedBody() = httpsServer(publicReads = true) { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().code(404).addHeader("Content-Type", "text/html")
            .body("ignored").bodyDelay(3, TimeUnit.SECONDS).build())
        val request = HttpRequest(server.url("/avatar").toString(), acceptBody = { status, type ->
            assertEquals(404, status)
            assertEquals("text/html", type)
            false
        })
        val result = withTimeout(2_000) { client.asTransport(HttpPolicy.PublicRead).execute(request) }
        assertEquals(404, result.status)
        assertTrue(result.bytes.isEmpty())
    } }

    @Test fun cancellationInterruptsBodyReadAndCancelsTheUnderlyingCall() = httpsServer { server, client -> runBlocking {
        val callCancelled = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
        val observedClient = client.newBuilder().eventListener(object : EventListener() {
            override fun canceled(call: Call) { callCancelled.complete(Unit) }
            override fun connectionReleased(call: Call, connection: Connection) { released.complete(Unit) }
        }).build()
        server.enqueue(MockResponse.Builder().body("blocked body").bodyDelay(3, TimeUnit.SECONDS).build())
        val reading = CompletableDeferred<Unit>()
        val job = launch {
            observedClient.readResponse(HttpRequest(server.url("/").toString())) {
                reading.complete(Unit)
                it.bodyAsText()
            }
        }
        withTimeout(2_000) { reading.await() }
        withTimeout(1_000) { job.cancelAndJoin() }
        withTimeout(2_000) {
            callCancelled.await()
            released.await()
        }
        assertTrue(job.isCancelled)
        assertEquals(0, client.dispatcher.runningCallsCount())
    } }

    @Test fun serviceGetAndPostAreNotReplayedAfterAnUncertainResponse() = httpsServer { server, client -> runBlocking {
        for (post in listOf(false, true)) {
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
            val request = HttpRequest(server.url("/operate").toString(), if (post) "POST" else "GET",
                body = if (post) HttpBody.Form(mapOf("amount" to "10")) else null)
            assertTrue(runCatching { client.readResponse(request) { it.bodyAsText() } }.exceptionOrNull() is PlatformIoException)
        }
        assertEquals(2, server.requestCount)
    } }

    private suspend fun withOccupiedDispatcher(
        server: MockWebServer,
        client: OkHttpClient,
        verify: suspend (OkHttpClient, Deferred<Call>) -> Unit,
    ) = coroutineScope {
        client.dispatcher.maxRequests = 1
        client.dispatcher.maxRequestsPerHost = 1
        val queued = CompletableDeferred<Call>()
        val observed = client.newBuilder().eventListener(object : EventListener() {
            override fun dispatcherQueueStart(call: Call, dispatcher: Dispatcher) { queued.complete(call) }
        }).build()
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
        val first = launch { client.asTransport(HttpPolicy.Service).execute(HttpRequest(server.url("/first").toString())) }
        try {
            val received = withContext(Dispatchers.IO) { server.takeRequest(2, TimeUnit.SECONDS) }
            assertEquals("/first", received?.url?.encodedPath)
            verify(observed, queued)
            assertTrue(withTimeout(1_000) { queued.await() }.isCanceled())
        } finally {
            withTimeout(1_000) { first.cancelAndJoin() }
        }
        withTimeout(2_000) { while (client.dispatcher.runningCallsCount() != 0) delay(10) }
        assertEquals(0, client.dispatcher.queuedCallsCount())
        assertEquals(1, server.requestCount)
    }

    @Test fun queuedCancellationNeverSendsTheWaitingRequest() = httpsServer { server, client -> runBlocking {
        withOccupiedDispatcher(server, client) { observed, queued ->
            val waiting = launch { observed.asTransport(HttpPolicy.Service).execute(HttpRequest(server.url("/waiting").toString())) }
            withTimeout(2_000) { queued.await() }
            withTimeout(1_000) { waiting.cancelAndJoin() }
            assertTrue(waiting.isCancelled)
        }
    } }

    @Test fun retryHintsCannotReplayAServiceGetOrPost() = httpsServer { server, client -> runBlocking {
        for (post in listOf(false, true)) {
            server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").body("unavailable").build())
            val request = HttpRequest(server.url("/operate").toString(), if (post) "POST" else "GET",
                body = if (post) HttpBody.Form(mapOf("amount" to "10")) else null)
            assertEquals(503, withTimeout(2_000) { client.readResponse(request) { it.status.value } })
        }
        server.enqueue(MockResponse.Builder().code(421).body("misdirected").build())
        assertTrue(withTimeout(2_000) {
            runCatching { client.readResponse(HttpRequest(server.url("/operate").toString())) { it.status.value } }.exceptionOrNull()
        } is PlatformIoException)
        assertEquals(3, server.requestCount)
    } }

    @Test fun callDeadlineInterruptsWaitingForResponseHeaders() = httpsServer { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().body("late").headersDelay(3, TimeUnit.SECONDS).build())
        val bounded = client.newBuilder().callTimeout(300, TimeUnit.MILLISECONDS).build()
        val failure = withTimeout(2_000) {
            runCatching { bounded.readResponse(HttpRequest(server.url("/").toString())) { it.bodyAsText() } }.exceptionOrNull()
        }
        assertTrue(failure is PlatformIoException && failure.failure == PlatformIoFailure.Timeout)
    } }

    @Test fun callDeadlineIncludesDispatcherQueueAndNeverSendsExpiredRequest() = httpsServer { server, client -> runBlocking {
        withOccupiedDispatcher(server, client) { observed, _ ->
            val bounded = observed.newBuilder().callTimeout(300, TimeUnit.MILLISECONDS).build().asTransport(HttpPolicy.Service)
            val failure = withTimeout(1_500) {
                runCatching { bounded.execute(HttpRequest(server.url("/expired").toString())) }.exceptionOrNull()
            }
            assertTrue("Queue deadline must be a transport failure, got $failure", failure is PlatformIoException && failure.failure == PlatformIoFailure.Timeout)
        }
    } }

    @Test fun connectTimeoutRemainsDistinctFromConnectionRefusal() = runBlocking {
        for ((exception, expected) in listOf(
            java.net.SocketTimeoutException("connect timed out") to PlatformIoFailure.Timeout,
            java.net.ConnectException("Connection refused") to PlatformIoFailure.Network,
        )) {
            val transport = fixtureHttp { throw exception }
            val failure = runCatching { transport.execute(HttpRequest("https://example.org/")) }.exceptionOrNull()
            assertEquals(expected, (failure as PlatformIoException).failure)
        }
    }

    @Test fun serviceFormPreservesAndroidEncodingAndContentType() = httpsServer { server, client -> runBlocking {
        val fields = linkedMapOf("a b+c" to "充值 ~*+/%", "chars" to (32..126).map(Int::toChar).joinToString(""), "empty" to "")
        val form = FormBody.Builder(Charsets.UTF_8).apply { fields.forEach { (key, value) -> add(key, value) } }.build()
        val expected = Buffer().also { form.writeTo(it) }.readUtf8()
        val transport = client.asTransport(HttpPolicy.Service)
        for (type in listOf(null, "application/x-www-form-urlencoded;charset=UTF-8")) {
            server.enqueue(MockResponse.Builder().body("ok").build())
            transport.execute(HttpRequest(server.url("/form").toString(), "POST", body = HttpBody.Form(fields, type)))
            val received = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals(type ?: form.contentType().toString(), received.headers["Content-Type"])
            assertEquals(expected, received.body?.utf8())
        }
    } }

    @Test fun largeRetryAfterCannotBreakServiceResponseHandling() = httpsServer { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "2147483648").body("unavailable").build())
        val result = client.readResponse(HttpRequest(server.url("/operate").toString())) { it.status.value to it.bodyAsText() }
        assertEquals(503 to "unavailable", result)
        assertEquals(1, server.requestCount)
    } }

    @Test fun largePublicRetryDelaysAreReturnedWithoutReplayOrParserFailure() = httpsServer(publicReads = true) { server, client -> runBlocking {
        for (status in listOf(408, 503)) {
            server.enqueue(MockResponse.Builder().code(status).addHeader("Retry-After", "2147483648").body("wait").build())
            assertEquals(status to "wait", client.readResponse(HttpRequest(server.url("/public").toString())) {
                it.status.value to it.bodyAsText()
            })
        }
        assertEquals(2, server.requestCount)
    } }

    @Test fun publicReadsStillRecoverFromAnImmediateRetryHint() = httpsServer(publicReads = true) { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").body("wait").build())
        server.enqueue(MockResponse.Builder().body("recovered").build())
        assertEquals("recovered", client.readResponse(HttpRequest(server.url("/public").toString())) { it.bodyAsText() })
        assertEquals(2, server.requestCount)
    } }

    @Test fun zeroCallDeadlineAllowsStreamingAndNullableResults() = httpsServer { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().body("body").bodyDelay(300, TimeUnit.MILLISECONDS).build())
        val streaming = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build()
        assertNull(withTimeout(2_000) {
            streaming.readResponse(HttpRequest(server.url("/download").toString())) { it.bodyAsText(); null }
        })
    } }

    @Test fun redirectsAreReturnedAndCookiesDoNotEnterLaterRequests() = httpsServer { server, client -> runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://another.example.com/")
            .addHeader("Set-Cookie", "session=private; Path=/").body("").build())
        assertEquals(302, client.readResponse(HttpRequest(server.url("/").toString(), headers = mapOf("synjones-auth" to "bearer fixture"))) { it.status.value })
        server.enqueue(MockResponse.Builder().body("ok").build())
        client.readResponse(HttpRequest(server.url("/public").toString())) { it.bodyAsText() }
        server.takeRequest(2, TimeUnit.SECONDS)
        val public = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertNull(public.headers["Cookie"])
        assertNull(public.headers["synjones-auth"])
        assertEquals(2, server.requestCount)
    } }

    @Test fun nativeHostAdapterMatchesJavaUriWhenFoundationAcceptsExtraLabels() {
        val hosts = listOf("", "a..b", "a-b.cc", "a-", "b.-c", "_b", "b_c.dot", "a.1", "host.1a", "1.23",
            "127.0.0.1", "255.1.1.256", "foo.", "127.0.0.1.", "123", "123.", "例子.中国", "[::1]", "a..", "a.b.", "user%2Ecom")
        for (host in hosts) {
            assertEquals(host, java.net.URI("https://$host/").host.orEmpty(), com.mercury.yktwx.platform.uriHost(host))
        }
    }

    @Test fun sharedQueryEncodingMatchesOkHttpForReservedCharactersAndChinese() {
        val values = linkedMapOf("a b+c" to "充值 ~*+/%", "name" to (32..126).map(Int::toChar).joinToString(""), "empty" to "")
        val expected = "https://example.org/".toHttpUrl().newBuilder()
        values.forEach { (key, value) -> expected.addQueryParameter(key, value) }
        assertEquals(expected.build().encodedQuery, encodeQueryParameters(values))
    }

    @Test fun queryDecodingPreservesEscapedPlusAndRejectsMalformedEscapes() {
        assertEquals(mapOf("账单" to "a b+c%", "empty" to ""), parseRawQuery("%E8%B4%A6%E5%8D%95=a+b%2Bc%25&empty"))
        for (query in listOf("name=%", "name=%2", "name=%XZ")) {
            assertThrows(IllegalArgumentException::class.java) { parseRawQuery(query) }
        }
    }

    @Test fun updateStatusRetainsItsIoTypeAndCodeAfterClosingTheResponse() = runBlocking {
        var closed = false
        val http = fixtureUpdateHttp { url -> object : HttpFixture(url) {
            override fun statusCode() = 404
            override fun close() { closed = true }
        } }
        val failure = runCatching { http.json("https://example.org/latest") }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(404, (failure as UpdateHttpFailure).status)
        assertTrue(closed)
    }

    @Test fun updateRedirectsValidateEveryHopAndCloseEveryResponse() = runBlocking {
        val calls = mutableListOf<HttpFixture>()
        val closed = mutableListOf<String>()
        val http = fixtureUpdateHttp { url -> object : HttpFixture(url) {
            override fun statusCode() = if (url.path == "/latest") 302 else 200
            override fun header(name: String?) = if (name == "Location") "https://cdn.example.com/manifest" else null
            override fun bodyStream() = "{}".byteInputStream()
            override fun close() { closed += url.toString() }
        }.also(calls::add) }
        assertEquals("{}", http.json("https://authority.example.com/latest"))
        assertEquals(listOf("authority.example.com", "cdn.example.com"), calls.map { it.url.host })
        assertEquals(calls.map { it.url.toString() }, closed)
        calls.forEach {
            assertNull(it.request.header("synjones-auth")); assertNull(it.request.header("Authorization"))
        }
        for (location in listOf("http://example.com/manifest", "https://user@example.com/manifest", "https://example.com:8443/manifest")) {
            var closed = false
            var count = 0
            val invalid = fixtureUpdateHttp { url -> count++; object : HttpFixture(url) {
                override fun statusCode() = 302
                override fun header(name: String?) = location
                override fun close() { closed = true }
            } }
            assertTrue(runCatching { invalid.json("https://authority.example.com/latest") }.isFailure)
            assertEquals(1, count); assertTrue(closed)
        }
    }
}
