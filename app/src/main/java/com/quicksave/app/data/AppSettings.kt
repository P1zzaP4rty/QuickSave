package com.quicksave.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class QualityPreset(val label: String, val formatSelector: String) {
    P1080_30(
        "1080p 30fps (Default)",
        "bv*[height<=1080][fps<=30][ext=mp4]+ba[ext=m4a]/bv*[height<=1080][fps<=30]+ba/bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/b[height<=1080]/best"
    ),
    P1080_60(
        "1080p 60fps",
        "bv*[height<=1080][fps<=60][ext=mp4]+ba[ext=m4a]/bv*[height<=1080][fps<=60]+ba/bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/b[height<=1080]/best"
    ),
    BEST(
        "Best available",
        "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b"
    ),
    P720_30(
        "720p 30fps",
        "bv*[height<=720][fps<=30][ext=mp4]+ba[ext=m4a]/bv*[height<=720][fps<=30]+ba/bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/b[height<=720]/best"
    ),
    P480(
        "480p",
        "bv*[height<=480][ext=mp4]+ba[ext=m4a]/bv*[height<=480]+ba/b[height<=480]/best"
    );

    companion object {
        fun fromName(name: String?): QualityPreset =
            entries.firstOrNull { it.name == name } ?: P1080_30
    }
}

enum class DownloadMediaType(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio");

    companion object {
        fun fromName(name: String?): DownloadMediaType =
            entries.firstOrNull { it.name == name } ?: VIDEO
    }
}

enum class AudioQualityPreset(
    val label: String,
    val audioFormat: String,
    val audioQuality: String,
    val fileExtension: String,
    val mimeType: String
) {
    MP3_BEST("MP3 320 kbps (Default)", "mp3", "320K", "mp3", "audio/mpeg"),
    MP3_192("MP3 192 kbps", "mp3", "192K", "mp3", "audio/mpeg"),
    MP3_128("MP3 128 kbps", "mp3", "128K", "mp3", "audio/mpeg"),
    M4A_BEST("M4A (Best available)", "m4a", "0", "m4a", "audio/mp4"),
    OPUS_BEST("Opus (Best available)", "opus", "0", "opus", "audio/opus");

    companion object {
        fun fromName(name: String?): AudioQualityPreset =
            entries.firstOrNull { it.name == name } ?: MP3_BEST
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class CompressionMode(val label: String) {
    QUALITY("Quality"),
    STORAGE_SPACE("Storage Space");

    companion object {
        fun fromName(name: String?): CompressionMode =
            entries.firstOrNull { it.name == name } ?: QUALITY
    }
}

enum class CompressionQuality(
    val label: String,
    val description: String,
    val maxHeight: Int?
) {
    LOSSLESS("Lossless (Default)", "Visually lossless HEVC, original resolution", null),
    HIGH_1080P("High (1080p)", "High quality, max 1080p", 1080),
    MEDIUM_720P("Medium (720p)", "Balanced quality & size, max 720p", 720),
    LOW_480P("Low (480p)", "Smaller file, max 480p", 480);

    companion object {
        fun fromName(name: String?): CompressionQuality =
            entries.firstOrNull { it.name == name } ?: LOSSLESS
    }
}

data class CompressionConfig(
    val mode: CompressionMode = CompressionMode.QUALITY,
    val quality: CompressionQuality = CompressionQuality.LOSSLESS,
    val targetMb: Int = 8
) {
    val displayLabel: String
        get() = when (mode) {
            CompressionMode.QUALITY -> when (quality) {
                CompressionQuality.LOSSLESS -> "Lossless"
                CompressionQuality.HIGH_1080P -> "High (1080p)"
                CompressionQuality.MEDIUM_720P -> "Medium (720p)"
                CompressionQuality.LOW_480P -> "Low (480p)"
            }
            CompressionMode.STORAGE_SPACE -> "< ${targetMb.coerceAtLeast(1)} MB"
        }

    val filenameSuffix: String
        get() = when (mode) {
            CompressionMode.QUALITY -> when (quality) {
                CompressionQuality.LOSSLESS -> "lossless"
                CompressionQuality.HIGH_1080P -> "1080p"
                CompressionQuality.MEDIUM_720P -> "720p"
                CompressionQuality.LOW_480P -> "480p"
            }
            CompressionMode.STORAGE_SPACE -> "${targetMb.coerceAtLeast(1)}mb"
        }

    companion object {
        val PRESET_MB_OPTIONS = listOf(8, 15, 25, 50, 100)
    }
}

data class SettingsState(
    val downloadMediaType: DownloadMediaType = DownloadMediaType.VIDEO,
    val qualityPreset: QualityPreset = QualityPreset.P1080_30,
    val audioQualityPreset: AudioQualityPreset = AudioQualityPreset.MP3_BEST,
    val autoCompressUnder8Mb: Boolean = false,
    val autoUpdateYtDlp: Boolean = true,
    val lastYtDlpUpdateMs: Long = 0L,
    val ytDlpVersion: String = "Unknown",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val compressionMode: CompressionMode = CompressionMode.QUALITY,
    val compressionQuality: CompressionQuality = CompressionQuality.LOSSLESS,
    val compressionTargetMb: Int = 25,
    val overrideCompressionWith8Mb: Boolean = false,
    val saveFolderUri: String? = null,
    val saveFolderLabel: String = AppSettings.DEFAULT_SAVE_FOLDER_LABEL,
    val saveInstagramCookies: Boolean = false
) {
    fun effectiveGalleryCompressionConfig(): CompressionConfig =
        if (overrideCompressionWith8Mb) {
            CompressionConfig(mode = CompressionMode.STORAGE_SPACE, targetMb = 8)
        } else {
            CompressionConfig(
                mode = compressionMode,
                quality = compressionQuality,
                targetMb = compressionTargetMb.coerceAtLeast(1)
            )
        }
}

class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("quicksave_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun load(): SettingsState = SettingsState(
        downloadMediaType = DownloadMediaType.fromName(
            prefs.getString(KEY_DOWNLOAD_MEDIA_TYPE, DownloadMediaType.VIDEO.name)
        ),
        qualityPreset = QualityPreset.fromName(prefs.getString(KEY_QUALITY, QualityPreset.P1080_30.name)),
        audioQualityPreset = AudioQualityPreset.fromName(
            prefs.getString(KEY_AUDIO_QUALITY, AudioQualityPreset.MP3_BEST.name)
        ),
        autoCompressUnder8Mb = prefs.getBoolean(KEY_AUTO_COMPRESS, false),
        autoUpdateYtDlp = prefs.getBoolean(KEY_AUTO_UPDATE, true),
        lastYtDlpUpdateMs = prefs.getLong(KEY_LAST_UPDATE_MS, 0L),
        ytDlpVersion = prefs.getString(KEY_YTDLP_VERSION, "Unknown") ?: "Unknown",
        themeMode = ThemeMode.fromName(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)),
        compressionMode = CompressionMode.fromName(prefs.getString(KEY_COMPRESSION_MODE, CompressionMode.QUALITY.name)),
        compressionQuality = CompressionQuality.fromName(prefs.getString(KEY_COMPRESSION_QUALITY, CompressionQuality.LOSSLESS.name)),
        compressionTargetMb = prefs.getInt(KEY_COMPRESSION_TARGET_MB, 25).coerceAtLeast(1),
        overrideCompressionWith8Mb = prefs.getBoolean(KEY_OVERRIDE_COMPRESSION_8MB, false),
        saveFolderUri = prefs.getString(KEY_SAVE_FOLDER_URI, null)?.takeIf { it.isNotBlank() },
        saveFolderLabel = prefs.getString(KEY_SAVE_FOLDER_LABEL, DEFAULT_SAVE_FOLDER_LABEL)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_SAVE_FOLDER_LABEL,
        saveInstagramCookies = prefs.getBoolean(KEY_SAVE_INSTAGRAM_COOKIES, false)
    )

    fun setDownloadMediaType(type: DownloadMediaType) {
        prefs.edit().putString(KEY_DOWNLOAD_MEDIA_TYPE, type.name).apply()
        _state.value = load()
    }

    fun setQualityPreset(preset: QualityPreset) {
        prefs.edit().putString(KEY_QUALITY, preset.name).apply()
        _state.value = load()
    }

    fun setAudioQualityPreset(preset: AudioQualityPreset) {
        prefs.edit().putString(KEY_AUDIO_QUALITY, preset.name).apply()
        _state.value = load()
    }

    fun setAutoCompressUnder8Mb(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_COMPRESS, enabled).apply()
        _state.value = load()
    }

    fun setAutoUpdateYtDlp(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
        _state.value = load()
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _state.value = load()
    }

    fun setCompressionMode(mode: CompressionMode) {
        prefs.edit().putString(KEY_COMPRESSION_MODE, mode.name).apply()
        _state.value = load()
    }

    fun setCompressionQuality(quality: CompressionQuality) {
        prefs.edit().putString(KEY_COMPRESSION_QUALITY, quality.name).apply()
        _state.value = load()
    }

    fun setCompressionTargetMb(targetMb: Int) {
        prefs.edit().putInt(KEY_COMPRESSION_TARGET_MB, targetMb.coerceAtLeast(1)).apply()
        _state.value = load()
    }

    fun setOverrideCompressionWith8Mb(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OVERRIDE_COMPRESSION_8MB, enabled).apply()
        _state.value = load()
    }

    fun setSaveFolder(uri: String?, label: String?) {
        val editor = prefs.edit()
        if (uri.isNullOrBlank()) {
            editor.remove(KEY_SAVE_FOLDER_URI).remove(KEY_SAVE_FOLDER_LABEL)
        } else {
            editor.putString(KEY_SAVE_FOLDER_URI, uri)
                .putString(KEY_SAVE_FOLDER_LABEL, label?.takeIf { it.isNotBlank() } ?: "Custom folder")
        }
        editor.apply()
        _state.value = load()
    }

    fun resetSaveFolder() = setSaveFolder(null, null)

    fun setSaveInstagramCookies(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAVE_INSTAGRAM_COOKIES, enabled).apply()
        _state.value = load()
    }

    fun recordYtDlpUpdate(version: String?, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(KEY_LAST_UPDATE_MS, timestampMs)
            .apply {
                if (!version.isNullOrBlank()) {
                    putString(KEY_YTDLP_VERSION, version)
                }
            }
            .apply()
        _state.value = load()
    }

    fun setYtDlpVersion(version: String?) {
        if (version.isNullOrBlank()) return
        prefs.edit().putString(KEY_YTDLP_VERSION, version).apply()
        _state.value = load()
    }

    companion object {
        const val DEFAULT_SAVE_FOLDER_LABEL = "/Download"
        private const val KEY_DOWNLOAD_MEDIA_TYPE = "download_media_type"
        private const val KEY_QUALITY = "quality_preset"
        private const val KEY_AUDIO_QUALITY = "audio_quality_preset"
        private const val KEY_AUTO_COMPRESS = "auto_compress_8mb"
        private const val KEY_AUTO_UPDATE = "auto_update_ytdlp"
        private const val KEY_LAST_UPDATE_MS = "last_ytdlp_update_ms"
        private const val KEY_YTDLP_VERSION = "ytdlp_version"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_COMPRESSION_MODE = "compression_mode"
        private const val KEY_COMPRESSION_QUALITY = "compression_quality"
        private const val KEY_COMPRESSION_TARGET_MB = "compression_target_mb"
        private const val KEY_OVERRIDE_COMPRESSION_8MB = "override_compression_8mb"
        private const val KEY_SAVE_FOLDER_URI = "save_folder_uri"
        private const val KEY_SAVE_FOLDER_LABEL = "save_folder_label"
        private const val KEY_SAVE_INSTAGRAM_COOKIES = "save_instagram_cookies"

        fun formatTreeDocumentId(docId: String?): String {
            if (docId.isNullOrBlank()) return "Custom folder"
            return when {
                docId.startsWith("primary:") -> {
                    val rel = docId.removePrefix("primary:").trimStart('/')
                    if (rel.isEmpty()) "/Internal Storage" else "/$rel"
                }
                docId.contains(':') -> {
                    val (vol, rel) = docId.split(':', limit = 2)
                    "$vol:/${rel.trimStart('/')}"
                }
                else -> docId
            }
        }
    }
}
