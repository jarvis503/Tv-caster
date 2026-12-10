package com.tvcaster.app.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.tvcaster.app.MainActivity
import com.tvcaster.app.R
import com.tvcaster.app.TVCasterApp
import com.tvcaster.app.cast.CastState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ProxyService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private lateinit var mediaSession: MediaSessionCompat
    private var stateObserverJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireLocks()
        initMediaSession()
        observeCastState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as TVCasterApp).container

        when (intent?.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> {
                serviceScope.launch {
                    val state = container.castManager.state.value
                    if (state is CastState.Playing && !state.isPaused) {
                        container.castManager.pause()
                    } else {
                        container.castManager.play()
                    }
                }
            }
            ACTION_STOP -> {
                serviceScope.launch {
                    container.castManager.stop()
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification(container.castManager.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep routed casting alive when the user swipes the app from Recents until Stop is tapped.
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stateObserverJob?.cancel()
        serviceScope.cancel()
        releaseLocks()
        if (::mediaSession.isInitialized) {
            mediaSession.isActive = false
            mediaSession.release()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun initMediaSession() {
        val container = (application as TVCasterApp).container
        mediaSession = MediaSessionCompat(this, "TVCasterProxyMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    serviceScope.launch { container.castManager.play() }
                }

                override fun onPause() {
                    serviceScope.launch { container.castManager.pause() }
                }

                override fun onSeekTo(pos: Long) {
                    serviceScope.launch { container.castManager.seek(pos) }
                }

                override fun onStop() {
                    serviceScope.launch { container.castManager.stop() }
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    private fun observeCastState() {
        val container = (application as TVCasterApp).container
        val manager = getSystemService(NotificationManager::class.java)
        stateObserverJob = serviceScope.launch {
            container.castManager.state.collect { state ->
                updateMediaSession(state)
                manager?.notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    private fun updateMediaSession(state: CastState) {
        if (!::mediaSession.isInitialized) return
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_STOP

        when (state) {
            is CastState.Playing -> {
                val pbState = when {
                    state.isBuffering -> PlaybackStateCompat.STATE_BUFFERING
                    state.isPaused -> PlaybackStateCompat.STATE_PAUSED
                    else -> PlaybackStateCompat.STATE_PLAYING
                }
                mediaSession.setPlaybackState(
                    PlaybackStateCompat.Builder()
                        .setState(pbState, state.positionMs, if (state.isPaused) 0f else 1f)
                        .setActions(actions)
                        .build()
                )
                mediaSession.setMetadata(
                    MediaMetadataCompat.Builder()
                        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.source.title.ifBlank { "Casting video" })
                        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "TV Caster · ${state.route.label}")
                        .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs)
                        .build()
                )
            }
            is CastState.Connected -> {
                mediaSession.setPlaybackState(
                    PlaybackStateCompat.Builder()
                        .setState(PlaybackStateCompat.STATE_CONNECTING, 0L, 0f)
                        .setActions(PlaybackStateCompat.ACTION_STOP)
                        .build()
                )
                mediaSession.setMetadata(
                    MediaMetadataCompat.Builder()
                        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Connected to ${state.device.name}")
                        .build()
                )
            }
            else -> {
                mediaSession.setPlaybackState(
                    PlaybackStateCompat.Builder()
                        .setState(PlaybackStateCompat.STATE_NONE, 0L, 0f)
                        .setActions(PlaybackStateCompat.ACTION_STOP)
                        .build()
                )
            }
        }
    }

    private fun buildNotification(state: CastState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = Intent(this, ProxyService::class.java).apply {
            action = ACTION_TOGGLE_PLAY_PAUSE
        }
        val togglePending = PendingIntent.getService(
            this,
            1,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ProxyService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isPaused = (state as? CastState.Playing)?.isPaused == true
        val title = when (state) {
            is CastState.Playing -> state.source.title.ifBlank { "Casting video" }
            is CastState.Connected -> "Connected to ${state.device.name}"
            else -> "Routing cast stream"
        }
        val subtitle = when (state) {
            is CastState.Playing -> if (state.isBuffering) "Buffering · ${state.route.label}" else state.route.label
            else -> "TV Caster proxy active"
        }

        val playPauseAction = NotificationCompat.Action(
            if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
            if (isPaused) "Play" else "Pause",
            togglePending
        )
        val stopAction = NotificationCompat.Action(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Stop",
            stopPending
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_cast)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(playPauseAction)
            .addAction(stopAction)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    private fun acquireLocks() {
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TVCaster::CastProxyWakeLock")?.apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }

        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "TVCaster::CastProxyWifiLock")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wakeLock = null
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TV Caster Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls for active phone-routed TV casting"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "tvcaster_cast_playback"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_TOGGLE_PLAY_PAUSE = "com.tvcaster.app.action.TOGGLE_PLAY_PAUSE"
        private const val ACTION_STOP = "com.tvcaster.app.action.STOP_PROXY"

        fun start(context: Context) {
            val intent = Intent(context, ProxyService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ProxyService::class.java))
        }
    }
}
