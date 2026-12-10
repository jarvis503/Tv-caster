package com.tvcaster.app.block

import android.content.Context
import android.webkit.WebResourceResponse
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class HostBlocker(
    initialAssetHosts: Set<String> = emptySet(),
    initialUserHosts: Set<String> = emptySet()
) {
    private val assetHosts = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(initialAssetHosts.mapNotNull(::normalizeHost))
    }
    private val userHosts = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(initialUserHosts.mapNotNull(::normalizeHost))
    }

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var lastBlockedHost: String? = null
        private set

    @Volatile
    var lastThirdPartyHost: String? = null
        private set

    fun loadFromAssets(context: Context, assetFileName: String = "blocklist_hosts.txt") {
        runCatching {
            context.assets.open(assetFileName).bufferedReader().useLines { lines ->
                val parsed = parseHostsFile(lines)
                assetHosts.clear()
                assetHosts.addAll(parsed)
                Logger.d("HostBlocker", "Loaded ${parsed.size} blocked hosts from assets")
            }
        }.onFailure {
            Logger.w("HostBlocker", "Failed to load $assetFileName", it)
        }
    }

    fun updateUserHosts(hosts: Set<String>) {
        userHosts.clear()
        hosts.mapNotNull(::normalizeHost).forEach { userHosts.add(it) }
    }

    fun addUserHost(hostOrUrl: String): String? {
        val host = normalizeHost(hostOrUrl) ?: return null
        userHosts.add(host)
        return host
    }

    fun recordRequestContext(requestUrl: String, currentPageUrl: String) {
        val reqHost = normalizeHost(requestUrl) ?: return
        val pageHost = normalizeHost(currentPageUrl) ?: return
        if (!UrlUtils.isSameOrSubdomain(reqHost, pageHost) && !UrlUtils.isSameOrSubdomain(pageHost, reqHost)) {
            lastThirdPartyHost = reqHost
        }
    }

    fun getSuggestedAdHost(currentPageUrl: String): String? {
        val blocked = lastBlockedHost
        if (!blocked.isNullOrBlank()) return blocked
        val thirdParty = lastThirdPartyHost
        if (!thirdParty.isNullOrBlank()) return thirdParty
        return normalizeHost(currentPageUrl)
    }

    fun isBlocked(urlOrHost: String): Boolean {
        if (!enabled) return false
        val host = normalizeHost(urlOrHost) ?: return false
        var probe = host
        while (probe.isNotEmpty()) {
            if (probe in assetHosts || probe in userHosts) {
                lastBlockedHost = host
                return true
            }
            val dotIndex = probe.indexOf('.')
            if (dotIndex < 0) break
            probe = probe.substring(dotIndex + 1)
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    companion object {
        fun parseHostsFile(lines: Sequence<String>): Set<String> {
            val result = LinkedHashSet<String>()
            for (rawLine in lines) {
                val withoutComment = rawLine.substringBefore('#').trim()
                if (withoutComment.isEmpty()) continue
                val parts = withoutComment.split(Regex("\\s+"))
                val candidate = when {
                    parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1") -> parts[1]
                    parts.size == 1 -> parts[0]
                    else -> parts.last()
                }
                val normalized = normalizeHost(candidate)
                if (normalized != null && normalized != "localhost" && normalized != "0.0.0.0") {
                    result.add(normalized)
                }
            }
            return result
        }

        fun normalizeHost(urlOrHost: String): String? {
            val trimmed = urlOrHost.trim()
            if (trimmed.isEmpty()) return null
            val extracted = if (trimmed.contains("://")) {
                UrlUtils.extractHost(trimmed)
            } else {
                trimmed.substringBefore('/').substringBefore('?').substringBefore(':')
            }
            val cleaned = extracted.trim().trimEnd('.').lowercase(Locale.ROOT)
            return cleaned.takeIf { it.isNotEmpty() && !it.contains(' ') }
        }
    }
}
