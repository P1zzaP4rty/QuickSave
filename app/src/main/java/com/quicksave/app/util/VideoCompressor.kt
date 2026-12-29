package com.quicksave.app.util

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.quicksave.app.data.CompressionConfig
import com.quicksave.app.data.CompressionMode
import com.quicksave.app.data.CompressionQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class QualityEncodeParams(
    val mimeType: String,
    val targetBitrate: Int,
    val targetHeight: Int?
)

object VideoCompressor {
    const val TARGET_MAX_BYTES = 8L * 1024L * 1024L
    const val SKIP_THRESHOLD_BYTES = 7_900_000L

    @OptIn(UnstableApi::class)
    suspend fun compressUnder8Mb(
        context: Context,
        inputFile: File,
        outputFile: File,
        onProgress: (Int) -> Unit
    ): File = compressToTargetSize(context, inputFile, outputFile, TARGET_MAX_BYTES, onProgress)

    suspend fun compress(
        context: Context,
        inputFile: File,
        outputFile: File,
        config: CompressionConfig,
        onProgress: (Int) -> Unit
    ): File = when (config.mode) {
        CompressionMode.STORAGE_SPACE -> {
            val targetBytes = config.targetMb.coerceAtLeast(1).toLong() * 1024L * 1024L
            compressToTargetSize(context, inputFile, outputFile, targetBytes, onProgress)
        }
        CompressionMode.QUALITY -> {
            compressByQuality(context, inputFile, outputFile, config.quality, onProgress)
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun compressToTargetSize(
        context: Context,
        inputFile: File,
        outputFile: File,
        targetBytes: Long,
        onProgress: (Int) -> Unit
    ): File {
        val skipThreshold = if (targetBytes == TARGET_MAX_BYTES) {
            SKIP_THRESHOLD_BYTES
        } else {
            (targetBytes * 0.985).toLong()
        }
        if (inputFile.length() <= skipThreshold) {
            onProgress(100)
            return inputFile
        }

        val (durationMs, originalHeight, _) = readVideoMetadata(inputFile)
        val durationSec = (durationMs / 1000.0).coerceAtLeast(1.0)
        val firstPassBps = computeTargetSizeBitrate(targetBytes, durationSec)
        val firstHeight = chooseTargetHeight(firstPassBps, originalHeight)

        runTransformer(
            context = context,
            inputFile = inputFile,
            outputFile = outputFile,
            videoMimeType = MimeTypes.VIDEO_H264,
            targetBitrate = firstPassBps,
            targetHeight = firstHeight,
            onProgress = onProgress
        )

        if (outputFile.exists() && outputFile.length() <= targetBytes) {
            return outputFile
        }

        // Fallback second pass if hardware encoder overshot the target limit
        val secondPassBps = (firstPassBps * 0.65).toInt().coerceAtLeast(140_000)
        val secondHeight = lowerHeightTier(firstHeight)
        val retryFile = File(outputFile.parentFile, "retry_${outputFile.name}")
        if (retryFile.exists()) retryFile.delete()

        runTransformer(
            context = context,
            inputFile = inputFile,
            outputFile = retryFile,
            videoMimeType = MimeTypes.VIDEO_H264,
            targetBitrate = secondPassBps,
            targetHeight = secondHeight,
            onProgress = onProgress
        )

        return if (retryFile.exists() && retryFile.length() > 0L) {
            if (outputFile.exists()) outputFile.delete()
            retryFile.renameTo(outputFile)
            outputFile
        } else {
            outputFile
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun compressByQuality(
        context: Context,
        inputFile: File,
        outputFile: File,
        quality: CompressionQuality,
        onProgress: (Int) -> Unit
    ): File {
        val (durationMs, originalHeight, detectedBitrate) = readVideoMetadata(inputFile)
        val durationSec = (durationMs / 1000.0).coerceAtLeast(1.0)
        val sourceBitrateBps = detectedBitrate
            ?: ((inputFile.length() * 8.0) / durationSec).toLong().coerceAtLeast(500_000L)

        val params = computeQualityParams(quality, originalHeight, sourceBitrateBps)
        runTransformer(
            context = context,
            inputFile = inputFile,
            outputFile = outputFile,
            videoMimeType = params.mimeType,
            targetBitrate = params.targetBitrate,
            targetHeight = params.targetHeight,
            onProgress = onProgress
        )

        // Never return a larger file when aiming for lossless compression
        if (quality == CompressionQuality.LOSSLESS &&
            outputFile.exists() &&
            outputFile.length() >= inputFile.length()
        ) {
            outputFile.delete()
            return inputFile
        }
        return outputFile
    }

    fun computeTargetSizeBitrate(targetBytes: Long, durationSec: Double): Int {
        val safeSec = durationSec.coerceAtLeast(1.0)
        val totalBps = ((targetBytes * 0.92 * 8.0) / safeSec).toLong()
        val audioBps = when {
            safeSec > 180.0 || targetBytes <= TARGET_MAX_BYTES -> 64_000L
            targetBytes < 25L * 1024L * 1024L -> 96_000L
            else -> 128_000L
        }
        return (totalBps - audioBps).coerceIn(180_000L, 12_000_000L).toInt()
    }

    fun computeQualityParams(
        quality: CompressionQuality,
        originalHeight: Int,
        sourceBitrateBps: Long
    ): QualityEncodeParams {
        val safeHeight = originalHeight.coerceAtLeast(240)
        val safeSourceBps = sourceBitrateBps.coerceAtLeast(400_000L)
        return when (quality) {
            CompressionQuality.LOSSLESS -> {
                val floor = when {
                    safeHeight <= 720 -> 1_500_000L
                    safeHeight <= 1080 -> 3_000_000L
                    else -> 6_000_000L
                }
                val cap = minOf(16_000_000L, (safeSourceBps * 0.85).toLong().coerceAtLeast(1_000_000L))
                val target = (safeSourceBps * 0.60).toLong().coerceIn(minOf(floor, cap), cap)
                QualityEncodeParams(
                    mimeType = MimeTypes.VIDEO_H265,
                    targetBitrate = target.toInt(),
                    targetHeight = null
                )
            }
            CompressionQuality.HIGH_1080P -> {
                val target = (safeSourceBps * 0.75).toLong().coerceIn(800_000L, 4_500_000L)
                QualityEncodeParams(
                    mimeType = MimeTypes.VIDEO_H264,
                    targetBitrate = target.toInt(),
                    targetHeight = minOf(1080, safeHeight)
                )
            }
            CompressionQuality.MEDIUM_720P -> {
                val target = (safeSourceBps * 0.65).toLong().coerceIn(500_000L, 2_200_000L)
                QualityEncodeParams(
                    mimeType = MimeTypes.VIDEO_H264,
                    targetBitrate = target.toInt(),
                    targetHeight = minOf(720, safeHeight)
                )
            }
            CompressionQuality.LOW_480P -> {
                val target = (safeSourceBps * 0.55).toLong().coerceIn(300_000L, 1_000_000L)
                QualityEncodeParams(
                    mimeType = MimeTypes.VIDEO_H264,
                    targetBitrate = target.toInt(),
                    targetHeight = minOf(480, safeHeight)
                )
            }
        }
    }

    private fun readVideoMetadata(file: File): Triple<Long, Int, Long?> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 10_000L
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 720
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()?.takeIf { it > 0L }
            Triple(durationMs, height, bitrate)
        } catch (_: Exception) {
            Triple(10_000L, 720, null)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun chooseTargetHeight(videoBps: Int, originalHeight: Int): Int {
        val capped = when {
            videoBps < 500_000 -> 360
            videoBps < 1_000_000 -> 480
            videoBps < 2_000_000 -> 720
            else -> originalHeight
        }
        return minOf(capped, originalHeight).coerceAtLeast(240)
    }

    private fun lowerHeightTier(currentHeight: Int): Int = when {
        currentHeight > 720 -> 720
        currentHeight > 480 -> 480
        currentHeight > 360 -> 360
        else -> 240
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformer(
        context: Context,
        inputFile: File,
        outputFile: File,
        videoMimeType: String,
        targetBitrate: Int,
        targetHeight: Int?,
        onProgress: (Int) -> Unit
    ) = withContext(Dispatchers.Main) {
        if (outputFile.exists()) outputFile.delete()

        suspendCancellableCoroutine { cont ->
            val mainHandler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var finished = false

            val videoEncoderSettings = VideoEncoderSettings.Builder()
                .setBitrate(targetBitrate)
                .build()

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(videoEncoderSettings)
                .setEnableFallback(true)
                .build()

            val transformer = Transformer.Builder(context)
                .setEncoderFactory(encoderFactory)
                .setVideoMimeType(videoMimeType)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                        mainHandler.removeCallbacksAndMessages(null)
                        onProgress(100)
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        finished = true
                        mainHandler.removeCallbacksAndMessages(null)
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()

            val videoEffects: List<Effect> = if (targetHeight != null) {
                listOf(Presentation.createForHeight(targetHeight))
            } else {
                emptyList()
            }
            val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            val pollRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progressHolder.progress.coerceIn(0, 99))
                    }
                    mainHandler.postDelayed(this, 300L)
                }
            }

            cont.invokeOnCancellation {
                finished = true
                mainHandler.removeCallbacksAndMessages(null)
                mainHandler.post { transformer.cancel() }
            }

            transformer.start(editedMediaItem, outputFile.absolutePath)
            mainHandler.postDelayed(pollRunnable, 300L)
        }
    }
}
