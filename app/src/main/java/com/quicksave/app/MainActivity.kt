package com.quicksave.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.quicksave.app.data.AppSettings
import com.quicksave.app.data.AudioQualityPreset
import com.quicksave.app.data.CompressionConfig
import com.quicksave.app.data.CompressionMode
import com.quicksave.app.data.CompressionQuality
import com.quicksave.app.data.DownloadMediaType
import com.quicksave.app.data.DownloadRecord
import com.quicksave.app.data.DownloadStatus
import com.quicksave.app.data.QualityPreset
import com.quicksave.app.data.ThemeMode
import com.quicksave.app.util.CookieStore
import com.quicksave.app.util.UrlExtractor
import com.quicksave.app.worker.CompressWorker
import com.quicksave.app.worker.DownloadWorker
import com.quicksave.app.worker.YtDlpUpdateWorker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as QuickSaveApp
        setContent {
            val settings by app.settings.state.collectAsState()
            val context = LocalContext.current
            val isDark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
                isDark -> darkColorScheme()
                else -> lightColorScheme()
            }
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    @Suppress("DEPRECATION")
                    window.statusBarColor = colorScheme.surface.toArgb()
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = colorScheme.surface.toArgb()
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !isDark
                    controller.isAppearanceLightNavigationBars = !isDark
                }
            }
            MaterialTheme(colorScheme = colorScheme) {
                QuickSaveRoot(app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSaveRoot(app: QuickSaveApp) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val scope = rememberCoroutineScope()

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("QuickSave", fontWeight = FontWeight.Bold) }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = pagerState.currentPage == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    icon = { Icon(Icons.Default.Download, contentDescription = "Downloads") },
                    label = { Text("Downloads") }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    icon = { Icon(Icons.Default.Compress, contentDescription = "Compress") },
                    label = { Text("Compress") }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == 2,
                    onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { page ->
            when (page) {
                0 -> DownloadsTab(app)
                1 -> CompressTab(app)
                else -> SettingsTab(app)
            }
        }
    }
}

@Composable
private fun DownloadsTab(app: QuickSaveApp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by app.settings.state.collectAsState()
    val allRecords by app.historyStore.records.collectAsState()
    val records = remember(allRecords) { allRecords.filter { !it.isCompression } }
    var urlInput by remember { mutableStateOf("") }
    var compressTarget by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    compressTarget?.let { (uri, name) ->
        CompressOptionsDialog(
            videoName = name,
            onDismiss = { compressTarget = null },
            onConfirm = { config ->
                CompressWorker.stageAndEnqueueFromUri(context, uri, config)
                Toast.makeText(
                    context,
                    "Compressing (${config.displayLabel})...",
                    Toast.LENGTH_SHORT
                ).show()
                compressTarget = null
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("Paste Instagram, Reddit, X, YouTube, or TikTok link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val extracted = UrlExtractor.extractUrl(urlInput)
                if (extracted != null) {
                    DownloadWorker.enqueue(context, extracted, recordId = null, forceCookies = false)
                    urlInput = ""
                    Toast.makeText(context, "Downloading...", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Enter a valid URL", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            val label = if (settings.downloadMediaType == DownloadMediaType.AUDIO) "Audio" else "Video"
            Text("Download $label to ${settings.saveFolderLabel}")
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Recent Downloads", style = MaterialTheme.typography.titleMedium)
            if (records.isNotEmpty()) {
                TextButton(onClick = { app.historyStore.clearDownloads() }) {
                    Text("Clear")
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (records.isEmpty()) {
            Text(
                "Share any video from Instagram, Reddit, Twitter/X, YouTube, or TikTok to QuickSave.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(records, key = { it.id }) { rec ->
                    DownloadRecordCard(
                        rec = rec,
                        onCompressClick = {
                            rec.fileUri?.let { uriStr ->
                                compressTarget = Uri.parse(uriStr) to rec.title
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRecordCard(
    rec: DownloadRecord,
    onCompressClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = rec.status == DownloadStatus.COMPLETED && rec.fileUri != null) {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(rec.fileUri), rec.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "No player found", Toast.LENGTH_SHORT).show()
                }
            },
        colors = CardDefaults.cardColors()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    rec.source,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                val statusText = when (rec.status) {
                    DownloadStatus.DOWNLOADING -> "Downloading..."
                    DownloadStatus.COMPRESSING -> "Compressing < 8 MB..."
                    DownloadStatus.COMPLETED -> {
                        val mb = String.format("%.1f MB", rec.fileSizeBytes / (1024.0 * 1024.0))
                        "Saved ($mb)"
                    }
                    DownloadStatus.NEEDS_INSTAGRAM_LOGIN -> "Sign-in required"
                    DownloadStatus.FAILED -> "Failed"
                    DownloadStatus.CANCELLED -> "Cancelled"
                }
                Text(statusText, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                rec.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!rec.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    rec.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (rec.status == DownloadStatus.DOWNLOADING || rec.status == DownloadStatus.COMPRESSING) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        DownloadWorker.cancel(context, rec)
                        Toast.makeText(context, "Cancelled", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Cancel")
                }
            } else if (rec.status == DownloadStatus.NEEDS_INSTAGRAM_LOGIN) {
                Spacer(Modifier.height(8.dp))
                val cookieExpired = rec.errorMessage?.contains("expired", ignoreCase = true) == true
                Button(onClick = {
                    val intent = Intent(context, InstagramLoginActivity::class.java).apply {
                        putExtra(InstagramLoginActivity.EXTRA_PENDING_URL, rec.url)
                        putExtra(InstagramLoginActivity.EXTRA_RECORD_ID, rec.id)
                        putExtra(InstagramLoginActivity.EXTRA_CLEAR_WEBVIEW_COOKIES, cookieExpired)
                    }
                    context.startActivity(intent)
                }) {
                    Text(
                        if (cookieExpired) "Cookie expired — Sign in & Retry"
                        else "Sign in to Instagram & Retry"
                    )
                }
            } else if (rec.status == DownloadStatus.FAILED || rec.status == DownloadStatus.CANCELLED) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    DownloadWorker.enqueue(context, rec.url, rec.id, forceCookies = false)
                }) {
                    Text("Retry")
                }
            } else if (rec.status == DownloadStatus.COMPLETED &&
                rec.fileUri != null &&
                rec.mimeType.startsWith("video/") &&
                onCompressClick != null
            ) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCompressClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Compress")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompressTab(app: QuickSaveApp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val allRecords by app.historyStore.records.collectAsState()
    val compressionRecords = remember(allRecords) { allRecords.filter { it.isCompression } }
    val downloadedVideos = remember(allRecords) {
        allRecords.filter {
            !it.isCompression &&
                it.status == DownloadStatus.COMPLETED &&
                it.fileUri != null &&
                it.mimeType.startsWith("video/")
        }
    }
    var pendingTarget by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val (name, _) = CompressWorker.queryUriMetadata(context, uri)
            pendingTarget = uri to name
        }
    }

    pendingTarget?.let { (uri, name) ->
        CompressOptionsDialog(
            videoName = name,
            onDismiss = { pendingTarget = null },
            onConfirm = { config ->
                CompressWorker.stageAndEnqueueFromUri(context, uri, config)
                Toast.makeText(
                    context,
                    "Compressing (${config.displayLabel})...",
                    Toast.LENGTH_SHORT
                ).show()
                pendingTarget = null
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Button(
            onClick = { videoPicker.launch(arrayOf("video/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Select Video to Compress")
        }

        if (downloadedVideos.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Downloaded Videos", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                downloadedVideos.take(6).forEach { rec ->
                    val mb = String.format("%.1f MB", rec.fileSizeBytes / (1024.0 * 1024.0))
                    OutlinedButton(
                        onClick = {
                            rec.fileUri?.let { uriStr ->
                                pendingTarget = Uri.parse(uriStr) to rec.title
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            "${rec.title.take(22)} ($mb)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Recent Compressions", style = MaterialTheme.typography.titleMedium)
            if (compressionRecords.isNotEmpty()) {
                TextButton(onClick = { app.historyStore.clearCompressions() }) {
                    Text("Clear")
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (compressionRecords.isEmpty()) {
            Text(
                "Select a video above or share a video from your Gallery to QuickSave to compress it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(compressionRecords, key = { it.id }) { rec ->
                    CompressRecordCard(rec)
                }
            }
        }
    }
}

@Composable
private fun CompressRecordCard(rec: DownloadRecord) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = rec.status == DownloadStatus.COMPLETED && rec.fileUri != null) {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(rec.fileUri), rec.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "No player found", Toast.LENGTH_SHORT).show()
                }
            },
        colors = CardDefaults.cardColors()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    rec.source,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                val statusText = when (rec.status) {
                    DownloadStatus.COMPRESSING -> "Compressing..."
                    DownloadStatus.COMPLETED -> {
                        val newMb = String.format("%.1f MB", rec.fileSizeBytes / (1024.0 * 1024.0))
                        if (rec.originalSizeBytes > 0L) {
                            val origMb = String.format("%.1f MB", rec.originalSizeBytes / (1024.0 * 1024.0))
                            "Saved ($origMb -> $newMb)"
                        } else {
                            "Saved ($newMb)"
                        }
                    }
                    DownloadStatus.FAILED -> "Failed"
                    DownloadStatus.CANCELLED -> "Cancelled"
                    else -> rec.status.name
                }
                Text(statusText, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                rec.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!rec.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    rec.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (rec.status == DownloadStatus.COMPRESSING) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        CompressWorker.cancel(context, rec)
                        Toast.makeText(context, "Cancelled", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompressOptionsDialog(
    videoName: String,
    onDismiss: () -> Unit,
    onConfirm: (CompressionConfig) -> Unit
) {
    val context = LocalContext.current
    // Always default to Lossless quality when the popup opens
    var mode by remember { mutableStateOf(CompressionMode.QUALITY) }
    var selectedQuality by remember { mutableStateOf(CompressionQuality.LOSSLESS) }
    var targetMbText by remember { mutableStateOf("8") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress Video") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    videoName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompressionMode.entries.forEach { entry ->
                        FilterChip(
                            selected = mode == entry,
                            onClick = { mode = entry },
                            label = { Text(entry.label) }
                        )
                    }
                }
                if (mode == CompressionMode.QUALITY) {
                    CompressionQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedQuality = quality }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedQuality == quality,
                                onClick = { selectedQuality = quality }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text(quality.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    quality.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompressionConfig.PRESET_MB_OPTIONS.forEach { mb ->
                            FilterChip(
                                selected = targetMbText == mb.toString(),
                                onClick = { targetMbText = mb.toString() },
                                label = { Text("$mb MB") }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = targetMbText,
                        onValueChange = { input ->
                            targetMbText = input.filter { it.isDigit() }
                        },
                        label = { Text("Target size (MB)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (mode == CompressionMode.STORAGE_SPACE) {
                    val mb = targetMbText.toIntOrNull()
                    if (mb == null || mb < 1) {
                        Toast.makeText(context, "Enter a target size >= 1 MB", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onConfirm(CompressionConfig(mode = CompressionMode.STORAGE_SPACE, targetMb = mb))
                } else {
                    onConfirm(CompressionConfig(mode = CompressionMode.QUALITY, quality = selectedQuality))
                }
            }) {
                Text("Compress")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTab(app: QuickSaveApp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by app.settings.state.collectAsState()
    val cookieStore = remember { CookieStore(context) }
    var hasCookies by remember { mutableStateOf(cookieStore.hasInstagramCookies()) }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            val label = runCatching {
                AppSettings.formatTreeDocumentId(DocumentsContract.getTreeDocumentId(treeUri))
            }.getOrDefault("Custom folder")
            app.settings.setSaveFolder(treeUri.toString(), label)
            Toast.makeText(context, "Save location set to $label", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { app.settings.setThemeMode(mode) },
                    label = { Text(mode.label) }
                )
            }
        }

        HorizontalDivider()

        Text("Save Location", style = MaterialTheme.typography.titleMedium)
        Text(
            "Current folder: ${settings.saveFolderLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { folderPicker.launch(null) }) {
                Text("Choose folder")
            }
            if (settings.saveFolderUri != null) {
                TextButton(onClick = {
                    app.settings.resetSaveFolder()
                    Toast.makeText(context, "Reset save location to /Download", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Reset to /Download")
                }
            }
        }

        HorizontalDivider()

        Text("Download Format", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DownloadMediaType.entries.forEach { type ->
                FilterChip(
                    selected = settings.downloadMediaType == type,
                    onClick = { app.settings.setDownloadMediaType(type) },
                    label = { Text(type.label) }
                )
            }
        }

        if (settings.downloadMediaType == DownloadMediaType.VIDEO) {
            Text("Download Video Quality", style = MaterialTheme.typography.titleMedium)
            QualityPreset.entries.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { app.settings.setQualityPreset(preset) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.qualityPreset == preset,
                        onClick = { app.settings.setQualityPreset(preset) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(preset.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        } else {
            Text("Download Audio Quality", style = MaterialTheme.typography.titleMedium)
            AudioQualityPreset.entries.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { app.settings.setAudioQualityPreset(preset) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.audioQualityPreset == preset,
                        onClick = { app.settings.setAudioQualityPreset(preset) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(preset.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Auto-compress to < 8 MB", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Shrinks larger videos for Discord/WhatsApp",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.autoCompressUnder8Mb,
                onCheckedChange = { app.settings.setAutoCompressUnder8Mb(it) }
            )
        }

        HorizontalDivider()

        Text("Compression Settings", style = MaterialTheme.typography.titleMedium)
        Text(
            "Default compression used when sharing a video from Gallery",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompressionMode.entries.forEach { entry ->
                FilterChip(
                    selected = settings.compressionMode == entry,
                    onClick = { app.settings.setCompressionMode(entry) },
                    label = { Text(entry.label) }
                )
            }
        }
        if (settings.compressionMode == CompressionMode.QUALITY) {
            CompressionQuality.entries.forEach { quality ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { app.settings.setCompressionQuality(quality) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.compressionQuality == quality,
                        onClick = { app.settings.setCompressionQuality(quality) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(quality.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            quality.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            var customMbText by remember(settings.compressionTargetMb) {
                mutableStateOf(settings.compressionTargetMb.toString())
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CompressionConfig.PRESET_MB_OPTIONS.forEach { mb ->
                    FilterChip(
                        selected = settings.compressionTargetMb == mb,
                        onClick = { app.settings.setCompressionTargetMb(mb) },
                        label = { Text("$mb MB") }
                    )
                }
            }
            OutlinedTextField(
                value = customMbText,
                onValueChange = { input ->
                    val filtered = input.filter { it.isDigit() }
                    customMbText = filtered
                    filtered.toIntOrNull()?.takeIf { it >= 1 }?.let {
                        app.settings.setCompressionTargetMb(it)
                    }
                },
                label = { Text("Custom target size (MB)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    app.settings.setOverrideCompressionWith8Mb(!settings.overrideCompressionWith8Mb)
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = settings.overrideCompressionWith8Mb,
                onCheckedChange = { app.settings.setOverrideCompressionWith8Mb(it) }
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "8 MB compression overrides compression setting",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "When checked, shared gallery videos always compress to < 8 MB instead of the setting above",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Auto-update yt-dlp", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Current version: ${settings.ytDlpVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.autoUpdateYtDlp,
                onCheckedChange = { app.settings.setAutoUpdateYtDlp(it) }
            )
        }

        OutlinedButton(
            onClick = {
                val req = OneTimeWorkRequestBuilder<YtDlpUpdateWorker>()
                    .setInputData(Data.Builder().putBoolean(YtDlpUpdateWorker.KEY_FORCE, true).build())
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .build()
                WorkManager.getInstance(context).enqueue(req)
                Toast.makeText(context, "Updating yt-dlp in background...", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Update yt-dlp now")
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Instagram Account", style = MaterialTheme.typography.titleMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (settings.saveInstagramCookies && hasCookies) {
                    TextButton(onClick = {
                        cookieStore.clearInstagramCookies()
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies { cm.flush() }
                        hasCookies = false
                        Toast.makeText(context, "Instagram cookies cleared", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Clear")
                    }
                }
                Button(
                    onClick = {
                        context.startActivity(Intent(context, InstagramLoginActivity::class.java))
                    },
                    enabled = settings.saveInstagramCookies,
                    modifier = Modifier.widthIn(min = 124.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    Text(if (hasCookies) "Re-sign in" else "Sign in")
                }
            }
        }
        Text(
            "Sign-in is not required for most downloads. You may only be prompted to sign in for private or restricted videos, or if Instagram rate-limits anonymous requests.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val next = !settings.saveInstagramCookies
                    app.settings.setSaveInstagramCookies(next)
                    if (!next) {
                        cookieStore.clearInstagramCookies()
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies { cm.flush() }
                        hasCookies = false
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = settings.saveInstagramCookies,
                onCheckedChange = { enabled ->
                    app.settings.setSaveInstagramCookies(enabled)
                    if (!enabled) {
                        cookieStore.clearInstagramCookies()
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies { cm.flush() }
                        hasCookies = false
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Save sign-in cookie", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (settings.saveInstagramCookies) {
                        "Keeps your session saved if sign-in is needed, until it expires."
                    } else {
                        "Don't save cookies — prompt to sign in only if Instagram requires it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (settings.saveInstagramCookies) {
            Text(
                if (hasCookies) {
                    "Session cookie saved (used only if an anonymous download is blocked or private)."
                } else {
                    "No session saved yet. Sign in above or whenever Instagram prompts you."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
