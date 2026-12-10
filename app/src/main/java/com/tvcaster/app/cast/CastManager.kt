package com.tvcaster.app.cast

import android.content.Context
import com.tvcaster.app.data.SettingsStore
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.proxy.HlsRewriter
import com.tvcaster.app.proxy.ProxyServer
import com.tvcaster.app.proxy.ProxyService
import com.tvcaster.app.util.NetworkUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CastUiEvent {
    data class SuggestRouteFallback(val source: Source, val reason: String) : CastUiEvent
    data object RequestBatteryOptimizationExemption : CastUiEvent
    data class PlaybackCompleted(val source: Source) : CastUiEvent
}

/**
 * Coordinates Google Cast and DLNA discovery, playback, audio switching, fallback chains,
 * and optional phone proxy routing.
 */
class CastManager(
    private val context: Context,
    private val googleCastTarget: GoogleCastTarget,
    private val dlnaTarget: DlnaTarget,
    private val proxyServer: ProxyServer,
    private val detectionRepository: DetectionRepository,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<CastState>(CastState.Disconnected)
    val state: StateFlow<CastState> = _state.asStateFlow()

    val devices: StateFlow<List<CastDevice>> = combine(
        googleCastTarget.devices,
        dlnaTarget.devices
    ) { googleDevices, dlnaDevices ->
        (googleDevices + dlnaDevices).distinctBy { "${it.protocol.name}:${it.id}" }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _uiEvents = MutableSharedFlow<CastUiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<CastUiEvent> = _uiEvents.asSharedFlow()

    private var activeDevice: CastDevice? = null
    private var activeTarget: CastTarget? = null
    private var activeRoute: CastRoute = CastRoute.DIRECT
    private var currentSubtitles: List<Subtitle> = emptyList()
    private var activeSubtitleUrl: String? = null
    private var pendingPlaybackSignal: CompletableDeferred<Result<Unit>>? = null

    val fallbackController = CastFallbackController(
        scope = scope,
        loadAttempt = { source, route, startPosMs ->
            loadAttemptInternal(source, route, startPosMs, selectedAudioOverride = null)
        },
        waitForPlaying = {
            val signal = CompletableDeferred<Result<Unit>>()
            pendingPlaybackSignal?.cancel()
            pendingPlaybackSignal = signal
            val cur = _state.value
            if (cur is CastState.Playing && !cur.isBuffering && !cur.isPaused) {
                signal.complete(Result.success(Unit))
            }
            signal.await()
        },
        onSourceFailedInSession = { source, reason ->
            detectionRepository.markSourceFailed(source.url, reason)
        }
    )

    val fallbackState: StateFlow<FallbackUiState> = fallbackController.uiState

    init {
        scope.launch { googleCastTarget.ensureInitialized() }
        observeTargetEvents(googleCastTarget, CastProtocol.GOOGLE_CAST)
        observeTargetEvents(dlnaTarget, CastProtocol.DLNA)
    }

    private fun observeTargetEvents(target: CastTarget, protocol: CastProtocol) {
        scope.launch {
            target.events.collect { event ->
                when (event) {
                    is CastTargetEvent.Connected -> {
                        activeDevice = event.device
                        activeTarget = target
                        val cur = _state.value
                        if (cur !is CastState.Playing) {
                            _state.value = CastState.Connected(event.device)
                        }
                    }

                    CastTargetEvent.Disconnected -> {
                        if (activeDevice?.protocol == protocol) {
                            pendingPlaybackSignal?.complete(
                                Result.failure(IllegalStateException("Disconnected"))
                            )
                            pendingPlaybackSignal = null
                            cleanupAfterDisconnect()
                        }
                    }

                    is CastTargetEvent.PlaybackUpdated -> {
                        if (activeTarget !== target && activeDevice?.protocol != protocol) return@collect
                        val source = event.source ?: (_state.value as? CastState.Playing)?.source ?: return@collect
                        if (!event.isBuffering) {
                            pendingPlaybackSignal?.complete(Result.success(Unit))
                            pendingPlaybackSignal = null
                        }
                        val mergedAudio = event.audioTracks.ifEmpty { source.audioTracks }
                        val chosenAudio = event.activeAudioTrackId ?: source.selectedAudioTrackId
                        _state.value = CastState.Playing(
                            source = source,
                            positionMs = event.positionMs,
                            durationMs = event.durationMs,
                            route = activeRoute,
                            isPaused = event.isPaused,
                            isBuffering = event.isBuffering,
                            isSwitchingAudio = false,
                            volume = event.volume,
                            activeSubtitleUrl = activeSubtitleUrl,
                            audioTracks = mergedAudio,
                            activeAudioTrackId = chosenAudio,
                            device = activeDevice
                        )
                    }

                    is CastTargetEvent.PlaybackEnded -> {
                        val ended = event.source ?: (_state.value as? CastState.Playing)?.source
                        if (ended != null) {
                            _uiEvents.tryEmit(CastUiEvent.PlaybackCompleted(ended))
                        }
                        val dev = activeDevice
                        if (dev != null) {
                            _state.value = CastState.Connected(dev)
                        } else {
                            cleanupAfterDisconnect()
                        }
                    }

                    is CastTargetEvent.PlaybackError -> {
                        val failedSource = event.source
                        val effectiveKind = if (!NetworkUtils.isOnWifi(context)) {
                            CastErrorKind.WIFI_LOST
                        } else {
                            event.kind
                        }
                        pendingPlaybackSignal?.complete(
                            Result.failure(IllegalStateException(event.message))
                        )
                        pendingPlaybackSignal = null

                        if (!fallbackState.value.isRunning) {
                            _state.value = CastState.Error(
                                message = event.message,
                                kind = effectiveKind,
                                failedSource = failedSource
                            )
                            if (activeRoute == CastRoute.DIRECT && failedSource != null) {
                                _uiEvents.tryEmit(
                                    CastUiEvent.SuggestRouteFallback(failedSource, event.message)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun startDiscovery() {
        val current = _state.value
        if (current is CastState.Disconnected || current is CastState.Error) {
            _state.value = CastState.Scanning
        }
        googleCastTarget.startDiscovery()
        dlnaTarget.startDiscovery()
    }

    suspend fun stopDiscovery() {
        googleCastTarget.stopDiscovery()
        dlnaTarget.stopDiscovery()
        if (_state.value is CastState.Scanning) {
            _state.value = CastState.Disconnected
        }
    }

    suspend fun connect(device: CastDevice): Boolean {
        val target: CastTarget = when (device.protocol) {
            CastProtocol.GOOGLE_CAST -> googleCastTarget
            CastProtocol.DLNA -> dlnaTarget
        }
        if (activeTarget != null && activeTarget !== target) {
            runCatching { activeTarget?.stop() }
        }
        _state.value = CastState.Connecting(device)
        return runCatching {
            target.connect(device)
            activeDevice = device
            activeTarget = target
            _state.value = CastState.Connected(device)
            true
        }.getOrElse { err ->
            val kind = if (!NetworkUtils.isOnWifi(context)) {
                CastErrorKind.NO_WIFI
            } else {
                CastErrorKind.TV_NOT_FOUND
            }
            _state.value = CastState.Error(
                message = err.message ?: "Could not connect to ${device.name}",
                kind = kind
            )
            false
        }
    }

    fun isConnectedOrPlaying(): Boolean {
        return activeDevice != null && activeTarget != null &&
            (_state.value is CastState.Connected || _state.value is CastState.Playing)
    }

    fun activeDeviceProtocol(): CastProtocol? = activeDevice?.protocol

    fun resetPageFallbackSession() {
        fallbackController.resetPageSession()
    }

    suspend fun loadSourceWithFallback(
        source: Source,
        routeViaPhone: Boolean,
        rankedPlayable: List<Source> = emptyList(),
        startPositionMs: Long = 0L
    ) {
        if (source.isDrm) {
            _state.value = CastState.Error(
                message = "DRM-protected streams cannot be cast",
                kind = CastErrorKind.DRM_CONTENT,
                failedSource = source
            )
            return
        }
        if (fallbackController.shouldIgnoreRapidTap(source)) return

        val dlnaAlwaysProxy = settingsStore.dlnaAlwaysProxy.first()
        val isDlnaProxyForced = activeDevice?.protocol == CastProtocol.DLNA && dlnaAlwaysProxy
        val initialRoute = if (isDlnaProxyForced || routeViaPhone) {
            CastRoute.VIA_PHONE
        } else {
            CastRoute.DIRECT
        }

        if (rankedPlayable.isEmpty()) {
            loadAttemptInternal(source, initialRoute, startPositionMs, selectedAudioOverride = null)
            return
        }

        fallbackController.startWithFallback(
            initialSource = source,
            initialRoute = initialRoute,
            rankedPlayable = rankedPlayable,
            dlnaForceProxy = isDlnaProxyForced,
            startPositionMs = startPositionMs
        )
    }

    suspend fun loadSource(source: Source, routeViaPhone: Boolean, startPositionMs: Long = 0L) {
        val route = if (routeViaPhone) CastRoute.VIA_PHONE else CastRoute.DIRECT
        loadAttemptInternal(source, route, startPositionMs, selectedAudioOverride = null)
    }

    private suspend fun loadAttemptInternal(
        source: Source,
        route: CastRoute,
        startPositionMs: Long,
        selectedAudioOverride: AudioTrack?
    ): Result<Unit> {
        if (source.isDrm) {
            _state.value = CastState.Error(
                message = "DRM-protected streams cannot be cast",
                kind = CastErrorKind.DRM_CONTENT,
                failedSource = source
            )
            return Result.failure(IllegalStateException("DRM-protected"))
        }

        val target = activeTarget ?: run {
            _state.value = CastState.Error("Select a TV first", CastErrorKind.TV_NOT_FOUND, source)
            return Result.failure(IllegalStateException("No TV connected"))
        }
        val device = activeDevice

        val dlnaAlwaysProxy = settingsStore.dlnaAlwaysProxy.first()
        val experimentalDlnaHls = settingsStore.experimentalDlnaHls.first()
        val effectiveRoute = if (device?.protocol == CastProtocol.DLNA && dlnaAlwaysProxy) {
            CastRoute.VIA_PHONE
        } else {
            route
        }

        activeRoute = effectiveRoute
        activeSubtitleUrl = null

        val preferredLang = settingsStore.preferredAudioLanguage.first()
        val chosenAudio = selectedAudioOverride ?: pickAudioTrack(source, preferredLang)
        val subStyle = settingsStore.subtitleStyle.first()

        val prepared = try {
            prepareMedia(
                source = source,
                route = effectiveRoute,
                device = device,
                experimentalDlnaHls = experimentalDlnaHls,
                startPositionMs = startPositionMs,
                chosenAudio = chosenAudio,
                subStyle = subStyle
            )
        } catch (err: Exception) {
            val kind = if (!NetworkUtils.isOnWifi(context)) {
                CastErrorKind.NO_WIFI
            } else {
                CastErrorKind.GENERIC
            }
            if (!fallbackState.value.isRunning) {
                _state.value = CastState.Error(
                    message = err.message ?: "Could not prepare stream",
                    kind = kind,
                    failedSource = source
                )
            }
            return Result.failure(err)
        }

        currentSubtitles = prepared.subtitles

        return runCatching {
            target.loadPrepared(prepared)
            _state.value = CastState.Playing(
                source = source,
                positionMs = startPositionMs,
                durationMs = source.durationMs ?: 0L,
                route = effectiveRoute,
                isPaused = false,
                isBuffering = true,
                isSwitchingAudio = false,
                volume = 1f,
                activeSubtitleUrl = null,
                audioTracks = source.audioTracks,
                activeAudioTrackId = chosenAudio?.id,
                device = device
            )
            if (effectiveRoute == CastRoute.VIA_PHONE && !settingsStore.batteryOptimizationAsked.first()) {
                _uiEvents.tryEmit(CastUiEvent.RequestBatteryOptimizationExemption)
            }
        }.onFailure { err ->
            val msg = err.message ?: "TV could not play this stream"
            val kind = when {
                !NetworkUtils.isOnWifi(context) -> CastErrorKind.WIFI_LOST
                msg.contains("403") || msg.contains("401") -> CastErrorKind.SITE_BLOCKED
                else -> CastErrorKind.FORMAT_UNSUPPORTED
            }
            if (!fallbackState.value.isRunning) {
                _state.value = CastState.Error(msg, kind, source)
                if (effectiveRoute == CastRoute.DIRECT) {
                    _uiEvents.tryEmit(CastUiEvent.SuggestRouteFallback(source, msg))
                }
            }
        }
    }

    private fun pickAudioTrack(source: Source, preferredLanguage: String): AudioTrack? {
        if (source.audioTracks.isEmpty()) return null
        source.selectedAudioTrackId?.let { chosenId ->
            source.audioTracks.firstOrNull { it.id == chosenId }?.let { return it }
        }
        if (preferredLanguage.isNotBlank()) {
            val clean = preferredLanguage.trim().lowercase()
            source.audioTracks.firstOrNull {
                it.language.lowercase().startsWith(clean) || it.label.lowercase().contains(clean)
            }?.let { return it }
        }
        return source.audioTracks.firstOrNull { it.isDefault } ?: source.audioTracks.first()
    }

    private suspend fun prepareMedia(
        source: Source,
        route: CastRoute,
        device: CastDevice?,
        experimentalDlnaHls: Boolean,
        startPositionMs: Long,
        chosenAudio: AudioTrack?,
        subStyle: com.tvcaster.app.data.SubtitleStyleSettings
    ): PreparedCastMedia {
        if (route == CastRoute.DIRECT) {
            ProxyService.stop(context)
            val vttOnly = source.subtitles.filter {
                it.format.equals("vtt", ignoreCase = true) ||
                    it.url.contains(".vtt", ignoreCase = true)
            }
            return PreparedCastMedia(
                source = source,
                streamUrl = source.url,
                contentType = GoogleCastTarget.contentTypeFor(source.type),
                subtitles = vttOnly,
                route = CastRoute.DIRECT,
                isLive = false,
                startPositionMs = startPositionMs,
                initialAudioTrack = chosenAudio,
                subtitleStyle = subStyle
            )
        }

        val wifiIp = NetworkUtils.findLocalWifiIp(context)
            ?: throw IllegalStateException("Connect to Wi-Fi or turn on a hotspot to route video")

        ProxyService.start(context)
        val baseUrl = proxyServer.ensureStarted(wifiIp)
        proxyServer.clearTokens()
        val token = proxyServer.registerSource(source, chosenAudio)

        val isExperimentalDlnaTs = device?.protocol == CastProtocol.DLNA &&
            source.type == SourceType.HLS &&
            experimentalDlnaHls

        val streamUrl = if (isExperimentalDlnaTs) {
            "$baseUrl/dlna-ts/$token"
        } else {
            "$baseUrl/s/$token"
        }
        val contentType = if (isExperimentalDlnaTs) {
            "video/mp2t"
        } else {
            GoogleCastTarget.contentTypeFor(source.type)
        }

        val proxiedSubs = source.subtitles.mapIndexed { idx, sub ->
            val subProxyUrl = if (sub.url.startsWith("content://", ignoreCase = true)) {
                val subToken = proxyServer.registerLocalFile(
                    android.net.Uri.parse(sub.url),
                    mimeType = "text/vtt",
                    convertSrtToVtt = sub.format.equals("srt", ignoreCase = true) ||
                        sub.url.endsWith(".srt", ignoreCase = true)
                )
                "$baseUrl/f/$subToken"
            } else {
                "$baseUrl/h/$token/sub_$idx.vtt?u=${HlsRewriter.encodeUrl(sub.url)}"
            }
            sub.copy(url = subProxyUrl, format = "vtt")
        }

        return PreparedCastMedia(
            source = source,
            streamUrl = streamUrl,
            contentType = contentType,
            subtitles = proxiedSubs,
            route = CastRoute.VIA_PHONE,
            isLive = false,
            startPositionMs = startPositionMs,
            initialAudioTrack = chosenAudio,
            subtitleStyle = subStyle
        )
    }

    suspend fun selectAudioTrack(track: AudioTrack) {
        val target = activeTarget ?: return
        val current = _state.value as? CastState.Playing ?: return
        if (activeDevice?.protocol == CastProtocol.DLNA) return

        detectionRepository.selectAudioTrack(current.source.id, track.id)

        val switchedDirectly = target.selectAudioTrack(track.id)
        if (switchedDirectly) {
            _state.value = current.copy(activeAudioTrackId = track.id)
            return
        }

        // Routed HLS fallback: rewrite master playlist default audio group & reload at current position.
        if (current.source.type == SourceType.HLS) {
            _state.value = current.copy(
                isSwitchingAudio = true,
                activeAudioTrackId = track.id
            )
            loadAttemptInternal(
                source = current.source.copy(selectedAudioTrackId = track.id),
                route = CastRoute.VIA_PHONE,
                startPositionMs = current.positionMs,
                selectedAudioOverride = track
            )
        }
    }

    suspend fun addLocalSubtitleAndSelect(uri: android.net.Uri, label: String, isSrt: Boolean): Subtitle? {
        val current = _state.value as? CastState.Playing ?: return null
        val wifiIp = NetworkUtils.findLocalWifiIp(context) ?: return null
        ProxyService.start(context)
        val baseUrl = proxyServer.ensureStarted(wifiIp)
        val subToken = proxyServer.registerLocalFile(
            uri = uri,
            mimeType = "text/vtt",
            convertSrtToVtt = isSrt
        )
        val proxyUrl = "$baseUrl/f/$subToken"
        val sub = Subtitle(url = proxyUrl, language = label, format = "vtt")
        currentSubtitles = currentSubtitles + sub
        loadAttemptInternal(
            source = current.source.copy(subtitles = current.source.subtitles + sub),
            route = activeRoute,
            startPositionMs = current.positionMs,
            selectedAudioOverride = null
        )
        selectSubtitle(proxyUrl)
        return sub
    }

    suspend fun updateSubtitleStyle(style: com.tvcaster.app.data.SubtitleStyleSettings) {
        activeTarget?.updateSubtitleStyle(style)
    }

    fun getCurrentSubtitles(): List<Subtitle> = currentSubtitles

    suspend fun play() {
        activeTarget?.play()
        val current = _state.value
        if (current is CastState.Playing) {
            _state.value = current.copy(isPaused = false)
        }
    }

    suspend fun pause() {
        activeTarget?.pause()
        val current = _state.value
        if (current is CastState.Playing) {
            _state.value = current.copy(isPaused = true)
        }
    }

    suspend fun seek(positionMs: Long) {
        val targetPos = positionMs.coerceAtLeast(0L)
        activeTarget?.seek(targetPos)
        val current = _state.value
        if (current is CastState.Playing) {
            _state.value = current.copy(positionMs = targetPos)
        }
    }

    suspend fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        activeTarget?.setVolume(clamped)
        val current = _state.value
        if (current is CastState.Playing) {
            _state.value = current.copy(volume = clamped)
        }
    }

    suspend fun selectSubtitle(subtitleUrl: String?) {
        activeSubtitleUrl = subtitleUrl
        activeTarget?.selectSubtitle(subtitleUrl)
        val current = _state.value
        if (current is CastState.Playing) {
            _state.value = current.copy(activeSubtitleUrl = subtitleUrl)
        }
    }

    suspend fun stop() {
        fallbackController.cancel()
        runCatching { activeTarget?.stop() }
        cleanupAfterDisconnect()
    }

    private suspend fun cleanupAfterDisconnect() {
        activeDevice = null
        activeTarget = null
        activeRoute = CastRoute.DIRECT
        activeSubtitleUrl = null
        currentSubtitles = emptyList()
        proxyServer.stop()
        ProxyService.stop(context)
        _state.value = CastState.Disconnected
    }

    companion object {
        fun shouldRecommendPhoneRouting(source: Source): Boolean {
            return source.headers.referer.isNotBlank() ||
                source.headers.cookie.isNotBlank() ||
                source.type == SourceType.HLS ||
                source.type == SourceType.DASH ||
                source.subtitles.isNotEmpty()
        }
    }
}
