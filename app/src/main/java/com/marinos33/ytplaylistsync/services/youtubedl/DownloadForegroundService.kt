package com.marinos33.ytplaylistsync.services.youtubedl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.marinos33.ytplaylistsync.MainActivity
import com.marinos33.ytplaylistsync.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Keeps the process and the cpu awake while [YoutubeDLService] is downloading, and shows its progress.
 * It downloads nothing by itself.
 */
@AndroidEntryPoint
class DownloadForegroundService : Service() {

    @Inject
    lateinit var youtubeDL: YoutubeDLService

    private val scope = MainScope()
    private var observer: Job? = null
    private var lastStartId = 0
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YTPlaylistSync:download")
        wakeLock.acquire(MAX_DURATION_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Android requires it after each startForegroundService, even if the download already ended
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(currentDownloads()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        if (intent?.action == ACTION_STOP) youtubeDL.stopAll()
        if (observer == null) observer = scope.launch { observeDownloads() }
        return START_NOT_STICKY
    }

    private suspend fun observeDownloads() {
        val manager = getSystemService(NotificationManager::class.java)
        combine(youtubeDL.playlistStates, youtubeDL.fileState) { _, _ -> }.conflate().collect {
            val downloads = currentDownloads()
            if (downloads.isEmpty()) {
                // ignored by Android if another start is on its way
                stopSelf(lastStartId)
            } else {
                manager.notify(NOTIFICATION_ID, notification(downloads))
            }
            // Android drops the updates of an app sending too many of them
            delay(NOTIFICATION_INTERVAL_MS)
        }
    }

    private fun currentDownloads(): List<DownloadState> =
        (youtubeDL.playlistStates.value.values + listOfNotNull(youtubeDL.fileState.value)).filter { it.isActive }

    private fun notification(downloads: List<DownloadState>): Notification {
        val running = downloads.filterIsInstance<DownloadState.Running>()
        val waiting = downloads.size - running.size
        val progress = if (running.isEmpty()) 0f else running.map { it.fraction }.average().toFloat()

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, DownloadForegroundService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_baseline_file_download_24)
            .setColor(ContextCompat.getColor(this, R.color.primary))
            .setContentTitle(resources.getQuantityString(R.plurals.downloads_running, downloads.size, downloads.size))
            .setContentText(if (waiting > 0 && running.isNotEmpty()) getString(R.string.downloads_waiting, waiting) else null)
            .setProgress(100, (progress * 100).roundToInt(), running.isEmpty())
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.stop_all), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    /** Android 15 allows 6 hours a day for this kind of service, then kills the app if it goes on. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        youtubeDL.stopAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DownloadService"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "com.marinos33.ytplaylistsync.STOP_DOWNLOADS"
        private const val NOTIFICATION_INTERVAL_MS = 500L
        private const val MAX_DURATION_MS = 6 * 60 * 60 * 1000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadForegroundService::class.java))
            } catch (e: IllegalStateException) {
                // the app went to the background in the meantime, the download goes on without protection
                Log.w(TAG, "could not start the foreground service", e)
            }
        }
    }
}
