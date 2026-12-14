package com.mercury.yktwx.platform

import io.ktor.http.decodeURLQueryComponent
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents

private val invalidEscape = Regex("%(?![0-9a-fA-F]{2})")

internal actual fun urlDecode(value: String): String = value.decodeURLQueryComponent(plusIsSpace = true)

private fun validatedComponents(raw: String): NSURLComponents {
    require(raw.none { it.isWhitespace() || it.isISOControl() || it in "\\<>\"{}|^`" })
    require(!invalidEscape.containsMatchIn(raw))
    return requireNotNull(NSURLComponents.componentsWithString(raw))
}

internal actual fun platformParseUrl(raw: String): ParsedUrl {
    val url = validatedComponents(raw)
    val port = url.port?.intValue?.also { require(it > 0) } ?: 0
    val beforeFragment = raw.substringBefore('#')
    val path = url.percentEncodedPath.orEmpty()
    return ParsedUrl(raw, url.scheme.orEmpty(), uriHost(url.percentEncodedHost.orEmpty()), port, path.decodeURLQueryComponent(plusIsSpace = false),
        beforeFragment.substringAfter('?', "").takeIf { '?' in beforeFragment },
        raw.substringAfter('#', "").takeIf { '#' in raw }, url.user != null || url.password != null, path)
}

actual fun platformResolveUrl(base: String, reference: String): ParsedUrl {
    val components = validatedComponents(reference)
    if (components.scheme != null) return ParsedUrl.parse(reference)
    val origin = requireNotNull(NSURL.URLWithString(base))
    val relative = if (reference.isEmpty() || reference.startsWith('?')) "./$reference" else reference
    val resolved = requireNotNull(NSURL.URLWithString(relative, relativeToURL = origin)?.absoluteString)
    return ParsedUrl.parse(resolved)
}

actual fun platformBuildUrl(base: String, query: Map<String, String>): String {
    if (query.isEmpty()) return base
    val prefix = base.substringBefore('#')
    val separator = if ('?' in prefix) "&" else "?"
    return prefix + separator + encodeQueryParameters(query) + base.removePrefix(prefix)
}
