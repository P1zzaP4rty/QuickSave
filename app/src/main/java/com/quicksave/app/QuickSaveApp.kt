package com.quicksave.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.quicksave.app.data.AppSettings
import com.quicksave.app.data.DownloadHistoryStore
import com.quicksave.app.worker.YtDlpUpdateWorker
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class QuickSaveApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val ytDlpReady = CompletableDeferred<Boolean>()

    lateinit var settings: AppSettings
        private set
    lateinit var historyStore: DownloadHistoryStore
        private set

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        historyStore = DownloadHistoryStore(this)
        createNotificationChannels()

        appScope.launch {
            try {
                YoutubeDL.getInstance().init(this@QuickSaveApp)
                FFmpeg.getInstance().init(this@QuickSaveApp)
                val ver = YoutubeDL.getInstance().version(this@QuickSaveApp)
                settings.setYtDlpVersion(ver)
                ytDlpReady.complete(true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize youtubedl-android", e)
                ytDlpReady.complete(false)
            }
        }

        scheduleAutoUpdate()
    }

    private fun scheduleAutoUpdate() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodic = PeriodicWorkRequestBuilder<YtDlpUpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()

        val wm = WorkManager.getInstance(this)
        wm.enqueueUniquePeriodicWork(
            "ytdlp_auto_update",
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )

        val currentSettings = settings.state.value
        val oneDayMs = TimeUnit.DAYS.toMillis(1)
        if (currentSettings.autoUpdateYtDlp &&
            System.currentTimeMillis() - currentSettings.lastYtDlpUpdateMs > oneDayMs
        ) {
            val immediate = OneTimeWorkRequestBuilder<YtDlpUpdateWorker>()
                .setConstraints(constraints)
                .build()
            wm.enqueue(immediate)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows download and compression progress"
            }
            val doneChannel = NotificationChannel(
                CHANNEL_DONE,
                "Completed & Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a video is saved or needs attention"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }

    companion object {
        private const val TAG = "QuickSaveApp"
        const val CHANNEL_PROGRESS = "quicksave_progress"
        const val CHANNEL_DONE = "quicksave_done"
    }
}
