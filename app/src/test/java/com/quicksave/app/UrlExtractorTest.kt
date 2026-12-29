package com.quicksave.app

import com.quicksave.app.util.UrlExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlExtractorTest {

    @Test
    fun extractUrl_handlesInstagramShare() {
        val raw = "https://www.instagram.com/reel/ABC123xyz/?igsh=MzRlODBiNWFlZA=="
        assertEquals(raw, UrlExtractor.extractUrl(raw))
        assertEquals("Instagram", UrlExtractor.detectSource(raw))
    }

    @Test
    fun extractUrl_handlesRedditShareWithTitle() {
        val raw = "Check out this cool video! https://www.reddit.com/r/aww/comments/1abcde/video_title/."
        val extracted = UrlExtractor.extractUrl(raw)
        assertEquals("https://www.reddit.com/r/aww/comments/1abcde/video_title/", extracted)
        assertEquals("Reddit", UrlExtractor.detectSource(extracted!!))
    }

    @Test
    fun extractUrl_handlesTwitterAndX() {
        val raw = "Look at this https://x.com/user/status/1234567890?s=20)"
        val extracted = UrlExtractor.extractUrl(raw)
        assertEquals("https://x.com/user/status/1234567890?s=20", extracted)
        assertEquals("Twitter / X", UrlExtractor.detectSource(extracted!!))
    }

    @Test
    fun extractUrl_handlesYouTubeAndTikTok() {
        assertEquals("YouTube", UrlExtractor.detectSource("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("TikTok", UrlExtractor.detectSource("https://vm.tiktok.com/ZM123456/"))
    }

    @Test
    fun extractUrl_returnsNullForNonUrl() {
        assertNull(UrlExtractor.extractUrl("hello world no link here"))
        assertNull(UrlExtractor.extractUrl(""))
        assertNull(UrlExtractor.extractUrl(null))
    }

    @Test
    fun isInstagramAuthError_detectsRateLimitAndPrivate() {
        assertTrue(UrlExtractor.isInstagramAuthError("ERROR: [Instagram] Requested content is not available, rate-limit reached or login required."))
        assertTrue(UrlExtractor.isInstagramAuthError("HTTP Error 401: Unauthorized"))
        assertFalse(UrlExtractor.isInstagramAuthError("Unable to resolve host"))
    }

    @Test
    fun sanitizeFilename_stripsIllegalCharsAndAppendsMp4() {
        assertEquals("My Video 123.mp4", UrlExtractor.sanitizeFilename("My/Video:123*?"))
        assertEquals("clip.mp4", UrlExtractor.sanitizeFilename("clip.mp4"))
    }
}
