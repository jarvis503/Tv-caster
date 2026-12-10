package com.tvcaster.app.detect

import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ProbeResult(
    val probeState: ProbeState,
    val failureReason: String? = null,
    val sizeBytes: Long? = null,
    val durationMs: Long? = null,
    val isLikelyAd: Boolean = false,
    val isDrm: Boolean = false,
    val audioTracks: List<AudioTrack> = emptyList()
)

class SourceProber(
    private val hostBlocker: HostBlocker,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val probeSemaphore = Semaphore(3)
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()

    fun enqueueProbe(
        tabId: String,
        source: Source,
        onResult: (tabId: String, url: String, result: ProbeResult) -> Unit
    ) {
        val key = "$tabId|${UrlUtils.canonicalKeyForDedup(source.url)}"
        if (!inFlightKeys.add(key)) return

        scope.launch {
            try {
                probeSemaphore.withPermit {
                    val result = probeSync(source)
                    onResult(tabId, source.url, result)
                }
            } finally {
                inFlightKeys.remove(key)
            }
        }
    }

    fun probeSync(source: Source): ProbeResult {
        if (hostBlocker.isBlocked(source.url)) {
            return ProbeResult(
                probeState = ProbeState.VERIFIED,
                isLikelyAd = true
            )
        }

        return try {
            when (source.type) {
                SourceType.MP4, SourceType.WEBM -> probeProgressive(source)
                SourceType.HLS -> probeHls(source)
                SourceType.DASH -> probeDash(source)
            }
        } catch (_: SocketTimeoutException) {
            ProbeResult(probeState = ProbeState.FAILED, failureReason = "timeout")
        } catch (_: InterruptedIOException) {
            ProbeResult(probeState = ProbeState.FAILED, failureReason = "timeout")
        } catch (err: Exception) {
            Logger.d("SourceProber", "Probe error for ${source.url}: ${err.message}")
            ProbeResult(probeState = ProbeState.FAILED, failureReason = "unreachable")
        }
    }

    private fun probeProgressive(source: Source): ProbeResult {
        val req = buildRequest(source.url, source.headers)
            .header("Range", "bytes=0-1023")
            .get()
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val failureFromCode = mapHttpFailure(resp.code)
            if (failureFromCode != null) {
                return ProbeResult(probeState = ProbeState.FAILED, failureReason = failureFromCode)
            }

            val contentType = resp.header("Content-Type")?.lowercase(Locale.ROOT).orEmpty()
            if (contentType.isNotBlank() &&
                !contentType.startsWith("video/") &&
                !contentType.contains("application/octet-stream") &&
                !contentType.contains("binary/octet-stream")
            ) {
                return ProbeResult(probeState = ProbeState.FAILED, failureReason = "not video")
            }

            val totalSize = parseTotalSize(resp.header("Content-Range"), resp.header("Content-Length"))
            val isTooSmall = totalSize != null && totalSize in 1L..MIN_VIDEO_BYTES
            return if (isTooSmall) {
                ProbeResult(
                    probeState = ProbeState.VERIFIED,
                    sizeBytes = totalSize,
                    isLikelyAd = true
                )
            } else {
                ProbeResult(
                    probeState = ProbeState.VERIFIED,
                    sizeBytes = totalSize,
                    isLikelyAd = false
                )
            }
        }
    }

    private fun probeHls(source: Source): ProbeResult {
        val playlistReq = buildRequest(source.url, source.headers).get().build()
        val body = okHttpClient.newCall(playlistReq).execute().use { resp ->
            val failureFromCode = mapHttpFailure(resp.code)
            if (failureFromCode != null) {
                return ProbeResult(probeState = ProbeState.FAILED, failureReason = failureFromCode)
            }
            resp.body.string()
        }

        if (!body.contains("#EXTM3U", ignoreCase = true)) {
            return ProbeResult(probeState = ProbeState.FAILED, failureReason = "not video")
        }

        val parsed = HlsParser.parse(source.url, body)
        var segmentToProbe = parsed.firstSegmentUrl
        var durationMs = parsed.durationMs
        var isDrm = parsed.isDrm

        if (parsed.isMasterPlaylist && segmentToProbe == null) {
            val variantUrl = parsed.variants.firstOrNull { !it.isAdaptiveMaster }?.url
            if (variantUrl != null) {
                val varReq = buildRequest(variantUrl, source.headers).get().build()
                okHttpClient.newCall(varReq).execute().use { resp ->
                    val failureFromCode = mapHttpFailure(resp.code)
                    if (failureFromCode != null) {
                        return ProbeResult(probeState = ProbeState.FAILED, failureReason = failureFromCode)
                    }
                    val varBody = resp.body.string()
                    val varParsed = HlsParser.parse(variantUrl, varBody)
                    segmentToProbe = varParsed.firstSegmentUrl
                    durationMs = varParsed.durationMs
                    isDrm = isDrm || varParsed.isDrm
                }
            }
        }

        if (segmentToProbe != null) {
            val segReq = buildRequest(segmentToProbe, source.headers)
                .header("Range", "bytes=0-1023")
                .get()
                .build()
            okHttpClient.newCall(segReq).execute().use { resp ->
                val segFail = mapHttpFailure(resp.code)
                if (segFail != null) {
                    return ProbeResult(probeState = ProbeState.FAILED, failureReason = segFail)
                }
            }
        }

        val isAdDuration = durationMs != null && durationMs in 1L until AD_DURATION_THRESHOLD_MS
        return ProbeResult(
            probeState = ProbeState.VERIFIED,
            durationMs = durationMs,
            isLikelyAd = isAdDuration,
            isDrm = isDrm,
            audioTracks = parsed.audioTracks
        )
    }

    private fun probeDash(source: Source): ProbeResult {
        val req = buildRequest(source.url, source.headers).get().build()
        val mpdBody = okHttpClient.newCall(req).execute().use { resp ->
            val fail = mapHttpFailure(resp.code)
            if (fail != null) {
                return ProbeResult(probeState = ProbeState.FAILED, failureReason = fail)
            }
            resp.body.string()
        }

        val parsed = DashParser.parse(mpdBody)
        if (!parsed.isValid) {
            return ProbeResult(probeState = ProbeState.FAILED, failureReason = "not video")
        }
        val isAdDuration = parsed.durationMs != null && parsed.durationMs in 1L until AD_DURATION_THRESHOLD_MS
        return ProbeResult(
            probeState = ProbeState.VERIFIED,
            durationMs = parsed.durationMs,
            isLikelyAd = isAdDuration,
            isDrm = parsed.isDrm,
            audioTracks = parsed.audioTracks
        )
    }

    private fun mapHttpFailure(code: Int): String? = when (code) {
        200, 206 -> null
        401 -> "forbidden"
        403 -> "forbidden"
        404, 410 -> "expired"
        else -> "http $code"
    }

    private fun parseTotalSize(contentRange: String?, contentLength: String?): Long? {
        if (!contentRange.isNullOrBlank()) {
            val slashPart = contentRange.substringAfter('/', "").trim()
            slashPart.toLongOrNull()?.let { return it }
        }
        return contentLength?.toLongOrNull()
    }

    private fun buildRequest(url: String, headers: SourceHeaders): Request.Builder {
        return Request.Builder().url(url).apply {
            if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
            if (headers.referer.isNotBlank()) header("Referer", headers.referer)
            if (headers.origin.isNotBlank()) header("Origin", headers.origin)
            if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
        }
    }

    companion object {
        const val MIN_VIDEO_BYTES = 200L * 1024L
        const val AD_DURATION_THRESHOLD_MS = 30_000L
    }
}
