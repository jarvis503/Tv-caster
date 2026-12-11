package com.tvcaster.app.detect

import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
private data class JsMediaPayload(
    val videos: List<JsVideoItem> = emptyList(),
    val subtitles: List<JsSubtitleItem> = emptyList(),
    val pageTitle: String = "",
    val pageUrl: String = ""
)

@Serializable
private data class JsVideoItem(
    val url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val poster: String = "",
    val mimeType: String = ""
)

@Serializable
private data class JsSubtitleItem(
    val url: String = "",
    val lang: String = "",
    val label: String = ""
)

class JsBridge(
    private val tabId: String,
    private val repository: DetectionRepository,
    private val hostBlocker: HostBlocker,
    private val userAgentProvider: () -> String,
    private val pageUrlProvider: () -> String
) {
    private val json = Json { ignoreUnknownKeys = true }

    @JavascriptInterface
    fun onMediaDetected(payloadJson: String) {
        if (payloadJson.isBlank()) return
        val payload = runCatching { json.decodeFromString<JsMediaPayload>(payloadJson) }
            .onFailure { Logger.w("JsBridge", "Failed to parse JS payload", it) }
            .getOrNull() ?: return

        val effectivePageUrl = payload.pageUrl.ifBlank { pageUrlProvider() }
        val userAgent = userAgentProvider()

        payload.subtitles.forEach { sub ->
            val resolved = UrlUtils.resolveUrl(effectivePageUrl, sub.url)
            if (resolved.startsWith("http", ignoreCase = true) && !hostBlocker.isBlocked(resolved)) {
                val format = if (resolved.contains(".srt", ignoreCase = true)) "srt" else "vtt"
                val label = sub.label.ifBlank { sub.lang }.ifBlank { "Subtitle" }
                repository.addSubtitle(tabId, Subtitle(url = resolved, language = label, format = format))
            }
        }

        payload.videos.forEach { video ->
            val rawUrl = video.url.trim()
            if (rawUrl.isEmpty() ||
                rawUrl.startsWith("blob:", ignoreCase = true) ||
                rawUrl.startsWith("data:", ignoreCase = true)
            ) {
                return@forEach
            }
            val resolvedUrl = UrlUtils.resolveUrl(effectivePageUrl, rawUrl)
            if (!resolvedUrl.startsWith("http", ignoreCase = true)) return@forEach
            if (hostBlocker.isBlocked(resolvedUrl)) return@forEach

            val sourceType = inferSourceType(resolvedUrl, video.mimeType)
            val quality = when {
                video.width > 0 && video.height > 0 -> "${video.width}×${video.height}"
                sourceType == SourceType.HLS || sourceType == SourceType.DASH -> "Adaptive"
                else -> sourceType.name
            }
            val cookie = runCatching {
                CookieManager.getInstance().getCookie(resolvedUrl).orEmpty()
            }.getOrDefault("")
            val host = UrlUtils.extractHost(resolvedUrl)
            val title = payload.pageTitle.trim().ifBlank {
                UrlUtils.extractFileName(resolvedUrl) ?: host.ifBlank { "Video" }
            }
            val origin = UrlUtils.extractHost(effectivePageUrl).let { pageHost ->
                if (pageHost.isBlank()) "" else {
                    val scheme = if (effectivePageUrl.startsWith("http://", ignoreCase = true)) "http" else "https"
                    "$scheme://$pageHost"
                }
            }

            repository.addOrUpdateSource(
                tabId,
                Source(
                    url = resolvedUrl,
                    type = sourceType,
                    quality = quality,
                    title = title,
                    pageUrl = effectivePageUrl,
                    host = host,
                    headers = SourceHeaders(
                        referer = effectivePageUrl,
                        userAgent = userAgent,
                        cookie = cookie,
                        origin = origin
                    ),
                    detectionMethod = DetectionMethod.JS_BRIDGE,
                    posterUrl = video.poster.takeIf { it.isNotBlank() }
                )
            )
        }
    }

    private fun inferSourceType(url: String, mimeType: String): SourceType {
        val lowerUrl = url.lowercase(Locale.ROOT)
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        return when {
            lowerUrl.contains(".m3u8") || lowerUrl.contains("m3u8") || lowerMime.contains("mpegurl") -> SourceType.HLS
            lowerUrl.contains(".mpd") || lowerUrl.contains("mpd") || lowerMime.contains("dash+xml") -> SourceType.DASH
            lowerUrl.contains(".webm") || lowerMime.contains("webm") -> SourceType.WEBM
            else -> SourceType.MP4
        }
    }

    companion object {
        const val BRIDGE_NAME = "TVCasterBridge"

        val DETECTION_SCRIPT: String = """
            (function() {
              if (window.__tvCasterInstalled) return;
              window.__tvCasterInstalled = true;

              function safeTopUrl() {
                try { return window.top.location.href || location.href; } catch (e) { return location.href; }
              }

              function safeTitle() {
                try { return window.top.document.title || document.title || ''; } catch (e) { return document.title || ''; }
              }

              function scanMedia() {
                try {
                  if (!window.$BRIDGE_NAME || typeof window.$BRIDGE_NAME.onMediaDetected !== 'function') return;
                  var videos = [];
                  var subtitles = [];
                  var seenUrls = {};

                  function pushVideo(url, width, height, poster, mimeType) {
                    if (!url || url.indexOf('blob:') === 0 || url.indexOf('data:') === 0) return;
                    if (seenUrls[url]) return;
                    seenUrls[url] = true;
                    videos.push({
                      url: url,
                      width: width || 0,
                      height: height || 0,
                      poster: poster || '',
                      mimeType: mimeType || ''
                    });
                  }

                  var videoNodes = document.querySelectorAll('video');
                  for (var i = 0; i < videoNodes.length; i++) {
                    var v = videoNodes[i];
                    var w = v.videoWidth || 0;
                    var h = v.videoHeight || 0;
                    var poster = v.poster || '';
                    if (v.currentSrc) pushVideo(v.currentSrc, w, h, poster, '');
                    if (v.src) pushVideo(v.src, w, h, poster, '');

                    var sources = v.querySelectorAll('source');
                    for (var j = 0; j < sources.length; j++) {
                      var s = sources[j];
                      if (s.src) pushVideo(s.src, w, h, poster, s.type || '');
                    }

                    var tracks = v.querySelectorAll('track');
                    for (var k = 0; k < tracks.length; k++) {
                      var t = tracks[k];
                      if (t.src && (t.kind === 'subtitles' || t.kind === 'captions' || !t.kind)) {
                        subtitles.push({
                          url: t.src,
                          lang: t.srclang || '',
                          label: t.label || ''
                        });
                      }
                    }
                  }

                  var orphanSources = document.querySelectorAll('source[src]');
                  for (var m = 0; m < orphanSources.length; m++) {
                    var os = orphanSources[m];
                    if (os.type && os.type.indexOf('audio/') === 0) continue;
                    pushVideo(os.src, 0, 0, '', os.type || '');
                  }

                  if (videos.length > 0 || subtitles.length > 0) {
                    window.$BRIDGE_NAME.onMediaDetected(JSON.stringify({
                      videos: videos,
                      subtitles: subtitles,
                      pageTitle: safeTitle(),
                      pageUrl: safeTopUrl()
                    }));
                  }
                } catch (e) {}
              }

              window.__tvCasterScan = scanMedia;

              var scanTimer = null;
              var idleStopTimer = null;
              var observer = null;

              function scheduleScan() {
                if (scanTimer) clearTimeout(scanTimer);
                scanTimer = setTimeout(function() {
                  scanTimer = null;
                  scanMedia();
                }, 500);
                resetIdleStop();
              }

              function resetIdleStop() {
                if (idleStopTimer) clearTimeout(idleStopTimer);
                idleStopTimer = setTimeout(function() {
                  if (observer) {
                    observer.disconnect();
                    observer = null;
                  }
                }, 10000);
              }

              document.addEventListener('play', scanMedia, true);
              document.addEventListener('loadedmetadata', scanMedia, true);
              if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', scheduleScan);
              } else {
                scheduleScan();
              }
              window.addEventListener('load', scheduleScan);

              observer = new MutationObserver(function() { scheduleScan(); });
              var root = document.documentElement || document;
              observer.observe(root, {
                childList: true,
                subtree: true
              });
              resetIdleStop();
            })();
        """.trimIndent()
    }
}
