package com.tvcaster.app.cast

import com.tvcaster.app.data.SubtitleStyleSettings
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.Subtitle
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

data class PreparedCastMedia(
    val source: Source,
    val streamUrl: String,
    val contentType: String,
    val subtitles: List<Subtitle>,
    val route: CastRoute,
    val isLive: Boolean = false,
    val startPositionMs: Long = 0L,
    val initialAudioTrack: AudioTrack? = null,
    val subtitleStyle: SubtitleStyleSettings? = null
)

sealed interface CastTargetEvent {
    data class Connected(val device: CastDevice) : CastTargetEvent
    data object Disconnected : CastTargetEvent
    data class PlaybackUpdated(
        val source: Source?,
        val positionMs: Long,
        val durationMs: Long,
        val isPaused: Boolean,
        val isBuffering: Boolean,
        val volume: Float,
        val audioTracks: List<AudioTrack> = emptyList(),
        val activeAudioTrackId: String? = null
    ) : CastTargetEvent
    data class PlaybackEnded(val source: Source?) : CastTargetEvent
    data class PlaybackError(
        val message: String,
        val kind: CastErrorKind,
        val source: Source?
    ) : CastTargetEvent
}

interface CastTarget {
    val devices: StateFlow<List<CastDevice>>
    val events: SharedFlow<CastTargetEvent>

    suspend fun startDiscovery()
    suspend fun stopDiscovery()
    suspend fun connect(device: CastDevice)
    suspend fun loadSource(source: Source, routeViaPhone: Boolean)
    suspend fun loadPrepared(media: PreparedCastMedia) {
        loadSource(media.source, media.route == CastRoute.VIA_PHONE)
    }
    suspend fun play()
    suspend fun pause()
    suspend fun seek(positionMs: Long)
    suspend fun setVolume(volume: Float)
    suspend fun selectSubtitle(subtitleUrl: String?) {}
    suspend fun selectAudioTrack(trackId: String): Boolean = false
    suspend fun updateSubtitleStyle(style: SubtitleStyleSettings) {}
    suspend fun stop()
}
