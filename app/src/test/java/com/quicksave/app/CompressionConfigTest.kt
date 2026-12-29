package com.quicksave.app

import androidx.media3.common.MimeTypes
import com.quicksave.app.data.AppSettings
import com.quicksave.app.data.AudioQualityPreset
import com.quicksave.app.data.CompressionMode
import com.quicksave.app.data.CompressionQuality
import com.quicksave.app.data.DownloadMediaType
import com.quicksave.app.data.SettingsState
import com.quicksave.app.data.ThemeMode
import com.quicksave.app.util.VideoCompressor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionConfigTest {
    @Test
    fun defaultThemeModeIsSystem() {
        assertEquals(ThemeMode.SYSTEM, SettingsState().themeMode)
    }

    @Test
    fun defaultSaveInstagramCookiesIsFalse() {
        assertEquals(false, SettingsState().saveInstagramCookies)
    }

    @Test
    fun defaultDownloadMediaTypeAndAudioQuality() {
        val state = SettingsState()
        assertEquals(DownloadMediaType.VIDEO, state.downloadMediaType)
        assertEquals(AudioQualityPreset.MP3_BEST, state.audioQualityPreset)
        assertEquals(DownloadMediaType.VIDEO, DownloadMediaType.fromName("INVALID"))
        assertEquals(DownloadMediaType.AUDIO, DownloadMediaType.fromName("AUDIO"))
        assertEquals(AudioQualityPreset.MP3_BEST, AudioQualityPreset.fromName(null))
        assertEquals(AudioQualityPreset.M4A_BEST, AudioQualityPreset.fromName("M4A_BEST"))
    }

    @Test
    fun defaultSaveFolderIsDownload() {
        val state = SettingsState()
        assertNull(state.saveFolderUri)
        assertEquals("/Download", state.saveFolderLabel)
    }

    @Test
    fun formatTreeDocumentIdFormatsCommonVolumes() {
        assertEquals("/Movies/QuickSave", AppSettings.formatTreeDocumentId("primary:Movies/QuickSave"))
        assertEquals("/Internal Storage", AppSettings.formatTreeDocumentId("primary:"))
        assertEquals("1234-5678:/Clips", AppSettings.formatTreeDocumentId("1234-5678:Clips"))
    }

    @Test
    fun defaultGalleryCompressionIsLosslessQuality() {
        val state = SettingsState()
        val config = state.effectiveGalleryCompressionConfig()
        assertEquals(CompressionMode.QUALITY, config.mode)
        assertEquals(CompressionQuality.LOSSLESS, config.quality)
    }

    @Test
    fun overrideWith8MbForcesStorageSpace8Mb() {
        val state = SettingsState(
            compressionMode = CompressionMode.QUALITY,
            compressionQuality = CompressionQuality.HIGH_1080P,
            compressionTargetMb = 50,
            overrideCompressionWith8Mb = true
        )
        val config = state.effectiveGalleryCompressionConfig()
        assertEquals(CompressionMode.STORAGE_SPACE, config.mode)
        assertEquals(8, config.targetMb)
    }

    @Test
    fun disabledOverrideRespectsConfiguredStorageSpace() {
        val state = SettingsState(
            compressionMode = CompressionMode.STORAGE_SPACE,
            compressionTargetMb = 25,
            overrideCompressionWith8Mb = false
        )
        val config = state.effectiveGalleryCompressionConfig()
        assertEquals(CompressionMode.STORAGE_SPACE, config.mode)
        assertEquals(25, config.targetMb)
    }

    @Test
    fun losslessQualityUsesHevcAndPreservesResolution() {
        val params = VideoCompressor.computeQualityParams(
            quality = CompressionQuality.LOSSLESS,
            originalHeight = 2160,
            sourceBitrateBps = 20_000_000L
        )
        assertEquals(MimeTypes.VIDEO_H265, params.mimeType)
        assertNull(params.targetHeight)
        assertTrue(params.targetBitrate >= 6_000_000)
    }

    @Test
    fun lowerQualityTiersCapHeightAndUseH264() {
        val p1080 = VideoCompressor.computeQualityParams(CompressionQuality.HIGH_1080P, 2160, 10_000_000L)
        assertEquals(MimeTypes.VIDEO_H264, p1080.mimeType)
        assertEquals(1080, p1080.targetHeight)

        val p720 = VideoCompressor.computeQualityParams(CompressionQuality.MEDIUM_720P, 1080, 6_000_000L)
        assertEquals(MimeTypes.VIDEO_H264, p720.mimeType)
        assertEquals(720, p720.targetHeight)

        val p480 = VideoCompressor.computeQualityParams(CompressionQuality.LOW_480P, 1080, 6_000_000L)
        assertEquals(MimeTypes.VIDEO_H264, p480.mimeType)
        assertEquals(480, p480.targetHeight)
    }
}
