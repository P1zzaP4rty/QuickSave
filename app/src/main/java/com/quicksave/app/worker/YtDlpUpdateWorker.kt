package com.quicksave.app.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.quicksave.app.QuickSaveApp
import com.yausername.youtubedl_android.YoutubeDL

class YtDlpUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as QuickSaveApp
        val force = inputData.getBoolean(KEY_FORCE, false)
        if (!force && !app.settings.state.value.autoUpdateYtDlp) {
            return Result.success()
        }

        val ready = app.ytDlpReady.await()
        if (!ready) return Result.retry()

        return try {
            YoutubeDL.getInstance().updateYoutubeDL(
                applicationContext,
                YoutubeDL.UpdateChannel.STABLE
            )
            val ver = YoutubeDL.getInstance().version(applicationContext)
            app.settings.recordYtDlpUpdate(ver)
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "yt-dlp update failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "YtDlpUpdateWorker"
        const val KEY_FORCE = "force_update"
    }
}
