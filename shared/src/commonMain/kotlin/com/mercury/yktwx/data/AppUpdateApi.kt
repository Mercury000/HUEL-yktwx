package com.mercury.yktwx.data

import com.mercury.yktwx.platform.HttpRequest
import com.mercury.yktwx.platform.KtorTransport
import com.mercury.yktwx.platform.currentInstant
import com.mercury.yktwx.platform.currentTimeMillis
import com.mercury.yktwx.platform.monotonicMillis
import com.mercury.yktwx.platform.platformLog
import com.mercury.yktwx.platform.readBodyWithOverflowByte
import com.mercury.yktwx.platform.socketTimeout
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

internal class UpdateHttp(
    private val transport: KtorTransport,
    private val metadataTimeoutMillis: Long = DEFAULT_METADATA_TIMEOUT_MILLIS,
) {
    suspend fun <Result> read(url: String, consume: suspend (HttpResponse) -> Result): Result {
        var target = httpsAddress(url).raw
        repeat(6) { redirect ->
            val request = HttpRequest(
                url = target,
                headers = mapOf(
                    "Cache-Control" to "no-cache, no-store",
                    "Pragma" to "no-cache",
                    "User-Agent" to "CaiXiaoTong-AppUpdate/1",
                    "Accept" to "application/vnd.github.raw+json, application/json, */*",
                ),
            )
            var next: String? = null
            var failure: UpdateHttpFailure? = null
            val result = transport.read(request) { response ->
                val status = response.status.value
                if (status in listOf(301, 302, 303, 307, 308)) {
                    require(redirect < 5) { "更新地址重定向过多" }
                    next = resolveHttps(target, response.headers.getAll("Location")?.lastOrNull() ?: error("更新地址无效"))
                    null
                } else if (status !in 200..299) {
                    failure = UpdateHttpFailure(status)
                    null
                } else consume(response)
            }
            failure?.let { throw it }
            @Suppress("UNCHECKED_CAST")
            target = next ?: return result as Result
        }
        error("更新地址无效")
    }

    suspend fun json(url: String): String = withTimeoutOrNull(metadataTimeoutMillis) {
        read(url) { response ->
            val bytes = response.readBodyWithOverflowByte(1_048_576)
            require(bytes.size <= 1_048_576) { "更新信息过大" }
            val text = bytes.decodeToString()
            val value = parseObject(text)
            if (value.stringOrDefault("encoding") == "base64") {
                com.mercury.yktwx.platform.base64MimeDecode(value.stringValue("content")).decodeToString()
            } else text
        }
    } ?: throw socketTimeout("更新来源响应超时")

    companion object {
        const val DEFAULT_METADATA_TIMEOUT_MILLIS = 10_000L
    }
}

internal class AppUpdateApi(
    private val http: UpdateHttp,
    private val verifier: UpdateManifestVerifier,
    private val sourceTimeoutMillis: Long = DEFAULT_SOURCE_TIMEOUT_MILLIS,
    private val now: () -> Instant = ::currentInstant,
) : UpdateCheckClient {
    override fun verifyCached(body: String, channel: String): Pair<UpdateRelease, String> =
        verifier.manifest(body, channel)

    private data class Candidate(val release: UpdateRelease, val digest: String, val authority: Boolean)

    private data class ChannelOutcome(
        val channel: String,
        val release: UpdateRelease? = null,
        val notPublished: Boolean = false,
        val serviceUnavailable: Boolean = false,
    ) {
        val unavailable: Boolean get() = release == null && !notPublished
    }

    private data class SourceResult(
        val index: Int,
        val candidate: Candidate? = null,
        val authorityMissing: Boolean = false,
        val officialRawMissing: Boolean = false,
        val serviceUnavailable: Boolean = false,
        val invalid: UpdateMetadataRejected? = null,
    )

    override suspend fun check(request: UpdateRequest, store: UpdateCheckStore): UpdateCheckResult {
        val started = monotonicMillis()
        platformLog("AppUpdate", "check channel=${request.channel} started")
        val result = withTimeoutOrNull(sourceTimeoutMillis + 1_000) {
            store.repository.awaitReady()
            checkChannels(request, store)
        } ?: throw socketTimeout("更新检查超时")
        platformLog(
            "AppUpdate",
            "check channel=${request.channel} elapsedMs=${monotonicMillis() - started} " +
                "result=${result.reason} resolved=${result.resolvedChannels.orEmpty().sorted().joinToString(",")}",
        )
        return result
    }

    private suspend fun checkChannels(
        request: UpdateRequest,
        store: UpdateCheckStore,
    ): UpdateCheckResult = coroutineScope {
        val channels = if (request.channel == "beta") listOf("beta", "stable") else listOf("stable")
        val responses = Channel<ChannelOutcome>(Channel.UNLIMITED)
        val jobs = channels.map { channel ->
            launch {
                val outcome = try {
                    ChannelOutcome(channel, resolve(channel, store, request))
                } catch (error: UpdateSourceUnavailable) {
                    ChannelOutcome(
                        channel,
                        notPublished = error.notPublished,
                        serviceUnavailable = error is UpdateServiceUnavailable,
                    )
                }
                responses.send(outcome)
            }
        }
        val completed = mutableListOf<ChannelOutcome>()
        try {
            withTimeoutOrNull(sourceTimeoutMillis + CONVERGENCE_WINDOW_MILLIS) {
                while (completed.size < channels.size) {
                    completed += responses.receive()
                    if (completed.any { it.release != null }) break
                }
            }
            if (completed.size < channels.size && completed.any { it.release != null }) {
                withTimeoutOrNull(CONVERGENCE_WINDOW_MILLIS) {
                    while (completed.size < channels.size) completed += responses.receive()
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
        }
        val outcomes = channels.map { channel ->
            completed.firstOrNull { it.channel == channel } ?: ChannelOutcome(channel)
        }
        val unavailableChannels = outcomes.filter { it.unavailable }.map { it.channel }.toSet()
        val resolvedChannels = channels.toSet() - unavailableChannels
        val releases = outcomes.mapNotNull { it.release }
        if (releases.isEmpty()) {
            if (outcomes.all { it.notPublished }) {
                return@coroutineScope UpdateCheckResult(
                    UpdateCheckReason.NoPublishedRelease,
                    resolvedChannels = resolvedChannels,
                )
            }
            if (outcomes.any { it.serviceUnavailable }) throw UpdateServiceUnavailable()
            throw UpdateSourceUnavailable()
        }
        require(releases.all { it.packageName == request.packageName }) {
            "更新包名不匹配"
        }
        val compatible = releases.filter { it.minSdk <= request.sdkInt }
        val boundary = maxOf(releases.maxOf { it.maxForcedVersionCode }, store.forcedBoundary())
        val best = compatible.maxByOrNull { it.versionCode }?.let {
            it.copy(maxForcedVersionCode = boundary.coerceAtMost(it.versionCode - 1))
        }
        val availableChannels = compatible.filter { it.versionCode > request.versionCode }.map { it.channel }.toSet()
        if (unavailableChannels.isNotEmpty()) {
            val known = store.cachedRelease()
            if (
                best == null || best.versionCode <= request.versionCode ||
                (known != null && known.channel in unavailableChannels && known.versionCode > best.versionCode)
            ) {
                return@coroutineScope UpdateCheckResult(
                    UpdateCheckReason.PartiallyChecked,
                    known,
                    availableChannels,
                    resolvedChannels,
                )
            }
        }
        if (request.versionCode <= boundary &&
            (best == null || best.versionCode <= request.versionCode)
        ) {
            error("强制更新暂时没有兼容的安装包")
        }
        when {
            best == null -> UpdateCheckResult(UpdateCheckReason.NoCompatibleRelease)
            best.versionCode <= request.versionCode -> UpdateCheckResult(UpdateCheckReason.CurrentOrNewer)
            else -> UpdateCheckResult(UpdateCheckReason.UpdateAvailable, best)
        }.copy(availableChannels = availableChannels, resolvedChannels = resolvedChannels)
    }

    private suspend fun resolve(
        channel: String,
        store: UpdateCheckStore,
        request: UpdateRequest,
    ): UpdateRelease = coroutineScope {
        val responses = Channel<SourceResult>(Channel.UNLIMITED)
        val sourceList = sources(channel, "latest.json")
        val jobs = sourceList.mapIndexed { index, source ->
            launch {
                var pointerReceived = false
                var stage = "pointer"
                var stageStarted = monotonicMillis()
                fun report(error: Exception) = sourceFailure(
                    channel,
                    source,
                    stage,
                    monotonicMillis() - stageStarted,
                    error,
                )
                val result = try {
                    val pointerBody = http.json(cacheBust(source))
                    sourceSuccess(channel, source, stage, stageStarted)
                    pointerReceived = true
                    val (pointer, _) = verifier.payload(pointerBody)
                    require(pointer.strictLongValue("schemaVersion") == 1L && pointer.stringValue("channel") == channel)
                    val pointerRevision = pointer.strictLongValue("policyRevision")
                    if (Instant.parse(pointer.stringValue("expiresAt")) <= now()) {
                        throw UpdateMetadataRejected(UpdateMetadataRejection.Stale, "更新指针已过期")
                    }
                    val path = pointer.stringValue("manifestPath")
                    require(path.matches(Regex("manifests/[1-9][0-9]*-[a-f0-9]{64}\\.json")))
                    stage = "manifest"
                    stageStarted = monotonicMillis()
                    val body = http.json(sources(channel, path)[index])
                    sourceSuccess(channel, source, stage, stageStarted)
                    require(com.mercury.yktwx.platform.sha256Hex(body) == pointer.stringValue("manifestSha256"))
                    val (release, digest) = verifier.manifest(body, channel)
                    require(release.packageName == request.packageName) { "更新包名不匹配" }
                    require(release.policyRevision == pointerRevision)
                    if (release.expiresAt!! <= now()) {
                        throw UpdateMetadataRejected(UpdateMetadataRejection.Stale, "更新清单已过期")
                    }
                    SourceResult(index, Candidate(release, digest, index == 0))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: UpdateHttpFailure) {
                    report(error)
                    SourceResult(
                        index = index,
                        authorityMissing = index == 0 && !pointerReceived && error.status == 404,
                        officialRawMissing = index == 1 && !pointerReceived && error.status == 404,
                        serviceUnavailable = error.status != 404,
                    )
                } catch (error: com.mercury.yktwx.platform.PlatformIoException) {
                    report(error)
                    SourceResult(index)
                } catch (error: okio.IOException) {
                    report(error)
                    SourceResult(index)
                } catch (error: Exception) {
                    val rejected = error as? UpdateMetadataRejected ?: UpdateMetadataRejected(
                        UpdateMetadataRejection.Invalid,
                        "更新清单未通过校验",
                        error,
                    )
                    report(rejected)
                    SourceResult(index, invalid = rejected)
                }
                responses.send(result)
            }
        }
        val candidates = mutableListOf<Candidate>()
        var invalid: UpdateMetadataRejected? = null
        var authorityMissing = false
        var officialRawMissing = false
        var serviceUnavailable = false
        var received = 0
        suspend fun receiveResponse() {
            val response = responses.receive()
            response.candidate?.let { candidates += it }
            response.invalid?.let { if (invalid == null) invalid = it }
            authorityMissing = authorityMissing || response.authorityMissing
            officialRawMissing = officialRawMissing || response.officialRawMissing
            serviceUnavailable = serviceUnavailable || response.serviceUnavailable
            received++
        }
        try {
            withTimeoutOrNull(sourceTimeoutMillis) {
                while (received < jobs.size) {
                    receiveResponse()
                    if (candidates.isNotEmpty() || authorityMissing || officialRawMissing) break
                }
            }
            if (received < jobs.size && (candidates.isNotEmpty() || authorityMissing || officialRawMissing)) {
                withTimeoutOrNull(CONVERGENCE_WINDOW_MILLIS) {
                    while (received < jobs.size) receiveResponse()
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
        }
        if (authorityMissing || (officialRawMissing && candidates.none { it.authority })) {
            throw UpdateSourceUnavailable(notPublished = true)
        }
        if (candidates.isEmpty()) {
            invalid?.let { throw it }
            if (serviceUnavailable) throw UpdateServiceUnavailable()
            throw UpdateSourceUnavailable(authorityMissing)
        }
        val conflicts = candidates.groupBy { it.release.policyRevision }
            .filterValues { group -> group.map { it.digest }.distinct().size > 1 }
            .keys
        val chosen = candidates.firstOrNull { it.authority }
            ?: candidates.filter { it.release.policyRevision !in conflicts }
                .maxByOrNull { it.release.policyRevision }
            ?: throw UpdateMetadataRejected(UpdateMetadataRejection.Conflict, "更新清单存在冲突")
        if (chosen.release.policyRevision in conflicts) {
            throw UpdateMetadataRejected(UpdateMetadataRejection.Conflict, "更新清单存在冲突")
        }
        store.acceptPolicy(channel, chosen.release, chosen.digest)
        chosen.release
    }

    private fun sourceSuccess(channel: String, source: String, stage: String, started: Long) {
        platformLog(
            "AppUpdate",
            "channel=$channel source=${httpsAddress(source).host} stage=$stage " +
                "elapsedMs=${monotonicMillis() - started} http=200",
        )
    }

    private fun sourceFailure(
        channel: String,
        source: String,
        stage: String,
        elapsedMillis: Long,
        error: Exception,
    ) {
        val detail = when (error) {
            is UpdateHttpFailure -> "http=${error.status}"
            is UpdateMetadataRejected -> "rejected=${error.reason}"
            else -> "error=${error::class.simpleName}"
        }
        platformLog(
            "AppUpdate",
            "channel=$channel source=${httpsAddress(source).host} stage=$stage " +
                "elapsedMs=$elapsedMillis $detail",
        )
    }

    companion object {
        const val CONVERGENCE_WINDOW_MILLIS = 300L
        const val DEFAULT_SOURCE_TIMEOUT_MILLIS = 2 * UpdateHttp.DEFAULT_METADATA_TIMEOUT_MILLIS + 1_000L
        const val REPOSITORY = "Mercury000/HUEL-yktwx"

        fun sources(channel: String, path: String): List<String> {
            val file = "updates/$channel/$path"
            return listOf(
                "https://api.github.com/repos/$REPOSITORY/contents/$file?ref=main",
                "https://raw.githubusercontent.com/$REPOSITORY/main/$file",
                "https://cdn.jsdelivr.net/gh/$REPOSITORY@main/$file",
                "https://fastly.jsdelivr.net/gh/$REPOSITORY@main/$file",
                "https://gcore.jsdelivr.net/gh/$REPOSITORY@main/$file",
                "https://testingcf.jsdelivr.net/gh/$REPOSITORY@main/$file",
                "https://cdn.statically.io/gh/$REPOSITORY/main/$file",
            )
        }

        fun cacheBust(url: String): String =
            url + (if ('?' in url) "&" else "?") + "t=${currentTimeMillis()}"
    }
}
