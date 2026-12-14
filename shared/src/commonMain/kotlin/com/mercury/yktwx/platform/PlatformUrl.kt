package com.mercury.yktwx.platform

internal expect fun urlDecode(value: String): String

data class ParsedUrl(
    val raw: String,
    val scheme: String,
    val host: String,
    val port: Int,
    val path: String,
    val rawQuery: String?,
    val fragment: String?,
    val hasUserInfo: Boolean,
    val rawPath: String = path,
) {
    val isHttps: Boolean get() = scheme.equals("https", ignoreCase = true)

    fun queryParameters(): Map<String, String> = parseRawQuery(rawQuery)

    override fun toString(): String = raw

    companion object {
        fun parse(raw: String): ParsedUrl = platformParseUrl(raw)

        fun resolve(base: String, reference: String): ParsedUrl {
            return platformResolveUrl(base, reference)
        }

        fun buildUrl(base: String, query: Map<String, String>): String = platformBuildUrl(base, query)
    }
}

internal expect fun platformParseUrl(raw: String): ParsedUrl

private val hostLabel = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?")

internal fun uriHost(host: String): String {
    if (host.startsWith('[') && host.endsWith(']') && ':' in host) return host
    val labels = host.removeSuffix(".").split('.')
    if (!labels.all(hostLabel::matches)) return ""
    if (labels.size == 1 || labels.last().first() !in '0'..'9') return host
    return if (labels.size == 4 && !host.endsWith('.') && labels.all { it.toIntOrNull() in 0..255 }) host else ""
}

expect fun platformResolveUrl(base: String, reference: String): ParsedUrl

expect fun platformBuildUrl(base: String, query: Map<String, String>): String

internal fun encodeParameter(value: String, form: Boolean): String = buildString {
    val digits = "0123456789ABCDEF"
    for (byte in value.encodeToByteArray()) {
        val code = byte.toInt() and 255
        val character = code.toChar()
        when {
            character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9' || character in "-._*" -> append(character)
            character == ' ' && form -> append('+')
            else -> append('%').append(digits[code shr 4]).append(digits[code and 15])
        }
    }
}

internal fun encodeQueryParameters(query: Map<String, String>): String = query.entries.joinToString("&") { (name, value) ->
    "${encodeParameter(name, form = false)}=${encodeParameter(value, form = false)}"
}

fun parseRawQuery(rawQuery: String?): Map<String, String> {
    if (rawQuery.isNullOrEmpty()) return emptyMap()
    return rawQuery.split('&').filter { it.isNotEmpty() }.associate { entry ->
        val pair = entry.split('=', limit = 2)
        urlDecode(pair[0]) to urlDecode(pair.getOrElse(1) { "" })
    }
}
