package com.tvcaster.app.ui.screens.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.tvcaster.app.cast.CastDevice
import com.tvcaster.app.cast.CastManager
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.data.SettingsStore
import com.tvcaster.app.data.SubtitleStyleSettings
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.di.AppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class ExoTrackOption(
    val trackGroup: TrackGroup,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val channels: Int,
    val isSelected: Boolean
)

enum class PlayerAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom")
}

@OptIn(UnstableApi::class)
class PlayerViewModel(
    private val appContext: Context,
    private val source: Source,
    private val initialPositionMs: Long,
    private val settingsStore: SettingsStore,
    private val castManager: CastManager,
    private val detectionRepository: DetectionRepository
) : ViewModel() {

    private val okHttpClient = OkHttpClient()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(true)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _positionMs = MutableStateFlow(initialPositionMs)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(source.durationMs ?: 0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _aspectMode = MutableStateFlow(PlayerAspectMode.FIT)
    val aspectMode: StateFlow<PlayerAspectMode> = _aspectMode.asStateFlow()

    private val _audioOptions = MutableStateFlow<List<ExoTrackOption>>(emptyList())
    val audioOptions: StateFlow<List<ExoTrackOption>> = _audioOptions.asStateFlow()

    private val _subtitleOptions = MutableStateFlow<List<ExoTrackOption>>(emptyList())
    val subtitleOptions: StateFlow<List<ExoTrackOption>> = _subtitleOptions.asStateFlow()

    private val _externalSubtitles = MutableStateFlow(source.subtitles)
    val externalSubtitles: StateFlow<List<Subtitle>> = _externalSubtitles.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val subtitleStyle: StateFlow<SubtitleStyleSettings> = settingsStore.subtitleStyle
        .stateIn(viewModelScope, SharingStarted.Eagerly, SubtitleStyleSettings())

    val castState: StateFlow<CastState> = castManager.state
    val castDevices: StateFlow<List<CastDevice>> = castManager.devices

    private var appliedPreferredAudioOnce = false
    private var exoPlayer: ExoPlayer? = null

    fun getOrCreatePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val headersMap = buildMap {
            if (source.headers.referer.isNotBlank()) put("Referer", source.headers.referer)
            if (source.headers.origin.isNotBlank()) put("Origin", source.headers.origin)
            if (source.headers.cookie.isNotBlank()) put("Cookie", source.headers.cookie)
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .apply {
                if (source.headers.userAgent.isNotBlank()) {
                    setUserAgent(source.headers.userAgent)
                }
                if (headersMap.isNotEmpty()) {
                    setDefaultRequestProperties(headersMap)
                }
            }

        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)

        val player = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    _durationMs.value = player.duration.coerceAtLeast(0L)
                    if (!appliedPreferredAudioOnce) {
                        appliedPreferredAudioOnce = true
                        applyInitialAudioPreference(player)
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTrackOptions(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                _errorMessage.value = error.localizedMessage ?: "Failed to play video"
            }
        })

        exoPlayer = player

        if (source.isDrm) {
            _isBuffering.value = false
            _errorMessage.value = "DRM-protected streams cannot be played here."
            return player
        }

        viewModelScope.launch {
            loadMediaIntoPlayer(player, _externalSubtitles.value, initialPositionMs, autoSelectLastSub = false)
            while (isActive) {
                if (player.playbackState != Player.STATE_IDLE) {
                    _positionMs.value = player.currentPosition.coerceAtLeast(0L)
                    val d = player.duration
                    if (d > 0L) _durationMs.value = d
                }
                delay(500L)
            }
        }

        return player
    }

    private suspend fun loadMediaIntoPlayer(
        player: ExoPlayer,
        subtitles: List<Subtitle>,
        seekToMs: Long,
        autoSelectLastSub: Boolean
    ) {
        val offsetMs = settingsStore.subtitleStyle.first().offsetMs
        val subConfigs = subtitles.mapIndexed { idx, sub ->
            val uri = SubtitleOffsetHelper.prepareSubtitleUriWithOffset(
                context = appContext,
                subtitleUrl = sub.url,
                headers = source.headers,
                offsetMs = offsetMs,
                okHttpClient = okHttpClient
            ) ?: android.net.Uri.parse(sub.url)

            val mime = if (offsetMs == 0L && (sub.format.equals("srt", true) || sub.url.endsWith(".srt", true))) {
                MimeTypes.APPLICATION_SUBRIP
            } else {
                MimeTypes.TEXT_VTT
            }
            val flags = if (autoSelectLastSub && idx == subtitles.lastIndex) C.SELECTION_FLAG_DEFAULT else 0
            MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLanguage(sub.language.take(2).lowercase().ifBlank { "en" })
                .setLabel(sub.language.ifBlank { "Subtitle ${idx + 1}" })
                .setSelectionFlags(flags)
                .build()
        }

        val itemMime = when (source.type) {
            SourceType.HLS -> MimeTypes.APPLICATION_M3U8
            SourceType.DASH -> MimeTypes.APPLICATION_MPD
            SourceType.WEBM -> MimeTypes.VIDEO_WEBM
            SourceType.MP4 -> null
        }

        val mediaItem = MediaItem.Builder()
            .setUri(source.url)
            .apply {
                if (itemMime != null) setMimeType(itemMime)
                if (subConfigs.isNotEmpty()) setSubtitleConfigurations(subConfigs)
            }
            .build()

        player.setMediaItem(mediaItem, seekToMs.coerceAtLeast(0L))
        player.prepare()
        player.playWhenReady = true
    }

    private fun applyInitialAudioPreference(player: ExoPlayer) {
        val preferred = source.selectedAudioTrackId
            ?.let { id -> source.audioTracks.firstOrNull { it.id == id } }
        val langToMatch = preferred?.language?.takeIf { it.isNotBlank() }
            ?: detectionRepository.preferredAudioLanguage.takeIf { it.isNotBlank() }
            ?: return

        val options = _audioOptions.value
        val match = options.firstOrNull {
            it.language.equals(langToMatch, ignoreCase = true) ||
                it.label.contains(langToMatch, ignoreCase = true)
        } ?: return

        selectAudioOption(match)
    }

    private fun refreshTrackOptions(tracks: Tracks) {
        val audios = mutableListOf<ExoTrackOption>()
        val texts = mutableListOf<ExoTrackOption>()

        for (group in tracks.groups) {
            val mediaGroup = group.mediaTrackGroup
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until mediaGroup.length) {
                        if (!group.isTrackSupported(i)) continue
                        val fmt = mediaGroup.getFormat(i)
                        val lang = fmt.language.orEmpty()
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: lang.uppercase().takeIf { it.isNotBlank() }
                            ?: "Audio ${audios.size + 1}"
                        audios.add(
                            ExoTrackOption(
                                trackGroup = mediaGroup,
                                trackIndex = i,
                                label = label,
                                language = lang,
                                channels = fmt.channelCount.takeIf { it > 0 } ?: 2,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until mediaGroup.length) {
                        if (!group.isTrackSupported(i)) continue
                        val fmt = mediaGroup.getFormat(i)
                        val lang = fmt.language.orEmpty()
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: lang.uppercase().takeIf { it.isNotBlank() }
                            ?: "Subtitle ${texts.size + 1}"
                        texts.add(
                            ExoTrackOption(
                                trackGroup = mediaGroup,
                                trackIndex = i,
                                label = label,
                                language = lang,
                                channels = 0,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                    }
                }
            }
        }
        _audioOptions.value = audios
        _subtitleOptions.value = texts
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        val player = exoPlayer ?: return
        val clamped = ms.coerceAtLeast(0L)
        player.seekTo(clamped)
        _positionMs.value = clamped
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, _durationMs.value.coerceAtLeast(player.currentPosition + deltaMs))
        seekTo(target)
    }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        exoPlayer?.setPlaybackSpeed(speed)
    }

    fun cycleAspectMode() {
        val values = PlayerAspectMode.entries
        _aspectMode.value = values[(_aspectMode.value.ordinal + 1) % values.size]
    }

    fun selectAudioOption(option: ExoTrackOption) {
        val player = exoPlayer ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.trackGroup, option.trackIndex))
            .build()
    }

    fun selectSubtitleOption(option: ExoTrackOption?) {
        val player = exoPlayer ?: return
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(option.trackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun addExternalSubtitle(sub: Subtitle) {
        val updated = (_externalSubtitles.value + sub).distinctBy { it.url }
        _externalSubtitles.value = updated
        detectionRepository.addCustomSubtitleToActiveTab(sub)
        val player = exoPlayer ?: return
        val pos = player.currentPosition
        viewModelScope.launch {
            loadMediaIntoPlayer(player, updated, pos, autoSelectLastSub = true)
        }
    }

    fun updateSubtitleStyle(newStyle: SubtitleStyleSettings) {
        val prevOffset = subtitleStyle.value.offsetMs
        viewModelScope.launch {
            settingsStore.updateSubtitleStyle(newStyle)
            castManager.updateSubtitleStyle(newStyle)
            if (newStyle.offsetMs != prevOffset) {
                val player = exoPlayer ?: return@launch
                loadMediaIntoPlayer(player, _externalSubtitles.value, player.currentPosition, autoSelectLastSub = false)
            }
        }
    }

    fun startDiscovery() {
        viewModelScope.launch { castManager.startDiscovery() }
    }

    fun stopDiscovery() {
        viewModelScope.launch { castManager.stopDiscovery() }
    }

    fun castCurrentVideo(device: CastDevice?, routeViaPhone: Boolean, onStarted: () -> Unit) {
        val currentPos = exoPlayer?.currentPosition ?: _positionMs.value
        exoPlayer?.pause()
        viewModelScope.launch {
            if (device != null) {
                val ok = castManager.connect(device)
                if (!ok) return@launch
                castManager.stopDiscovery()
            }
            val updatedSource = source.copy(subtitles = _externalSubtitles.value)
            castManager.loadSource(updatedSource, routeViaPhone, startPositionMs = currentPos)
            onStarted()
        }
    }

    override fun onCleared() {
        exoPlayer?.release()
        exoPlayer = null
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val container: AppContainer,
        private val source: Source,
        private val initialPositionMs: Long
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PlayerViewModel(
                appContext = context.applicationContext,
                source = source,
                initialPositionMs = initialPositionMs,
                settingsStore = container.settingsStore,
                castManager = container.castManager,
                detectionRepository = container.detectionRepository
            ) as T
        }
    }
}
