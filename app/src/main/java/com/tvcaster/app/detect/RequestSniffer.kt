package com.tvcaster.app.detect

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

class RequestSniffer(
    private val repository: DetectionRepository,
    private val hostBlocker: HostBlocker,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class SniffCandidate(
        val tabId: String,
        val url: String,
        val detectedKind: CandidateKind,
        val referer: String,
        val userAgent: String,
        val origin: String,
        val pageUrl: String,
        val pageTitle: String
    )

    private val candidateChannel = Channel<SniffCandidate>(
        capacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    init {
        scope.launch {
            for (candidate in candidateChannel) {
                runCatching { processCandidate(candidate) }
            }
        }
    }

    private val ignoredExtensions = setOf(
        "ts", "m4s", "aac", "mp3", "ogg", "wav",
        "jpg", "jpeg", "png", "gif", "webp", "svg", "ico",
        "css", "js", "woff", "woff2", "ttf", "otf", "map", "html", "htm"
    )

    private val trackingKeywords = listOf(
        "/pixel", "/beacon", "/analytics", "/telemetry", "/metrics", "doubleclick", "googlesyndication"
    )

    fun inspectRequest(
        tabId: String,
        request: WebResourceRequest,
        pageUrl: String,
        pageTitle: String,
        defaultUserAgent: String
    ) {
        val url = request.url?.toString()?.trim().orEmpty()
        if (url.isEmpty() || !url.startsWith("http", ignoreCase = true)) return
        if (hostBlocker.isBlocked(url)) return

        val lowerUrl = url.lowercase(Locale.ROOT)
        if (trackingKeywords.any { lowerUrl.contains(it) }) return

        val pathExt = UrlUtils.extractPath(lowerUrl)
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        if (pathExt in ignoredExtensions) return

        val acceptHeader = request.requestHeaders["Accept"]
            ?: request.requestHeaders["accept"]
            ?: ""

        val detectedKind = classifyCandidate(lowerUrl, pathExt, acceptHeader) ?: return

        val reqHeaders = request.requestHeaders
        val referer = reqHeaders["Referer"] ?: reqHeaders["referer"] ?: pageUrl
        val userAgent = reqHeaders["User-Agent"] ?: reqHeaders["user-agent"] ?: defaultUserAgent
        val origin = reqHeaders["Origin"] ?: reqHeaders["origin"].orEmpty()

        candidateChannel.trySend(
            SniffCandidate(
                tabId = tabId,
                url = url,
                detectedKind = detectedKind,
                referer = referer,
                userAgent = userAgent,
                origin = origin,
                pageUrl = pageUrl,
                pageTitle = pageTitle
            )
        )
    }

    private fun processCandidate(candidate: SniffCandidate) {
        val tabId = candidate.tabId
        val url = candidate.url
        val lowerUrl = url.lowercase(Locale.ROOT)
        val pageUrl = candidate.pageUrl
        val origin = candidate.origin.ifBlank { deriveOrigin(pageUrl) }
        val cookie = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
        val headers = SourceHeaders(
            referer = candidate.referer,
            userAgent = candidate.userAgent,
            cookie = cookie,
            origin = origin
        )
        val title = resolveTitle(candidate.pageTitle, url)
        val host = UrlUtils.extractHost(url)

        when (candidate.detectedKind) {
            CandidateKind.SUBTITLE_VTT, CandidateKind.SUBTITLE_SRT -> {
                val format = if (candidate.detectedKind == CandidateKind.SUBTITLE_VTT) "vtt" else "srt"
                repository.addSubtitle(
                    tabId,
                    Subtitle(url = url, language = inferLanguage(url), format = format)
                )
            }

            CandidateKind.HLS -> {
                repository.addOrUpdateSource(
                    tabId,
                    Source(
                        url = url,
                        type = SourceType.HLS,
                        quality = "Adaptive",
                        title = title,
                        pageUrl = pageUrl,
                        host = host,
                        headers = headers,
                        detectionMethod = DetectionMethod.NETWORK_SNIFFER
                    )
                )
                probeHls(tabId, url, title, pageUrl, host, headers)
            }

            CandidateKind.DASH -> {
                repository.addOrUpdateSource(
                    tabId,
                    Source(
                        url = url,
                        type = SourceType.DASH,
                        quality = "Adaptive",
                        title = title,
                        pageUrl = pageUrl,
                        host = host,
                        headers = headers,
                        detectionMethod = DetectionMethod.NETWORK_SNIFFER
                    )
                )
                probeDash(tabId, url, title, pageUrl, host, headers)
            }

            CandidateKind.MP4, CandidateKind.WEBM -> {
                val type = if (candidate.detectedKind == CandidateKind.WEBM) SourceType.WEBM else SourceType.MP4
                val qualityHint = inferQualityFromUrl(lowerUrl).ifBlank { type.name }
                repository.addOrUpdateSource(
                    tabId,
                    Source(
                        url = url,
                        type = type,
                        quality = qualityHint,
                        title = title,
                        pageUrl = pageUrl,
                        host = host,
                        headers = headers,
                        detectionMethod = DetectionMethod.NETWORK_SNIFFER
                    )
                )
                probeDirectMediaHead(tabId, url, type, title, pageUrl, host, headers)
            }
        }
    }

    private fun probeHls(
        tabId: String,
        url: String,
        title: String,
        pageUrl: String,
        host: String,
        headers: SourceHeaders
    ) {
        scope.launch {
            runCatching {
                val req = buildRequest(url, headers).get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body.string()
                    if (!body.contains("#EXTM3U", ignoreCase = true)) return@use
                    val parsed = HlsParser.parse(url, body)
                    parsed.variants.forEach { variant ->
                        repository.addOrUpdateSource(
                            tabId,
                            Source(
                                url = variant.url,
                                type = SourceType.HLS,
                                quality = variant.qualityLabel,
                                title = title,
                                pageUrl = pageUrl,
                                host = UrlUtils.extractHost(variant.url).ifBlank { host },
                                headers = headers,
                                isDrm = parsed.isDrm,
                                audioTracks = parsed.audioTracks,
                                durationMs = parsed.durationMs,
                                detectionMethod = if (variant.isAdaptiveMaster) {
                                    DetectionMethod.NETWORK_SNIFFER
                                } else {
                                    DetectionMethod.HLS_VARIANT
                                },
                                bandwidthBps = variant.bandwidthBps
                            )
                        )
                    }
                }
            }.onFailure {
                Logger.d("RequestSniffer", "HLS probe failed for $url: ${it.message}")
            }
        }
    }

    private fun probeDash(
        tabId: String,
        url: String,
        title: String,
        pageUrl: String,
        host: String,
        headers: SourceHeaders
    ) {
        scope.launch {
            runCatching {
                val req = buildRequest(url, headers).get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body.string()
                    val parsed = DashParser.parse(body)
                    if (parsed.isDrm || parsed.audioTracks.isNotEmpty() || parsed.durationMs != null) {
                        repository.addOrUpdateSource(
                            tabId,
                            Source(
                                url = url,
                                type = SourceType.DASH,
                                quality = "Adaptive",
                                title = title,
                                pageUrl = pageUrl,
                                host = host,
                                headers = headers,
                                isDrm = parsed.isDrm,
                                audioTracks = parsed.audioTracks,
                                durationMs = parsed.durationMs,
                                detectionMethod = DetectionMethod.NETWORK_SNIFFER
                            )
                        )
                    }
                }
            }.onFailure {
                Logger.d("RequestSniffer", "DASH probe failed for $url: ${it.message}")
            }
        }
    }

    private fun probeDirectMediaHead(
        tabId: String,
        url: String,
        type: SourceType,
        title: String,
        pageUrl: String,
        host: String,
        headers: SourceHeaders
    ) {
        scope.launch {
            runCatching {
                val req = buildRequest(url, headers).head().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val contentType = resp.header("Content-Type")?.lowercase(Locale.ROOT).orEmpty()
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()

                    if (contentType.startsWith("text/html") || contentType.startsWith("image/")) {
                        repository.removeSourceByUrl(tabId, url)
                        return@use
                    }
                    // Drop tiny 1-second tracking beacons disguised as media files.
                    if (contentLength != null && contentLength in 1L until 65_536L) {
                        repository.removeSourceByUrl(tabId, url)
                        return@use
                    }

                    val refinedType = when {
                        contentType.contains("webm") -> SourceType.WEBM
                        contentType.contains("mpegurl") -> SourceType.HLS
                        contentType.contains("dash+xml") -> SourceType.DASH
                        contentType.contains("mp4") -> SourceType.MP4
                        else -> type
                    }
                    repository.addOrUpdateSource(
                        tabId,
                        Source(
                            url = url,
                            type = refinedType,
                            quality = inferQualityFromUrl(url.lowercase(Locale.ROOT)).ifBlank { refinedType.name },
                            title = title,
                            pageUrl = pageUrl,
                            host = host,
                            headers = headers,
                            detectionMethod = DetectionMethod.HEAD_PROBE,
                            sizeBytes = contentLength
                        )
                    )
                }
            }.onFailure {
                Logger.d("RequestSniffer", "HEAD probe failed for $url: ${it.message}")
            }
        }
    }

    private fun buildRequest(url: String, headers: SourceHeaders): Request.Builder {
        return Request.Builder().url(url).apply {
            if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
            if (headers.referer.isNotBlank()) header("Referer", headers.referer)
            if (headers.origin.isNotBlank()) header("Origin", headers.origin)
            if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
        }
    }

    private fun classifyCandidate(
        lowerUrl: String,
        pathExt: String,
        acceptHeader: String
    ): CandidateKind? {
        return when {
            pathExt == "vtt" -> CandidateKind.SUBTITLE_VTT
            pathExt == "srt" -> CandidateKind.SUBTITLE_SRT
            pathExt == "m3u8" || lowerUrl.contains("m3u8") -> CandidateKind.HLS
            pathExt == "mpd" || lowerUrl.contains("mpd") -> CandidateKind.DASH
            pathExt == "webm" -> CandidateKind.WEBM
            pathExt == "mp4" || pathExt == "m4v" -> CandidateKind.MP4
            acceptHeader.contains("mpegurl", ignoreCase = true) -> CandidateKind.HLS
            acceptHeader.contains("dash+xml", ignoreCase = true) -> CandidateKind.DASH
            acceptHeader.contains("video/mp4", ignoreCase = true) -> CandidateKind.MP4
            acceptHeader.contains("video/webm", ignoreCase = true) -> CandidateKind.WEBM
            else -> null
        }
    }

    private fun deriveOrigin(pageUrl: String): String {
        val host = UrlUtils.extractHost(pageUrl)
        if (host.isBlank()) return ""
        val scheme = if (pageUrl.startsWith("http://", ignoreCase = true)) "http" else "https"
        return "$scheme://$host"
    }

    private fun resolveTitle(pageTitle: String, url: String): String {
        val cleanPageTitle = pageTitle.trim()
        if (cleanPageTitle.isNotBlank() && !cleanPageTitle.equals("about:blank", ignoreCase = true)) {
            return cleanPageTitle
        }
        return UrlUtils.extractFileName(url) ?: UrlUtils.extractHost(url).ifBlank { "Video" }
    }

    private fun inferQualityFromUrl(lowerUrl: String): String {
        return when {
            lowerUrl.contains("2160") || lowerUrl.contains("4k") -> "2160p"
            lowerUrl.contains("1080") -> "1080p"
            lowerUrl.contains("720") -> "720p"
            lowerUrl.contains("480") -> "480p"
            lowerUrl.contains("360") -> "360p"
            else -> ""
        }
    }

    private fun inferLanguage(url: String): String {
        val file = UrlUtils.extractFileName(url)?.lowercase(Locale.ROOT).orEmpty()
        return when {
            file.contains(".en.") || file.contains("english") -> "English"
            file.contains(".hi.") || file.contains("hindi") -> "Hindi"
            file.contains(".es.") || file.contains("spanish") -> "Spanish"
            else -> "Subtitle"
        }
    }

    private enum class CandidateKind {
        MP4,
        WEBM,
        HLS,
        DASH,
        SUBTITLE_VTT,
        SUBTITLE_SRT
    }
}
