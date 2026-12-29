package com.quicksave.app.worker

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.quicksave.app.InstagramLoginActivity
import com.quicksave.app.MainActivity
import com.quicksave.app.QuickSaveApp
import com.quicksave.app.R
import com.quicksave.app.data.AudioQualityPreset
import com.quicksave.app.data.DownloadMediaType
import com.quicksave.app.data.DownloadRecord
import com.quicksave.app.data.DownloadStatus
import com.quicksave.app.util.CookieStore
import com.quicksave.app.util.MediaStoreSaver
import com.quicksave.app.util.UrlExtractor
import com.quicksave.app.util.VideoCompressor
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val nm = appContext.getSystemService(NotificationManager::class.java)
    private val notifId = id.hashCode()

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL)?.trim().orEmpty()
        if (url.isBlank()) return Result.failure()

        val app = applicationContext as QuickSaveApp
        val recordId = inputData.getString(KEY_RECORD_ID) ?: UUID.randomUUID().toString()
        val forceUseCookies = inputData.getBoolean(KEY_FORCE_USE_COOKIES, false)
        val source = UrlExtractor.detectSource(url)
        val settings = app.settings.state.value
        val isAudio = settings.downloadMediaType == DownloadMediaType.AUDIO
        val cookieStore = CookieStore(applicationContext)

        val initialRecord = app.historyStore.getById(recordId)?.copy(
            status = DownloadStatus.DOWNLOADING,
            errorMessage = null,
            workId = id.toString()
        ) ?: DownloadRecord(
            id = recordId,
            url = url,
            source = source,
            title = url,
            status = DownloadStatus.DOWNLOADING,
            workId = id.toString()
        )
        if (isCancelled(app, recordId)) {
            handleCancelled(app, recordId, initialRecord)
            return Result.failure()
        }
        app.historyStore.upsert(initialRecord)

        setForeground(createProgressForeground("Downloading from $source...", 0, indeterminate = true))

        val tempDir = File(applicationContext.cacheDir, "dl_$id").apply { mkdirs() }
        try {
            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

            val ready = app.ytDlpReady.await()
            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")
            if (!ready) {
                val failed = initialRecord.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = "yt-dlp engine failed to initialize",
                    workId = null
                )
                app.historyStore.upsert(failed)
                postErrorNotification("QuickSave failed", "yt-dlp failed to initialize")
                return Result.failure()
            }

            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

            val useCookiesFirst = forceUseCookies && cookieStore.hasInstagramCookies()
            try {
                executeYtDlpSuspend(
                    url = url,
                    tempDir = tempDir,
                    formatSelector = settings.qualityPreset.formatSelector,
                    isAudio = isAudio,
                    audioPreset = settings.audioQualityPreset,
                    cookiesFile = if (useCookiesFirst) cookieStore.getCookieFile() else null,
                    source = source
                )
            } catch (e: YoutubeDLException) {
                if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

                val errMsg = e.message.orEmpty()
                val isIgAuth = UrlExtractor.isInstagramUrl(url) &&
                    UrlExtractor.isInstagramAuthError(errMsg)

                if (isIgAuth && !useCookiesFirst && settings.saveInstagramCookies && cookieStore.hasInstagramCookies()) {
                    try {
                        executeYtDlpSuspend(
                            url = url,
                            tempDir = tempDir,
                            formatSelector = settings.qualityPreset.formatSelector,
                            isAudio = isAudio,
                            audioPreset = settings.audioQualityPreset,
                            cookiesFile = cookieStore.getCookieFile(),
                            source = source
                        )
                    } catch (retryErr: YoutubeDLException) {
                        if (isCancelled(app, recordId)) throw CancellationException("Cancelled")
                        if (UrlExtractor.isInstagramAuthError(retryErr.message)) {
                            cookieStore.clearInstagramCookies()
                            app.historyStore.upsert(
                                initialRecord.copy(
                                    status = DownloadStatus.NEEDS_INSTAGRAM_LOGIN,
                                    errorMessage = "Instagram session cookie expired — please sign in again",
                                    workId = null
                                )
                            )
                            postInstagramLoginNotification(url, recordId, cookieExpired = true)
                            return Result.failure()
                        } else {
                            throw retryErr
                        }
                    }
                } else if (isIgAuth) {
                    val cookieExpired = useCookiesFirst && settings.saveInstagramCookies
                    if (useCookiesFirst) {
                        cookieStore.clearInstagramCookies()
                    }
                    app.historyStore.upsert(
                        initialRecord.copy(
                            status = DownloadStatus.NEEDS_INSTAGRAM_LOGIN,
                            errorMessage = if (cookieExpired) {
                                "Instagram session cookie expired — please sign in again"
                            } else {
                                "Instagram requires sign-in (rate-limited or private post)"
                            },
                            workId = null
                        )
                    )
                    postInstagramLoginNotification(url, recordId, cookieExpired = cookieExpired)
                    return Result.failure()
                } else {
                    throw e
                }
            }

            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

            val downloadedFile = findLargestMediaFile(
                dir = tempDir,
                isAudio = isAudio,
                preferredExt = settings.audioQualityPreset.fileExtension
            ) ?: throw IllegalStateException(
                if (isAudio) "No audio file was produced by yt-dlp" else "No video file was produced by yt-dlp"
            )

            var finalFile = downloadedFile
            if (!isAudio &&
                settings.autoCompressUnder8Mb &&
                downloadedFile.length() > VideoCompressor.SKIP_THRESHOLD_BYTES
            ) {
                if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

                app.historyStore.upsert(
                    initialRecord.copy(
                        title = downloadedFile.nameWithoutExtension,
                        status = DownloadStatus.COMPRESSING,
                        workId = id.toString()
                    )
                )
                setForeground(
                    createProgressForeground("Compressing to < 8 MB...", 0, indeterminate = false)
                )
                val compressedOut = File(tempDir, "compressed_${downloadedFile.nameWithoutExtension}.mp4")
                finalFile = VideoCompressor.compressUnder8Mb(
                    context = applicationContext,
                    inputFile = downloadedFile,
                    outputFile = compressedOut
                ) { pct ->
                    if (!isStopped) {
                        nm.notify(
                            notifId,
                            buildProgressNotification("Compressing to < 8 MB...", pct, indeterminate = false)
                        )
                    }
                }
            }

            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

            val outputMime = if (isAudio) settings.audioQualityPreset.mimeType else "video/mp4"
            val outputExt = if (isAudio) {
                downloadedFile.extension.lowercase().ifBlank { settings.audioQualityPreset.fileExtension }
            } else {
                "mp4"
            }

            val savedUri = MediaStoreSaver.saveToDownloads(
                context = applicationContext,
                sourceFile = finalFile,
                desiredFilename = downloadedFile.name,
                customTreeUri = settings.saveFolderUri,
                mimeType = outputMime,
                extension = outputExt
            )
            val finalSize = finalFile.length()

            app.historyStore.upsert(
                initialRecord.copy(
                    title = downloadedFile.nameWithoutExtension,
                    status = DownloadStatus.COMPLETED,
                    fileUri = savedUri.toString(),
                    fileSizeBytes = finalSize,
                    errorMessage = null,
                    workId = null,
                    mimeType = outputMime
                )
            )

            postCompletedNotification(
                downloadedFile.nameWithoutExtension,
                savedUri,
                finalSize,
                settings.saveFolderLabel,
                outputMime
            )
            return Result.success()
        } catch (e: CancellationException) {
            handleCancelled(app, recordId, initialRecord)
            throw e
        } catch (e: Exception) {
            if (isCancelled(app, recordId)) {
                handleCancelled(app, recordId, initialRecord)
                return Result.failure()
            }
            Log.e(TAG, "Download failed for $url", e)
            val msg = e.message?.take(200) ?: "Download failed"
            app.historyStore.upsert(
                initialRecord.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = msg,
                    workId = null
                )
            )
            postErrorNotification("Download failed ($source)", msg)
            return Result.failure()
        } finally {
            if (!settings.saveInstagramCookies && forceUseCookies) {
                cookieStore.clearInstagramCookies()
            }
            tempDir.deleteRecursively()
        }
    }

    private fun isCancelled(app: QuickSaveApp, recordId: String): Boolean =
        isStopped || app.historyStore.getById(recordId)?.status == DownloadStatus.CANCELLED

    private fun handleCancelled(app: QuickSaveApp, recordId: String, initialRecord: DownloadRecord) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(id.toString()) }
        app.historyStore.upsert(
            (app.historyStore.getById(recordId) ?: initialRecord).copy(
                status = DownloadStatus.CANCELLED,
                errorMessage = null,
                workId = null
            )
        )
        nm.cancel(notifId)
    }

    private suspend fun executeYtDlpSuspend(
        url: String,
        tempDir: File,
        formatSelector: String,
        isAudio: Boolean,
        audioPreset: AudioQualityPreset,
        cookiesFile: File?,
        source: String
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val processId = id.toString()
        cont.invokeOnCancellation {
            runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
        }
        val thread = Thread({
            try {
                executeYtDlp(
                    url = url,
                    tempDir = tempDir,
                    formatSelector = formatSelector,
                    isAudio = isAudio,
                    audioPreset = audioPreset,
                    cookiesFile = cookiesFile,
                    source = source
                )
                if (cont.isActive) cont.resume(Unit)
            } catch (t: Throwable) {
                if (cont.isActive) cont.resumeWithException(t)
            }
        }, "ytdlp-$processId").apply {
            isDaemon = true
        }
        thread.start()
    }

    private fun executeYtDlp(
        url: String,
        tempDir: File,
        formatSelector: String,
        isAudio: Boolean,
        audioPreset: AudioQualityPreset,
        cookiesFile: File?,
        source: String
    ) {
        val request = YoutubeDLRequest(url).apply {
            if (isAudio) {
                addOption("-x")
                addOption("--audio-format", audioPreset.audioFormat)
                addOption("--audio-quality", audioPreset.audioQuality)
            } else {
                addOption("-f", formatSelector)
                addOption("--merge-output-format", "mp4")
            }
            addOption("--no-playlist")
            addOption("-o", "${tempDir.absolutePath}/%(title).80B [%(id)s].%(ext)s")
            if (cookiesFile != null && cookiesFile.exists()) {
                addOption("--cookies", cookiesFile.absolutePath)
            }
        }

        YoutubeDL.getInstance().execute(request, id.toString()) { progress, _, _ ->
            if (!isStopped) {
                val pct = progress.toInt().coerceIn(0, 100)
                nm.notify(
                    notifId,
                    buildProgressNotification("Downloading from $source...", pct, indeterminate = pct <= 0)
                )
            }
        }
    }

    private fun findLargestMediaFile(dir: File, isAudio: Boolean, preferredExt: String): File? {
        val files = dir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
        return if (isAudio) {
            val audioExts = setOf("mp3", "m4a", "opus", "ogg", "wav", "flac", "aac", "webm")
            val preferred = files.filter { it.extension.equals(preferredExt, ignoreCase = true) }
                .maxByOrNull { it.length() }
            preferred ?: files.filter { it.extension.lowercase() in audioExts }
                .maxByOrNull { it.length() }
        } else {
            val videoExts = setOf("mp4", "mkv", "webm", "mov")
            files.filter { it.extension.lowercase() in videoExts }
                .maxByOrNull { it.length() }
        }
    }

    private fun createProgressForeground(title: String, pct: Int, indeterminate: Boolean): ForegroundInfo {
        val notification = buildProgressNotification(title, pct, indeterminate)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun buildProgressNotification(title: String, pct: Int, indeterminate: Boolean) =
        NotificationCompat.Builder(applicationContext, QuickSaveApp.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Starting..." else "$pct%")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct, indeterminate)
            .setContentIntent(
                PendingIntent.getActivity(
                    applicationContext,
                    notifId,
                    Intent(applicationContext, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
            )
            .build()

    private fun postCompletedNotification(
        title: String,
        uri: Uri,
        sizeBytes: Long,
        folderLabel: String,
        mimeType: String
    ) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            notifId + 1,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val mb = String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
        val notification = NotificationCompat.Builder(applicationContext, QuickSaveApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Saved to $folderLabel ($mb)")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(notifId + 1, notification)
    }

    private fun postInstagramLoginNotification(
        url: String,
        recordId: String,
        cookieExpired: Boolean = false
    ) {
        val intent = Intent(applicationContext, InstagramLoginActivity::class.java).apply {
            putExtra(InstagramLoginActivity.EXTRA_PENDING_URL, url)
            putExtra(InstagramLoginActivity.EXTRA_RECORD_ID, recordId)
            putExtra(InstagramLoginActivity.EXTRA_CLEAR_WEBVIEW_COOKIES, cookieExpired)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            notifId + 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, QuickSaveApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                if (cookieExpired) "Instagram cookie expired" else "Instagram sign-in required"
            )
            .setContentText(
                if (cookieExpired) {
                    "Your saved Instagram session expired. Tap to sign in again and retry"
                } else {
                    "Tap to sign in and retry this video"
                }
            )
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(notifId + 2, notification)
    }

    private fun postErrorNotification(title: String, message: String) {
        val notification = NotificationCompat.Builder(applicationContext, QuickSaveApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(notifId + 3, notification)
    }

    companion object {
        private const val TAG = "DownloadWorker"
        const val KEY_URL = "url"
        const val KEY_RECORD_ID = "record_id"
        const val KEY_FORCE_USE_COOKIES = "force_use_cookies"

        fun enqueue(
            context: Context,
            url: String,
            recordId: String? = null,
            forceCookies: Boolean = false
        ) {
            val app = context.applicationContext as QuickSaveApp
            val resolvedRecordId = recordId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val data = Data.Builder()
                .putString(KEY_URL, url)
                .putString(KEY_RECORD_ID, resolvedRecordId)
                .putBoolean(KEY_FORCE_USE_COOKIES, forceCookies)
                .build()

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(data)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()

            val record = app.historyStore.getById(resolvedRecordId)?.copy(
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                workId = request.id.toString()
            ) ?: DownloadRecord(
                id = resolvedRecordId,
                url = url,
                source = UrlExtractor.detectSource(url),
                title = url,
                status = DownloadStatus.DOWNLOADING,
                workId = request.id.toString()
            )
            app.historyStore.upsert(record)
            WorkManager.getInstance(app).enqueue(request)
        }

        fun cancel(context: Context, record: DownloadRecord) {
            val app = context.applicationContext as QuickSaveApp
            val nm = app.getSystemService(NotificationManager::class.java)
            app.historyStore.upsert(
                record.copy(
                    status = DownloadStatus.CANCELLED,
                    errorMessage = null,
                    workId = null
                )
            )
            val workIdStr = record.workId
            if (!workIdStr.isNullOrBlank()) {
                runCatching { UUID.fromString(workIdStr) }.onSuccess { uuid ->
                    WorkManager.getInstance(app).cancelWorkById(uuid)
                    nm.cancel(uuid.hashCode())
                }
                app.appScope.launch {
                    runCatching { YoutubeDL.getInstance().destroyProcessById(workIdStr) }
                }
            }
        }
    }
}
