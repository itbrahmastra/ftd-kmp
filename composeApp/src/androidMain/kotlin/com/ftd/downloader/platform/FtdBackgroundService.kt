package com.ftd.downloader.platform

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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground Service keeping downloads and FFmpeg conversions active
 * even when the device screen is locked on Android 10 through Android 17 (API 37).
 */
class FtdBackgroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                onCancelRequested?.invoke()
                updateNotification(
                    title = "FTD v2",
                    content = "Cancelling after current item...",
                    progressPercent = -1,
                    includeCancel = false
                )
            }
            ACTION_STOP -> {
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "FTD v2 Processing"
                val content = intent.getStringExtra(EXTRA_CONTENT) ?: "Working in background..."
                val progress = intent.getIntExtra(EXTRA_PROGRESS, -1)
                updateNotification(title, content, progress, includeCancel = true)
            }
            else -> {
                acquireLocks()
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "FTD v2 Active"
                val content = intent?.getStringExtra(EXTRA_CONTENT) ?: "Running media task..."
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                val notification = buildNotification(title, content, progress, includeCancel = true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    // Android 15+ (API 35-37) mandatory handler for dataSync foreground service time budget
    override fun onTimeout(startId: Int, fgsType: Int) {
        onCancelRequested?.invoke()
        releaseLocks()
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        releaseLocks()
        isRunning.set(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireLocks() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FTDv2::MediaProcessingWakeLock").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
        if (wifiLock == null) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "FTDv2::MediaProcessingWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Media Downloads & Conversions",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps media downloads and FFmpeg conversions running while screen is locked"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(
        title: String,
        content: String,
        progressPercent: Int,
        includeCancel: Boolean
    ) {
        notificationManager.notify(
            NOTIFICATION_ID,
            buildNotification(title, content, progressPercent, includeCancel)
        )
    }

    private fun buildNotification(
        title: String,
        content: String,
        progressPercent: Int,
        includeCancel: Boolean
    ): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)

        if (progressPercent in 0..100) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        if (includeCancel) {
            val cancelIntent = Intent(this, FtdBackgroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPendingIntent = PendingIntent.getService(
                this,
                1,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            @Suppress("DEPRECATION")
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "ftd_media_processing"
        private const val NOTIFICATION_ID = 2002
        private const val ACTION_START = "com.ftd.downloader.action.START"
        private const val ACTION_UPDATE = "com.ftd.downloader.action.UPDATE"
        private const val ACTION_CANCEL = "com.ftd.downloader.action.CANCEL"
        private const val ACTION_STOP = "com.ftd.downloader.action.STOP"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_CONTENT = "extra_content"
        private const val EXTRA_PROGRESS = "extra_progress"

        private val isRunning = AtomicBoolean(false)
        @Volatile
        var onCancelRequested: (() -> Unit)? = null

        fun start(context: Context, title: String, content: String, onCancel: () -> Unit) {
            onCancelRequested = onCancel
            isRunning.set(true)
            val intent = Intent(context.applicationContext, FtdBackgroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CONTENT, content)
                putExtra(EXTRA_PROGRESS, -1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.applicationContext.startForegroundService(intent)
            } else {
                context.applicationContext.startService(intent)
            }
        }

        fun update(context: Context, title: String, content: String, progressPercent: Int) {
            if (!isRunning.get()) return
            val intent = Intent(context.applicationContext, FtdBackgroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CONTENT, content)
                putExtra(EXTRA_PROGRESS, progressPercent)
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun stop(context: Context) {
            isRunning.set(false)
            onCancelRequested = null
            val intent = Intent(context.applicationContext, FtdBackgroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.applicationContext.startService(intent) }
        }
    }
}
