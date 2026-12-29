package com.quicksave.app.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object MediaStoreSaver {
    fun saveToDownloads(
        context: Context,
        sourceFile: File,
        desiredFilename: String,
        customTreeUri: String? = null,
        mimeType: String = "video/mp4",
        extension: String = "mp4"
    ): Uri {
        val cleanExt = extension.trimStart('.').ifBlank { "mp4" }
        val safeName = UrlExtractor.sanitizeFilename(desiredFilename, cleanExt)

        if (!customTreeUri.isNullOrBlank()) {
            return saveToCustomTree(context, sourceFile, safeName, Uri.parse(customTreeUri), mimeType)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry in Downloads")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Failed to open output stream for $uri")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                return uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            var target = File(downloadsDir, safeName)
            var counter = 1
            while (target.exists()) {
                val base = safeName.removeSuffix(".$cleanExt")
                target = File(downloadsDir, "${base}_$counter.$cleanExt")
                counter++
            }
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(target).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            return Uri.fromFile(target)
        }
    }

    private fun saveToCustomTree(
        context: Context,
        sourceFile: File,
        safeName: String,
        treeUri: Uri,
        mimeType: String
    ): Uri {
        val resolver = context.contentResolver
        val createdUri = try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            DocumentsContract.createDocument(resolver, parentDocUri, mimeType, safeName)
        } catch (e: SecurityException) {
            throw IllegalStateException(
                "Selected save folder is unavailable. Re-select or reset it in Settings.",
                e
            )
        } ?: throw IllegalStateException(
            "Selected save folder is unavailable. Re-select or reset it in Settings."
        )

        try {
            resolver.openOutputStream(createdUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Failed to open output stream for $createdUri")
            return createdUri
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
            throw e
        }
    }
}
