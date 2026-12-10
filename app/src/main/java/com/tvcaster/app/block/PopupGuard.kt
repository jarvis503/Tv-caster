package com.tvcaster.app.block

import android.os.SystemClock
import com.tvcaster.app.util.UrlUtils
import java.util.Locale

class PopupGuard(
    private val tapWindowMs: Long = 1_500L,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    @Volatile
    private var lastUserTapMs: Long = -1L

    @Volatile
    private var pendingUserHost: String? = null

    @Volatile
    private var pendingUserHostExpiryMs: Long = 0L

    @Volatile
    private var allowedOnceUrl: String? = null

    fun recordUserTap() {
        lastUserTapMs = nowMs()
    }

    /**
     * Marks a host as intentionally initiated by the app (URL bar submit, home tile, etc.)
     * so initial main-frame loads or immediate redirects are not flagged as pop-up redirects.
     */
    fun recordProgrammaticNavigation(url: String) {
        val host = UrlUtils.extractHost(url)
        if (host.isNotBlank()) {
            pendingUserHost = host
            pendingUserHostExpiryMs = nowMs() + 5_000L
        }
    }

    fun allowUrlOnce(url: String) {
        allowedOnceUrl = url
        recordProgrammaticNavigation(url)
    }

    fun allowCreateWindow(): Boolean {
        val tap = lastUserTapMs
        if (tap < 0L) return false
        return (nowMs() - tap) in 0L..tapWindowMs
    }

    /**
     * Returns true when a main-frame navigation jumps to a different host without a user gesture
     * or as an unrequested cross-host redirect.
     */
    fun shouldBlockCrossHostNavigation(
        targetUrl: String,
        currentPageUrl: String?,
        hasGesture: Boolean,
        isRedirect: Boolean
    ): Boolean {
        if (!targetUrl.startsWith("http", ignoreCase = true)) return false
        if (allowedOnceUrl == targetUrl) {
            allowedOnceUrl = null
            return false
        }
        val targetHost = UrlUtils.extractHost(targetUrl)
        if (targetHost.isBlank()) return false

        val currentHost = UrlUtils.extractHost(currentPageUrl)
        if (currentHost.isBlank()) return false

        if (isRelatedHost(targetHost, currentHost)) return false

        val pending = pendingUserHost
        if (pending != null && nowMs() <= pendingUserHostExpiryMs && isRelatedHost(targetHost, pending)) {
            return false
        }

        if (hasGesture && !isRedirect) return false
        return !hasGesture || isRedirect
    }

    private fun isRelatedHost(a: String, b: String): Boolean {
        if (UrlUtils.isSameOrSubdomain(a, b) || UrlUtils.isSameOrSubdomain(b, a)) return true
        val rootA = simpleRegistrableDomain(a)
        val rootB = simpleRegistrableDomain(b)
        return rootA.isNotEmpty() && rootA == rootB
    }

    private fun simpleRegistrableDomain(host: String): String {
        val parts = host.lowercase(Locale.ROOT).split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts.last()}" else host
    }
}
