package com.tvcaster.app.util

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class SearchEngine(val label: String, val searchUrlTemplate: String) {
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s")
}

object UrlUtils {
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val hostLikeRegex = Regex(
        "^(localhost|[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+|\\d{1,3}(\\.\\d{1,3}){3})(:\\d{1,5})?([/?#].*)?$"
    )
    private val volatileQueryParams = setOf(
        "_", "auth", "cb", "cachebuster", "exp", "expire", "expires",
        "hdnts", "nonce", "rand", "rn", "sig", "signature", "t", "timestamp", "token", "ts"
    )

    fun normalizeAddressInput(
        rawInput: String,
        searchEngine: SearchEngine = SearchEngine.GOOGLE
    ): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.equals("about:blank", ignoreCase = true)) return ""

        if (schemeRegex.matches(trimmed)) {
            return trimmed
        }

        val hasWhitespace = trimmed.any { it.isWhitespace() }
        if (!hasWhitespace && hostLikeRegex.matches(trimmed)) {
            val scheme = if (isLocalHostOrIp(trimmed)) "http://" else "https://"
            return scheme + trimmed
        }

        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return searchEngine.searchUrlTemplate.replace("%s", encoded)
    }

    private fun isLocalHostOrIp(addressWithoutScheme: String): Boolean {
        val hostPart = addressWithoutScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore(':')
            .lowercase(Locale.ROOT)
        return hostPart == "localhost" ||
            hostPart.startsWith("127.") ||
            hostPart.startsWith("10.") ||
            hostPart.startsWith("192.168.") ||
            is172PrivateIp(hostPart)
    }

    private fun is172PrivateIp(host: String): Boolean {
        if (!host.startsWith("172.")) return false
        val secondOctet = host.removePrefix("172.").substringBefore('.').toIntOrNull() ?: return false
        return secondOctet in 16..31
    }

    fun extractHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val parsed = parseUriSafe(url)
        val rawHost = parsed?.host?.takeIf { it.isNotBlank() }
            ?: url.substringAfter("://", url)
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
        return rawHost.trim().trimEnd('.').lowercase(Locale.ROOT)
    }

    fun isHttps(url: String?): Boolean {
        return url?.trim()?.startsWith("https://", ignoreCase = true) == true
    }

    fun extractPath(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val parsed = parseUriSafe(url)
        if (parsed?.rawPath != null) return parsed.rawPath
        return url.substringAfter("://", url)
            .substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
            .let { if (it.isEmpty()) "" else "/$it" }
    }

    fun extractFileName(url: String?): String? {
        val path = extractPath(url).trimEnd('/')
        if (path.isEmpty()) return null
        val candidate = path.substringAfterLast('/')
        return candidate.takeIf { it.isNotBlank() && it.contains('.') }
    }

    fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val trimmed = relativeOrAbsolute.trim()
        if (trimmed.isEmpty()) return baseUrl
        if (schemeRegex.matches(trimmed)) return trimmed
        if (trimmed.startsWith("//")) {
            val baseScheme = baseUrl.substringBefore("://", "https").ifBlank { "https" }
            return "$baseScheme:$trimmed"
        }
        return runCatching {
            URI(baseUrl).resolve(trimmed).toString()
        }.getOrElse { trimmed }
    }

    /**
     * Produces a normalized dedup key so CDN URLs that only differ in volatile expiry/token
     * query parameters collapse to one entry while distinct media IDs stay separate.
     */
    fun canonicalKeyForDedup(url: String): String {
        val trimmed = url.trim()
        val parsed = parseUriSafe(trimmed) ?: return trimmed
        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: ""
        val host = parsed.host?.lowercase(Locale.ROOT) ?: ""
        val port = if (parsed.port != -1) ":${parsed.port}" else ""
        val path = parsed.rawPath ?: ""
        val rawQuery = parsed.rawQuery.orEmpty()
        if (rawQuery.isEmpty()) {
            return "$scheme://$host$port$path"
        }
        val stableParams = rawQuery.split('&')
            .filter { it.isNotBlank() }
            .filterNot { param ->
                val key = param.substringBefore('=').lowercase(Locale.ROOT)
                key in volatileQueryParams
            }
            .sorted()
        val querySuffix = if (stableParams.isEmpty()) "" else "?" + stableParams.joinToString("&")
        return "$scheme://$host$port$path$querySuffix"
    }

    fun isSameOrSubdomain(candidateHost: String, parentHost: String): Boolean {
        val candidate = candidateHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        val parent = parentHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (candidate.isEmpty() || parent.isEmpty()) return false
        return candidate == parent || candidate.endsWith(".$parent")
    }

    private fun parseUriSafe(raw: String): URI? {
        return runCatching { URI(raw) }.getOrNull()
            ?: runCatching { URI(raw.replace(" ", "%20")) }.getOrNull()
    }
}
