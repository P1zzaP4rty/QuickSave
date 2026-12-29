package com.quicksave.app

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.quicksave.app.util.CookieStore
import com.quicksave.app.worker.DownloadWorker

class InstagramLoginActivity : ComponentActivity() {

    private var savedAndClosing = false

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pendingUrl = intent.getStringExtra(EXTRA_PENDING_URL)
        val recordId = intent.getStringExtra(EXTRA_RECORD_ID)
        val clearWebViewFirst = intent.getBooleanExtra(EXTRA_CLEAR_WEBVIEW_COOKIES, false)
        val appSettings = (application as QuickSaveApp).settings.state.value
        val themeMode = appSettings.themeMode
        val saveCookies = appSettings.saveInstagramCookies

        setContent {
            val context = LocalContext.current
            val darkMode = when (themeMode) {
                com.quicksave.app.data.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                com.quicksave.app.data.ThemeMode.LIGHT -> false
                com.quicksave.app.data.ThemeMode.DARK -> true
            }
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (darkMode) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
                darkMode -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colorScheme) {
                Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Sign in to Instagram") },
                        actions = {
                            TextButton(onClick = { tryCaptureCookies(pendingUrl, recordId, showError = true) }) {
                                Text("Save & Retry")
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                val cookieManager = CookieManager.getInstance()
                                cookieManager.setAcceptCookie(true)
                                cookieManager.setAcceptThirdPartyCookies(this, true)
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        tryCaptureCookies(pendingUrl, recordId, showError = false)
                                    }
                                }
                                if (!saveCookies || clearWebViewFirst) {
                                    cookieManager.removeAllCookies {
                                        cookieManager.flush()
                                        loadUrl("https://www.instagram.com/accounts/login/")
                                    }
                                } else {
                                    loadUrl("https://www.instagram.com/accounts/login/")
                                }
                            }
                        }
                    )
                }
            }
            }
        }
    }

    private fun tryCaptureCookies(pendingUrl: String?, recordId: String?, showError: Boolean) {
        if (savedAndClosing) return
        val saveCookies = (application as QuickSaveApp).settings.state.value.saveInstagramCookies
        val cookieManager = CookieManager.getInstance()
        val cookieHeader = cookieManager.getCookie("https://www.instagram.com").orEmpty()
        if (cookieHeader.contains("sessionid=")) {
            savedAndClosing = true
            CookieStore(applicationContext).saveInstagramCookiesFromHeader(cookieHeader)
            if (saveCookies) {
                cookieManager.flush()
            } else {
                cookieManager.removeAllCookies { cookieManager.flush() }
            }

            if (!pendingUrl.isNullOrBlank()) {
                DownloadWorker.enqueue(
                    context = applicationContext,
                    url = pendingUrl,
                    recordId = recordId,
                    forceCookies = true
                )
                Toast.makeText(this, "Signed in! Retrying download...", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Instagram cookies saved", Toast.LENGTH_SHORT).show()
            }
            finish()
        } else if (showError) {
            Toast.makeText(this, "Please finish signing in first", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val EXTRA_PENDING_URL = "pending_url"
        const val EXTRA_RECORD_ID = "record_id"
        const val EXTRA_CLEAR_WEBVIEW_COOKIES = "clear_webview_cookies"
    }
}
