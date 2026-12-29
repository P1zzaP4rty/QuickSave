package com.quicksave.app.util

import android.content.Context
import java.io.File

class CookieStore(context: Context) {
    private val cookieFile = File(context.applicationContext.filesDir, "instagram_cookies.txt")

    fun getCookieFile(): File = cookieFile

    fun hasInstagramCookies(): Boolean =
        cookieFile.exists() && cookieFile.length() > 0 && cookieFile.readText().contains("sessionid")

    fun saveInstagramCookiesFromHeader(cookieHeader: String) {
        val pairs = cookieHeader.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }

        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        val expiry = (System.currentTimeMillis() / 1000L) + 31536000L // +1 year
        for ((name, value) in pairs) {
            sb.append(".instagram.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
        }
        cookieFile.writeText(sb.toString())
    }

    fun clearInstagramCookies() {
        if (cookieFile.exists()) {
            cookieFile.delete()
        }
    }
}
