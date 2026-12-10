package com.tvcaster.app.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tvcaster.app.MainActivity
import com.tvcaster.app.R
import com.tvcaster.app.TVCasterApp
import com.tvcaster.app.data.DownloadItemEntity
import com.tvcaster.app.data.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        observeDownloads()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as TVCasterApp).container
        val downloader = container.downloader
        val targetId = intent?.getLongExtra(EXTRA_DOWNLOAD_ID, -1L) ?: -1L

        when (intent?.action) {
            ACTION_PAUSE -> if (targetId > 0L) downloader.pause(targetId)
            ACTION_RESUME -> if (targetId > 0L) downloader.startOrResume(targetId)
            ACTION_CANCEL -> if (targetId > 0L) downloader.cancel(targetId)
        }

        val notification = buildNotification(emptyList())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun observeDownloads() {
        val container = (application as TVCasterApp).container
        val notifManager = getSystemService(NotificationManager::class.java)
        observerJob = serviceScope.launch {
            container.downloader.downloads.collect { items ->
                val active = items.filter {
                    it.status == DownloadStatus.DOWNLOADING.name || it.status == DownloadStatus.QUEUED.name
                }
                val paused = items.filter { it.status == DownloadStatus.PAUSED.name }
                if (active.isEmpty() && paused.isEmpty()) {
                    stopSelf()
                } else {
                    notifManager?.notify(NOTIFICATION_ID, buildNotification(items))
                }
            }
        }
    }

    private fun buildNotification(items: List<DownloadItemEntity>): Notification {
        val active = items.firstOrNull { it.status == DownloadStatus.DOWNLOADING.name }
            ?: items.firstOrNull { it.status == DownloadStatus.QUEUED.name }
            ?: items.firstOrNull { it.status == DownloadStatus.PAUSED.name }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = active?.title ?: "Downloading video"
        val text = when {
            active == null -> "Preparing download..."
            active.status == DownloadStatus.PAUSED.name -> "Paused (${active.progress}%)"
            active.status == DownloadStatus.QUEUED.name -> "Queued"
            else -> "${active.progress}% downloaded"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_cast)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(active?.status == DownloadStatus.DOWNLOADING.name)
            .setProgress(100, active?.progress ?: 0, active?.progress == 0)

        if (active != null) {
            if (active.status == DownloadStatus.PAUSED.name) {
                val resumePending = PendingIntent.getService(
                    this,
                    11,
                    Intent(this, DownloadService::class.java).apply {
                        action = ACTION_RESUME
                        putExtra(EXTRA_DOWNLOAD_ID, active.id)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_media_play, "Resume", resumePending)
            } else {
                val pausePending = PendingIntent.getService(
                    this,
                    12,
                    Intent(this, DownloadService::class.java).apply {
                        action = ACTION_PAUSE
                        putExtra(EXTRA_DOWNLOAD_ID, active.id)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_media_pause, "Pause", pausePending)
            }
            val cancelPending = PendingIntent.getService(
                this,
                13,
                Intent(this, DownloadService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_DOWNLOAD_ID, active.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)
        }

        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Video Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "tvcaster_downloads"
        private const val NOTIFICATION_ID = 1002
        private const val EXTRA_DOWNLOAD_ID = "download_id"
        private const val ACTION_PAUSE = "com.tvcaster.app.download.PAUSE"
        private const val ACTION_RESUME = "com.tvcaster.app.download.RESUME"
        private const val ACTION_CANCEL = "com.tvcaster.app.download.CANCEL"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }
}
