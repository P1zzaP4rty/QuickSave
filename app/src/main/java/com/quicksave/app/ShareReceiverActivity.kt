package com.quicksave.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.quicksave.app.util.UrlExtractor
import com.quicksave.app.worker.CompressWorker
import com.quicksave.app.worker.DownloadWorker

class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent?.action == Intent.ACTION_SEND) {
            val videoUri = extractSharedVideoUri(intent)
            if (videoUri != null && (intent.type?.startsWith("video/") == true ||
                    contentResolver.getType(videoUri)?.startsWith("video/") == true)
            ) {
                val app = applicationContext as QuickSaveApp
                val config = app.settings.state.value.effectiveGalleryCompressionConfig()
                CompressWorker.stageAndEnqueueFromUri(this, videoUri, config)
                Toast.makeText(
                    applicationContext,
                    "QuickSave: Compressing (${config.displayLabel})...",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return
            }

            val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ?: intent.clipData?.getItemAt(0)?.text?.toString()

            val url = UrlExtractor.extractUrl(rawText)
            if (url != null) {
                DownloadWorker.enqueue(applicationContext, url)
                Toast.makeText(applicationContext, "QuickSave: Downloading...", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(applicationContext, "QuickSave: No valid link or video found", Toast.LENGTH_SHORT).show()
            }
        }

        finish()
    }

    private fun extractSharedVideoUri(intent: Intent): Uri? {
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
        return streamUri ?: intent.clipData?.getItemAt(0)?.uri
    }
}
