package com.quicksave.app.util

import java.net.URI

object UrlExtractor {
    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val trailingPunctuation = setOf('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'', '>')

    fun extractUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = urlRegex.find(rawText) ?: return null
        var candidate = match.value.trim()
        while (candidate.isNotEmpty() && candidate.last() in trailingPunctuation) {
            candidate = candidate.dropLast(1)
        }
        return try {
            val uri = URI(candidate)
            if (uri.host.isNullOrBlank()) null else candidate
        } catch (_: Exception) {
            null
        }
    }

    fun detectSource(url: String): String {
        val host = try {
            URI(url).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return when {
            host.contains("instagram.com") || host.contains("instagr.am") -> "Instagram"
            host.contains("reddit.com") || host.contains("redd.it") -> "Reddit"
            host.contains("twitter.com") || host.contains("x.com") ||
                host == "t.co" || host.contains("fxtwitter.com") ||
                host.contains("vxtwitter.com") -> "Twitter / X"
            host.contains("youtube.com") || host.contains("youtu.be") -> "YouTube"
            host.contains("tiktok.com") -> "TikTok"
            else -> "Web"
        }
    }

    fun isInstagramUrl(url: String): Boolean = detectSource(url) == "Instagram"

    fun isInstagramAuthError(errorText: String?): Boolean {
        if (errorText.isNullOrBlank()) return false
        val lower = errorText.lowercase()
        val markers = listOf(
            "login required",
            "rate-limit",
            "rate limit",
            "checkpoint",
            "please wait a few minutes",
            "empty media response",
            "private",
            "cookies",
            "sign in",
            "http error 401",
            "http error 403",
            "http error 429"
        )
        return markers.any { lower.contains(it) }
    }

    fun sanitizeFilename(rawName: String, extension: String = "mp4"): String {
        val base = rawName
            .replace(Regex("""[/\\:*?"<>|\r\n\t]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { "QuickSave_${System.currentTimeMillis()}" }
            .take(100)
            .trimEnd('.', ' ')
            .ifBlank { "QuickSave_${System.currentTimeMillis()}" }

        val cleanExt = extension.trimStart('.').ifBlank { "mp4" }
        return if (base.endsWith(".$cleanExt", ignoreCase = true)) base else "$base.$cleanExt"
    }
}
