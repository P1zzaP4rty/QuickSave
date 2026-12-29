package com.quicksave.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class DownloadStatus {
    DOWNLOADING,
    COMPRESSING,
    COMPLETED,
    FAILED,
    CANCELLED,
    NEEDS_INSTAGRAM_LOGIN
}

data class DownloadRecord(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val source: String,
    val title: String,
    val status: DownloadStatus,
    val fileUri: String? = null,
    val fileSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val workId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val isCompression: Boolean = false,
    val originalSizeBytes: Long = 0L,
    val mimeType: String = "video/mp4"
)

class DownloadHistoryStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "history.json")
    private val lock = Any()
    private val _records = MutableStateFlow(readFromDisk())
    val records: StateFlow<List<DownloadRecord>> = _records.asStateFlow()

    fun upsert(record: DownloadRecord) {
        synchronized(lock) {
            val current = _records.value.toMutableList()
            val idx = current.indexOfFirst { it.id == record.id }
            if (idx >= 0) {
                current[idx] = record
            } else {
                current.add(0, record)
            }
            val trimmed = current.sortedByDescending { it.createdAtMs }.take(MAX_RECORDS)
            writeToDisk(trimmed)
            _records.value = trimmed
        }
    }

    fun getById(id: String): DownloadRecord? = _records.value.firstOrNull { it.id == id }

    fun clearAll() {
        synchronized(lock) {
            if (file.exists()) file.delete()
            _records.value = emptyList()
        }
    }

    fun clearDownloads() {
        synchronized(lock) {
            val remaining = _records.value.filter { it.isCompression }
            writeToDisk(remaining)
            _records.value = remaining
        }
    }

    fun clearCompressions() {
        synchronized(lock) {
            val remaining = _records.value.filter { !it.isCompression }
            writeToDisk(remaining)
            _records.value = remaining
        }
    }

    private fun readFromDisk(): List<DownloadRecord> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        DownloadRecord(
                            id = obj.getString("id"),
                            url = obj.getString("url"),
                            source = obj.optString("source", "Web"),
                            title = obj.optString("title", obj.getString("url")),
                            status = DownloadStatus.entries.firstOrNull {
                                it.name == obj.optString("status")
                            } ?: DownloadStatus.FAILED,
                            fileUri = obj.optString("fileUri").takeIf { it.isNotBlank() },
                            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
                            workId = obj.optString("workId").takeIf { it.isNotBlank() },
                            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                            isCompression = obj.optBoolean("isCompression", false),
                            originalSizeBytes = obj.optLong("originalSizeBytes", 0L),
                            mimeType = obj.optString("mimeType", "video/mp4").ifBlank { "video/mp4" }
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeToDisk(list: List<DownloadRecord>) {
        val arr = JSONArray()
        list.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("url", rec.url)
                    put("source", rec.source)
                    put("title", rec.title)
                    put("status", rec.status.name)
                    put("fileUri", rec.fileUri ?: "")
                    put("fileSizeBytes", rec.fileSizeBytes)
                    put("errorMessage", rec.errorMessage ?: "")
                    put("workId", rec.workId ?: "")
                    put("createdAtMs", rec.createdAtMs)
                    put("isCompression", rec.isCompression)
                    put("originalSizeBytes", rec.originalSizeBytes)
                    put("mimeType", rec.mimeType)
                }
            )
        }
        file.writeText(arr.toString())
    }

    companion object {
        private const val MAX_RECORDS = 100
    }
}
