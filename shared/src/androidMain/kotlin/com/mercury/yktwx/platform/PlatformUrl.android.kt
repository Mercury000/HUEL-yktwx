package com.mercury.yktwx.platform

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URI
import java.net.URLDecoder

internal actual fun urlDecode(value: String): String = URLDecoder.decode(value, "UTF-8")

internal actual fun platformParseUrl(raw: String): ParsedUrl = URI(raw).let { uri ->
    require(uri.port != 0)
    ParsedUrl(raw, uri.scheme.orEmpty(), uri.host.orEmpty(), uri.port.takeUnless { it == -1 } ?: 0,
        uri.path.orEmpty(), uri.rawQuery, uri.rawFragment, uri.rawUserInfo != null, uri.rawPath.orEmpty())
}

actual fun platformResolveUrl(base: String, reference: String): ParsedUrl {
    return ParsedUrl.parse(URI(base).resolve(reference).toString())
}

actual fun platformBuildUrl(base: String, query: Map<String, String>): String {
    if (query.isEmpty()) return base
    val builder = base.toHttpUrl().newBuilder()
    query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
    return builder.build().toString()
}
