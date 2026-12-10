package com.tvcaster.app.cast

import android.content.Context
import android.graphics.Color
import androidx.core.net.toUri
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.TextTrackStyle
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.tvcaster.app.data.SubtitleStyleSettings
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.util.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class GoogleCastTarget(context: Context) : CastTarget {

    private val appContext = context.applicationContext
    private val mediaRouter by lazy { MediaRouter.getInstance(appContext) }
    private val routeSelector = MediaRouteSelector.Builder()
        .addControlCategory(
            CastMediaControlIntent.categoryForCast(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            )
        )
        .build()

    private val routesById = ConcurrentHashMap<String, MediaRouter.RouteInfo>()

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    override val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _events = MutableSharedFlow<CastTargetEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<CastTargetEvent> = _events.asSharedFlow()

    private var castContext: CastContext? = null
    private var sessionManager: SessionManager? = null
    private var activeSession: CastSession? = null
    private var activeRemoteClient: RemoteMediaClient? = null
    private var currentSource: Source? = null
    private var currentTextTrackIdsByUrl: Map<String, Long> = emptyMap()
    private var activeSubtitleTrackId: Long? = null
    private var activeAudioTrackId: Long? = null
    private var pendingConnect: CompletableDeferred<CastSession>? = null
    private var discoveryRegistered = false
    private var sessionListenerRegistered = false
    private var lastReportedPlayerState = MediaStatus.PLAYER_STATE_UNKNOWN

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }
    }

    private val progressListener = RemoteMediaClient.ProgressListener { progressMs, durationMs ->
        val client = activeRemoteClient ?: return@ProgressListener
        emitPlaybackSnapshot(client, progressMs, durationMs)
    }

    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = activeRemoteClient ?: return
            val status = client.mediaStatus ?: return
            val playerState = status.playerState
            val idleReason = status.idleReason

            if (playerState == MediaStatus.PLAYER_STATE_IDLE) {
                when (idleReason) {
                    MediaStatus.IDLE_REASON_FINISHED -> {
                        if (lastReportedPlayerState != MediaStatus.PLAYER_STATE_IDLE) {
                            _events.tryEmit(CastTargetEvent.PlaybackEnded(currentSource))
                        }
                    }
                    MediaStatus.IDLE_REASON_ERROR -> {
                        val failed = currentSource
                        _events.tryEmit(
                            CastTargetEvent.PlaybackError(
                                message = "TV could not play this video directly",
                                kind = CastErrorKind.FORMAT_UNSUPPORTED,
                                source = failed
                            )
                        )
                    }
                }
            } else {
                emitPlaybackSnapshot(
                    client,
                    client.approximateStreamPosition,
                    client.streamDuration
                )
            }
            lastReportedPlayerState = playerState
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            attachSession(session)
            pendingConnect?.complete(session)
            pendingConnect = null
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            val msg = "Could not connect to TV (Cast error $error)"
            pendingConnect?.completeExceptionally(IllegalStateException(msg))
            pendingConnect = null
            _events.tryEmit(CastTargetEvent.PlaybackError(msg, CastErrorKind.TV_NOT_FOUND, currentSource))
        }

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionEnded(session: CastSession, error: Int) {
            detachSession()
            _events.tryEmit(CastTargetEvent.Disconnected)
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            attachSession(session)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            detachSession()
            _events.tryEmit(CastTargetEvent.Disconnected)
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    private fun emitPlaybackSnapshot(
        client: RemoteMediaClient,
        progressMs: Long,
        durationMs: Long
    ) {
        val status = client.mediaStatus
        val playerState = status?.playerState ?: MediaStatus.PLAYER_STATE_UNKNOWN
        val isPaused = playerState == MediaStatus.PLAYER_STATE_PAUSED
        val isBuffering = playerState == MediaStatus.PLAYER_STATE_BUFFERING ||
            playerState == MediaStatus.PLAYER_STATE_LOADING
        val vol = activeSession?.volume?.toFloat() ?: 1f

        val mediaTracks = client.mediaInfo?.mediaTracks.orEmpty()
        val activeIds = status?.activeTrackIds?.toSet().orEmpty()
        val receiverAudioTracks = mediaTracks
            .filter { it.type == MediaTrack.TYPE_AUDIO }
            .map { tr ->
                AudioTrack(
                    id = tr.id.toString(),
                    label = tr.name?.takeIf { it.isNotBlank() }
                        ?: tr.language?.uppercase()
                        ?: "Audio ${tr.id}",
                    language = tr.language.orEmpty(),
                    isDefault = tr.id in activeIds
                )
            }
        val activeAudioStr = receiverAudioTracks.firstOrNull { it.id.toLongOrNull() in activeIds }?.id
            ?: activeAudioTrackId?.toString()
            ?: currentSource?.selectedAudioTrackId

        val combinedAudio = receiverAudioTracks.ifEmpty { currentSource?.audioTracks.orEmpty() }

        _events.tryEmit(
            CastTargetEvent.PlaybackUpdated(
                source = currentSource,
                positionMs = progressMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                isPaused = isPaused,
                isBuffering = isBuffering,
                volume = vol,
                audioTracks = combinedAudio,
                activeAudioTrackId = activeAudioStr
            )
        )
    }

    suspend fun ensureInitialized() {
        withContext(Dispatchers.Main.immediate) {
            if (castContext == null) {
                castContext = runCatching { CastContext.getSharedInstance(appContext) }
                    .onFailure { Logger.w("GoogleCastTarget", "CastContext unavailable", it) }
                    .getOrNull()
                sessionManager = castContext?.sessionManager
            }
            val sm = sessionManager
            if (sm != null && !sessionListenerRegistered) {
                sm.addSessionManagerListener(sessionListener, CastSession::class.java)
                sessionListenerRegistered = true
                sm.currentCastSession?.takeIf { it.isConnected }?.let { existing ->
                    attachSession(existing)
                }
            }
        }
    }

    override suspend fun startDiscovery() {
        ensureInitialized()
        withContext(Dispatchers.Main.immediate) {
            if (!discoveryRegistered) {
                mediaRouter.addCallback(
                    routeSelector,
                    routerCallback,
                    MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or
                        MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
                )
                discoveryRegistered = true
            }
            refreshRoutes(mediaRouter)
        }
    }

    override suspend fun stopDiscovery() {
        withContext(Dispatchers.Main.immediate) {
            if (discoveryRegistered) {
                mediaRouter.removeCallback(routerCallback)
                discoveryRegistered = false
            }
        }
    }

    override suspend fun connect(device: CastDevice) {
        ensureInitialized()
        val deferred: CompletableDeferred<CastSession>? = withContext(Dispatchers.Main.immediate) {
            val route = routesById[device.id]
            val existing = sessionManager?.currentCastSession
            if (existing != null && existing.isConnected && route?.isSelected == true) {
                attachSession(existing)
                return@withContext null
            }
            val targetRoute = route
                ?: throw IllegalStateException("TV is no longer reachable on Wi-Fi")

            val newDeferred = CompletableDeferred<CastSession>()
            pendingConnect?.cancel()
            pendingConnect = newDeferred
            mediaRouter.selectRoute(targetRoute)
            newDeferred
        }

        if (deferred != null) {
            withTimeout(15_000L) {
                deferred.await()
            }
        }
    }

    override suspend fun loadSource(source: Source, routeViaPhone: Boolean) {
        val contentType = contentTypeFor(source.type)
        val vttSubtitles = source.subtitles.filter {
            it.format.equals("vtt", ignoreCase = true) ||
                it.url.contains(".vtt", ignoreCase = true)
        }
        loadPrepared(
            PreparedCastMedia(
                source = source,
                streamUrl = source.url,
                contentType = contentType,
                subtitles = vttSubtitles,
                route = if (routeViaPhone) CastRoute.VIA_PHONE else CastRoute.DIRECT
            )
        )
    }

    override suspend fun loadPrepared(media: PreparedCastMedia) {
        val client = withContext(Dispatchers.Main.immediate) {
            val session = activeSession ?: sessionManager?.currentCastSession
            if (session != null && activeSession !== session) {
                attachSession(session)
            }
            activeRemoteClient ?: session?.remoteMediaClient
        } ?: throw IllegalStateException("No active Google Cast session")

        currentSource = media.source
        lastReportedPlayerState = MediaStatus.PLAYER_STATE_UNKNOWN
        activeSubtitleTrackId = null

        val subtitleTracks = media.subtitles.mapIndexedNotNull { idx, sub ->
            if (!sub.format.equals("vtt", ignoreCase = true) &&
                !sub.url.contains(".vtt", ignoreCase = true)
            ) {
                return@mapIndexedNotNull null
            }
            val trackId = (idx + 1).toLong()
            MediaTrack.Builder(trackId, MediaTrack.TYPE_TEXT)
                .setName(sub.language.ifBlank { "Subtitle ${idx + 1}" })
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(sub.url)
                .setContentType("text/vtt")
                .setLanguage(sub.language.take(2).lowercase().ifBlank { "en" })
                .build()
        }
        currentTextTrackIdsByUrl = media.subtitles.mapIndexed { idx, sub ->
            sub.url to (idx + 1).toLong()
        }.toMap()

        val activeIds = mutableListOf<Long>()
        val chosenAudioId = media.initialAudioTrack?.id?.toLongOrNull()
        activeAudioTrackId = chosenAudioId
        if (chosenAudioId != null) {
            activeIds.add(chosenAudioId)
        }

        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.source.title.ifBlank { "Video" })
            media.source.posterUrl?.takeIf { it.isNotBlank() }?.let { poster ->
                addImage(WebImage(poster.toUri()))
            }
        }

        val streamType = if (media.isLive) {
            MediaInfo.STREAM_TYPE_LIVE
        } else {
            MediaInfo.STREAM_TYPE_BUFFERED
        }

        val mediaInfo = MediaInfo.Builder(media.streamUrl)
            .setStreamType(streamType)
            .setContentType(media.contentType)
            .setMetadata(metadata)
            .apply {
                if (subtitleTracks.isNotEmpty()) setMediaTracks(subtitleTracks)
                media.subtitleStyle?.let { setTextTrackStyle(toCastTextTrackStyle(it)) }
            }
            .build()

        val loadRequest = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .setCurrentTime(media.startPositionMs.coerceAtLeast(0L))
            .apply {
                if (activeIds.isNotEmpty()) {
                    setActiveTrackIds(activeIds.toLongArray())
                }
            }
            .build()

        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { cont ->
                val pending = client.load(loadRequest)
                pending.setResultCallback { result ->
                    if (!cont.isActive) return@setResultCallback
                    if (result.status.isSuccess) {
                        cont.resume(Unit)
                    } else {
                        val code = result.status.statusCode
                        val msg = result.status.statusMessage ?: "Receiver rejected stream ($code)"
                        cont.resumeWithException(IllegalStateException(msg))
                    }
                }
            }
        }
    }

    override suspend fun play() {
        withContext(Dispatchers.Main.immediate) {
            activeRemoteClient?.play()
        }
    }

    override suspend fun pause() {
        withContext(Dispatchers.Main.immediate) {
            activeRemoteClient?.pause()
        }
    }

    override suspend fun seek(positionMs: Long) {
        withContext(Dispatchers.Main.immediate) {
            val options = MediaSeekOptions.Builder()
                .setPosition(positionMs.coerceAtLeast(0L))
                .build()
            activeRemoteClient?.seek(options)
        }
    }

    override suspend fun setVolume(volume: Float) {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                activeSession?.volume = volume.coerceIn(0f, 1f).toDouble()
            }
        }
    }

    override suspend fun selectSubtitle(subtitleUrl: String?) {
        withContext(Dispatchers.Main.immediate) {
            val client = activeRemoteClient ?: return@withContext
            val subId = if (subtitleUrl.isNullOrBlank()) null else currentTextTrackIdsByUrl[subtitleUrl]
            activeSubtitleTrackId = subId
            val ids = buildList {
                subId?.let { add(it) }
                activeAudioTrackId?.let { add(it) }
            }.toLongArray()
            client.setActiveMediaTracks(ids)
        }
    }

    override suspend fun selectAudioTrack(trackId: String): Boolean {
        val numericId = trackId.toLongOrNull() ?: return false
        return withContext(Dispatchers.Main.immediate) {
            val client = activeRemoteClient ?: return@withContext false
            val mediaTracks = client.mediaInfo?.mediaTracks.orEmpty()
            val hasReceiverTrack = mediaTracks.any { it.type == MediaTrack.TYPE_AUDIO && it.id == numericId }
            if (!hasReceiverTrack) return@withContext false

            activeAudioTrackId = numericId
            val ids = buildList {
                add(numericId)
                activeSubtitleTrackId?.let { add(it) }
            }.toLongArray()

            withTimeoutOrNull(4_000L) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    client.setActiveMediaTracks(ids).setResultCallback { result ->
                        if (cont.isActive) cont.resume(result.status.isSuccess)
                    }
                }
            } ?: false
        }
    }

    override suspend fun updateSubtitleStyle(style: SubtitleStyleSettings) {
        withContext(Dispatchers.Main.immediate) {
            activeRemoteClient?.setTextTrackStyle(toCastTextTrackStyle(style))
        }
    }

    override suspend fun stop() {
        withContext(Dispatchers.Main.immediate) {
            runCatching { activeRemoteClient?.stop() }
            runCatching { sessionManager?.endCurrentSession(true) }
            detachSession()
        }
    }

    private fun toCastTextTrackStyle(style: SubtitleStyleSettings): TextTrackStyle {
        return TextTrackStyle.fromSystemSettings(appContext).apply {
            fontScale = style.fontScale
            foregroundColor = style.textColor
            backgroundColor = style.backgroundColor
            edgeType = when (style.edgeType) {
                0 -> TextTrackStyle.EDGE_TYPE_NONE
                2 -> TextTrackStyle.EDGE_TYPE_DROP_SHADOW
                else -> TextTrackStyle.EDGE_TYPE_OUTLINE
            }
            edgeColor = Color.BLACK
        }
    }

    private fun refreshRoutes(router: MediaRouter) {
        val matching = router.routes.filter { route ->
            !route.isDefault && route.isEnabled && route.matchesSelector(routeSelector)
        }
        routesById.clear()
        val mapped = matching.map { route ->
            routesById[route.id] = route
            CastDevice(
                id = route.id,
                name = route.name,
                protocol = CastProtocol.GOOGLE_CAST
            )
        }
        _devices.value = mapped
    }

    private fun attachSession(session: CastSession) {
        if (activeSession === session && activeRemoteClient != null) return
        detachListenersOnly()
        activeSession = session
        val client = session.remoteMediaClient
        activeRemoteClient = client
        client?.registerCallback(mediaCallback)
        client?.addProgressListener(progressListener, 1_000L)

        val castDev = session.castDevice
        val device = CastDevice(
            id = castDev?.deviceId ?: "cast_active",
            name = castDev?.friendlyName ?: "Google Cast TV",
            protocol = CastProtocol.GOOGLE_CAST
        )
        _events.tryEmit(CastTargetEvent.Connected(device))
    }

    private fun detachListenersOnly() {
        activeRemoteClient?.unregisterCallback(mediaCallback)
        activeRemoteClient?.removeProgressListener(progressListener)
        activeRemoteClient = null
    }

    private fun detachSession() {
        detachListenersOnly()
        activeSession = null
        currentSource = null
        currentTextTrackIdsByUrl = emptyMap()
        activeSubtitleTrackId = null
        activeAudioTrackId = null
        lastReportedPlayerState = MediaStatus.PLAYER_STATE_UNKNOWN
    }

    companion object {
        fun contentTypeFor(type: SourceType): String = when (type) {
            SourceType.MP4 -> "video/mp4"
            SourceType.WEBM -> "video/webm"
            SourceType.HLS -> "application/x-mpegURL"
            SourceType.DASH -> "application/dash+xml"
        }
    }
}
