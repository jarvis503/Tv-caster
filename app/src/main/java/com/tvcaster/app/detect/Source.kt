package com.tvcaster.app.detect

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

enum class SourceType {
    MP4,
    HLS,
    DASH,
    WEBM
}

enum class DetectionMethod {
    NETWORK_SNIFFER,
    JS_BRIDGE,
    HLS_VARIANT,
    HEAD_PROBE
}

enum class ProbeState {
    CHECKING,
    VERIFIED,
    FAILED
}

@Serializable
data class SourceHeaders(
    val referer: String = "",
    val userAgent: String = "",
    val cookie: String = "",
    val origin: String = ""
)

@Serializable
data class Subtitle(
    val url: String,
    val language: String = "Unknown",
    val format: String = "vtt"
)

@Serializable
data class AudioTrack(
    val id: String,
    val label: String,
    val language: String = "",
    val groupId: String = "",
    val isDefault: Boolean = false,
    val uri: String? = null,
    val channels: Int? = null
)

data class Source(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val type: SourceType,
    val quality: String = "",
    val title: String = "",
    val pageUrl: String = "",
    val host: String = "",
    val headers: SourceHeaders = SourceHeaders(),
    val isDrm: Boolean = false,
    val subtitles: List<Subtitle> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val selectedAudioTrackId: String? = null,
    val detectionMethod: DetectionMethod = DetectionMethod.NETWORK_SNIFFER,
    val sizeBytes: Long? = null,
    val bandwidthBps: Long? = null,
    val posterUrl: String? = null,
    val probeState: ProbeState = ProbeState.CHECKING,
    val failureReason: String? = null,
    val durationMs: Long? = null,
    val isLikelyAd: Boolean = false,
    val alternativeSources: List<Source> = emptyList()
) {
    val sizeLabel: String?
        get() = sizeBytes?.takeIf { it > 0 }?.let { bytes ->
            when {
                bytes >= 1024L * 1024L * 1024L ->
                    String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
                bytes >= 1024L * 1024L ->
                    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L ->
                    "${bytes / 1024L} KB"
                else -> "$bytes B"
            }
        }
}
