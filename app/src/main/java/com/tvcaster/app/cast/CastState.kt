package com.tvcaster.app.cast

import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.Source

enum class CastRoute(val label: String) {
    DIRECT("Direct"),
    VIA_PHONE("Via phone")
}

enum class CastErrorKind {
    NO_WIFI,
    TV_NOT_FOUND,
    FORMAT_UNSUPPORTED,
    SITE_BLOCKED,
    DRM_CONTENT,
    WIFI_LOST,
    PERMISSION_DENIED,
    GENERIC
}

sealed interface CastState {
    data object Disconnected : CastState
    data object Scanning : CastState
    data class Connecting(val device: CastDevice) : CastState
    data class Connected(val device: CastDevice) : CastState
    data class Playing(
        val source: Source,
        val positionMs: Long,
        val durationMs: Long,
        val route: CastRoute,
        val isPaused: Boolean = false,
        val isBuffering: Boolean = false,
        val isSwitchingAudio: Boolean = false,
        val volume: Float = 1f,
        val activeSubtitleUrl: String? = null,
        val audioTracks: List<AudioTrack> = emptyList(),
        val activeAudioTrackId: String? = null,
        val device: CastDevice? = null
    ) : CastState
    data class Error(
        val message: String,
        val kind: CastErrorKind = CastErrorKind.GENERIC,
        val failedSource: Source? = null
    ) : CastState
}
