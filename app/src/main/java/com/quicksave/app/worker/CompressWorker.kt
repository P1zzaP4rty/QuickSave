package com.quicksave.app.worker

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.quicksave.app.MainActivity
import com.quicksave.app.QuickSaveApp
import com.quicksave.app.R
import com.quicksave.app.data.CompressionConfig
import com.quicksave.app.data.CompressionMode
import com.quicksave.app.data.CompressionQuality
import com.quicksave.app.data.DownloadRecord
import com.quicksave.app.data.DownloadStatus
import com.quicksave.app.util.MediaStoreSaver
import com.quicksave.app.util.VideoCompressor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class CompressWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val nm = appContext.getSystemService(NotificationManager::class.java)
    private val notifId = id.hashCode()

    override suspend fun doWork(): Result {
        val inputPath = inputData.getString(KEY_INPUT_PATH)?.trim().orEmpty()
        if (inputPath.isBlank()) return Result.failure()

        val inputFile = File(inputPath)
        val tempDir = inputFile.parentFile
        val app = applicationContext as QuickSaveApp
        val recordId = inputData.getString(KEY_RECORD_ID) ?: UUID.randomUUID().toString()
        val displayName = inputData.getString(KEY_DISPLAY_NAME)?.takeIf { it.isNotBlank() }
            ?: "Video_${System.currentTimeMillis()}"
        val originalSize = inputData.getLong(KEY_ORIGINAL_SIZE, inputFile.length())
        val config = CompressionConfig(
            mode = CompressionMode.fromName(inputData.getString(KEY_COMPRESS_MODE)),
            quality = CompressionQuality.fromName(inputData.getString(KEY_QUALITY_LEVEL)),
            targetMb = inputData.getInt(KEY_TARGET_MB, 8).coerceAtLeast(1)
        )

        val initialRecord = app.historyStore.getById(recordId)?.copy(
            status = DownloadStatus.COMPRESSING,
            errorMessage = null,
            workId = id.toString(),
            isCompression = true,
            originalSizeBytes = originalSize
        ) ?: DownloadRecord(
            id = recordId,
            url = inputPath,
            source = config.displayLabel,
            title = displayName,
            status = DownloadStatus.COMPRESSING,
            workId = id.toString(),
            isCompression = true,
            originalSizeBytes = originalSize
        )

        if (isCancelled(app, recordId)) {
            handleCancelled(app, recordId, initialRecord)
            return Result.failure()
        }
        app.historyStore.upsert(initialRecord)

        setForeground(
            createProgressForeground("Compressing (${config.displayLabel})...", 0, indeterminate = false)
        )

        try {
            if (!inputFile.exists() || inputFile.length() == 0L) {
                throw IllegalStateException("Source video could not be read")
            }

            val baseName = displayName.substringBeforeLast('.').ifBlank { "Video" }
            val outputFile = File(tempDir, "out_${System.currentTimeMillis()}.mp4")
            val finalFile = VideoCompressor.compress(
                context = applicationContext,
                inputFile = inputFile,
                outputFile = outputFile,
                config = config
            ) { pct ->
                if (!isStopped) {
                    nm.notify(
                        notifId,
                        buildProgressNotification(
                            "Compressing (${config.displayLabel})...",
                            pct,
                            indeterminate = false
                        )
                    )
                }
            }

            if (isCancelled(app, recordId)) throw CancellationException("Cancelled")

            val settings = app.settings.state.value
            val desiredFilename = "${baseName}_${config.filenameSuffix}.mp4"
            val savedUri = MediaStoreSaver.saveToDownloads(
                context = applicationContext,
                sourceFile = finalFile,
                desiredFilename = desiredFilename,
                customTreeUri = settings.saveFolderUri
            )
            val finalSize = finalFile.length()

            app.historyStore.upsert(
                initialRecord.copy(
                    title = desiredFilename.removeSuffix(".mp4"),
                    status = DownloadStatus.COMPLETED,
                    fileUri = savedUri.toString(),
                    fileSizeBytes = finalSize,
                    originalSizeBytes = originalSize,
                    errorMessage = null,
                    workId = null
                )
            )

            postCompletedNotification(
                title = desiredFilename.removeSuffix(".mp4"),
                uri = savedUri,
                originalBytes = originalSize,
                finalBytes = finalSize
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
            Log.e(TAG, "Compression failed for $displayName", e)
            val msg = e.message?.take(200) ?: "Compression failed"
            app.historyStore.upsert(
                initialRecord.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = msg,
                    workId = null
                )
            )
            postErrorNotification("Compression failed", msg)
            return Result.failure()
        } finally {
            tempDir?.deleteRecursively()
        }
    }

    private fun isCancelled(app: QuickSaveApp, recordId: String): Boolean =
        isStopped || app.historyStore.getById(recordId)?.status == DownloadStatus.CANCELLED

    private fun handleCancelled(app: QuickSaveApp, recordId: String, initialRecord: DownloadRecord) {
        app.historyStore.upsert(
            (app.historyStore.getById(recordId) ?: initialRecord).copy(
                status = DownloadStatus.CANCELLED,
                errorMessage = null,
                workId = null
            )
        )
        nm.cancel(notifId)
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
        originalBytes: Long,
        finalBytes: Long
    ) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            notifId + 1,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val origMb = String.format("%.1f", originalBytes / (1024.0 * 1024.0))
        val newMb = String.format("%.1f", finalBytes / (1024.0 * 1024.0))
        val notification = NotificationCompat.Builder(applicationContext, QuickSaveApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Compressed $origMb MB -> $newMb MB")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(notifId + 1, notification)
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
        private const val TAG = "CompressWorker"
        const val KEY_INPUT_PATH = "input_path"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_RECORD_ID = "record_id"
        const val KEY_ORIGINAL_SIZE = "original_size"
        const val KEY_COMPRESS_MODE = "compress_mode"
        const val KEY_QUALITY_LEVEL = "quality_level"
        const val KEY_TARGET_MB = "target_mb"

        fun stageAndEnqueueFromUri(
            context: Context,
            uri: Uri,
            config: CompressionConfig
        ) {
            val app = context.applicationContext as QuickSaveApp
            val recordId = UUID.randomUUID().toString()
            val (displayName, reportedSize) = queryUriMetadata(context, uri)
            // Open PFD synchronously on caller thread so ShareReceiverActivity can finish() safely
            val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()

            val initialRecord = DownloadRecord(
                id = recordId,
                url = uri.toString(),
                source = config.displayLabel,
                title = displayName.substringBeforeLast('.').ifBlank { displayName },
                status = DownloadStatus.COMPRESSING,
                isCompression = true,
                originalSizeBytes = reportedSize
            )
            app.historyStore.upsert(initialRecord)

            app.appScope.launch {
                val tempDir = File(app.cacheDir, "compress_$recordId").apply { mkdirs() }
                val stagedFile = File(tempDir, "input.mp4")
                try {
                    if (pfd != null) {
                        pfd.use { descriptor ->
                            FileInputStream(descriptor.fileDescriptor).use { input ->
                                FileOutputStream(stagedFile).use { output ->
                                    input.copyTo(output, bufferSize = 64 * 1024)
                                }
                            }
                        }
                    } else {
                        app.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(stagedFile).use { output ->
                                input.copyTo(output, bufferSize = 64 * 1024)
                            }
                        } ?: throw IllegalStateException("Cannot open selected video")
                    }

                    val actualSize = stagedFile.length().takeIf { it > 0L } ?: reportedSize
                    val data = Data.Builder()
                        .putString(KEY_INPUT_PATH, stagedFile.absolutePath)
                        .putString(KEY_DISPLAY_NAME, displayName)
                        .putString(KEY_RECORD_ID, recordId)
                        .putLong(KEY_ORIGINAL_SIZE, actualSize)
                        .putString(KEY_COMPRESS_MODE, config.mode.name)
                        .putString(KEY_QUALITY_LEVEL, config.quality.name)
                        .putInt(KEY_TARGET_MB, config.targetMb.coerceAtLeast(1))
                        .build()

                    val request = OneTimeWorkRequestBuilder<CompressWorker>()
                        .setInputData(data)
                        .build()

                    app.historyStore.upsert(
                        initialRecord.copy(
                            workId = request.id.toString(),
                            originalSizeBytes = actualSize
                        )
                    )
                    WorkManager.getInstance(app).enqueue(request)
                } catch (e: Exception) {
                    tempDir.deleteRecursively()
                    app.historyStore.upsert(
                        initialRecord.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = e.message?.take(200) ?: "Failed to read video",
                            workId = null
                        )
                    )
                }
            }
        }

        fun queryUriMetadata(context: Context, uri: Uri): Pair<String, Long> {
            var name: String? = null
            var size = 0L
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = cursor.getString(nameIdx)
                        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                    }
                }
            }
            val fallbackName = uri.lastPathSegment?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() } ?: "Video_${System.currentTimeMillis()}.mp4"
            return (name?.takeIf { it.isNotBlank() } ?: fallbackName) to size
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
            }
        }
    }
}
