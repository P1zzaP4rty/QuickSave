# QuickSave — Developer Notes

## What It Is
QuickSave is an Android (`com.quicksave.app`) share-sheet and URL-paste video downloader powered by `youtubedl-android` (`yt-dlp` + FFmpeg), with optional `<8 MB` hardware H.264 compression via Media3 `Transformer` and anonymous-first Instagram WebView cookie fallback.

## Architecture
- **Entry Points:** `ShareReceiverActivity` (`ACTION_SEND` `text/plain` for URLs -> `DownloadWorker`; `video/*` -> `CompressWorker` using `effectiveGalleryCompressionConfig()`); `MainActivity` provides a swipeable 3-tab `HorizontalPager` Compose UI (`Downloads`, `Compress`, `Settings`).
- **Pipeline (`DownloadWorker`):** Awaits `QuickSaveApp.ytDlpReady`, promotes to `dataSync` foreground service, runs `YoutubeDL.execute()` on a daemon thread, retries Instagram with `CookieStore` on auth failure (or prompts `InstagramLoginActivity`), optionally compresses via `VideoCompressor`, saves to `/Download` via `MediaStoreSaver`, and cleans `cacheDir/dl_<workId>` in `finally`.
- **Compression (`CompressWorker` + `VideoCompressor`):** `CompressWorker.stageAndEnqueueFromUri()` opens a `ParcelFileDescriptor` synchronously before `ShareReceiverActivity.finish()`, stages the video to `cacheDir/compress_<recordId>`, runs `VideoCompressor.compress()` (quality presets including HEVC `LOSSLESS`, or arbitrary MB `STORAGE_SPACE` target), saves to `/Download`, and cleans up `cacheDir/compress_<recordId>` in `finally`.
- **Auto-Updates:** `YtDlpUpdateWorker` runs daily via WorkManager (`"ytdlp_auto_update"`) and on manual trigger.

## File Map
- `app/src/main/AndroidManifest.xml:1-58` — Permissions, `ShareReceiverActivity`, `InstagramLoginActivity`, `dataSync` service.
- `app/src/main/java/com/quicksave/app/QuickSaveApp.kt:28-105` — Async `YoutubeDL`/`FFmpeg` init (`ytDlpReady`), notification channels, `YtDlpUpdateWorker` schedule.
- `app/src/main/java/com/quicksave/app/ShareReceiverActivity.kt:1-33` — Transparent `ACTION_SEND` receiver.
- `app/src/main/java/com/quicksave/app/MainActivity.kt:81-465` — Compose UI (`DownloadsTab`, `DownloadRecordCard`, `SettingsTab`).
- `app/src/main/java/com/quicksave/app/InstagramLoginActivity.kt:1-147` — WebView login capturing `sessionid=` cookies (clears WebView cookies when `saveInstagramCookies` is false or cookie expired).
- `app/src/main/java/com/quicksave/app/worker/DownloadWorker.kt:47-512` — Foreground download (Video/Audio), IG auth fallback with expired-cookie detection, compression, save.
- `app/src/main/java/com/quicksave/app/worker/CompressWorker.kt:1-315` — Foreground `dataSync` video compression worker (`stageAndEnqueueFromUri`, `MediaStoreSaver`, cleanup).
- `app/src/main/java/com/quicksave/app/worker/YtDlpUpdateWorker.kt:1-43` — Periodic/manual `yt-dlp` `STABLE` updater.
- `app/src/main/java/com/quicksave/app/util/VideoCompressor.kt:1-279` — Media3 `Transformer` quality (`LOSSLESS` HEVC, 1080p/720p/480p H.264) and target-MB compressor.
- `app/src/main/java/com/quicksave/app/util/MediaStoreSaver.kt:1-106` — Saves MP4 to `/Download` (default) or user-selected SAF tree URI.
- `app/src/main/java/com/quicksave/app/util/CookieStore.kt:1-36` — Netscape `filesDir/instagram_cookies.txt`.
- `app/src/main/java/com/quicksave/app/util/UrlExtractor.kt:1-77` — URL extraction, source detection, IG auth error match.
- `app/src/main/java/com/quicksave/app/data/AppSettings.kt:1-306` — `DownloadMediaType`, `QualityPreset`, `AudioQualityPreset`, `ThemeMode`, `CompressionConfig`, save folder URI, and `SharedPreferences("quicksave_prefs")`.
- `app/src/main/java/com/quicksave/app/data/DownloadHistoryStore.kt:1-138` — `filesDir/history.json` (max 100) + `StateFlow` (includes `isCompression`, `originalSizeBytes`, `mimeType`).
- `app/src/test/java/com/quicksave/app/UrlExtractorTest.kt:1-60` — Active JUnit4 unit tests.

## How to Run
- **Unit tests:** `.\gradlew.bat :app:testDebugUnitTest`
- **Build Debug APK:** `.\gradlew.bat :app:assembleDebug`
- **Install on device:** `.\gradlew.bat :app:installDebug`

## Extension Points
- **New quality preset:** Add to `QualityPreset` in `AppSettings.kt` (`yt-dlp` format string).
- **New platform auth/URL rule:** Extend `UrlExtractor.kt` and add cases to `UrlExtractorTest.kt`.

## Roadmap
- Remove dead `app/src/main/kotlin/` template boilerplate and unused `navigation3` dependencies.

## Gotchas
- **Dead `kotlin/` source root:** Active code is in `app/src/main/java/`, not `app/src/main/kotlin/`.
- **`useLegacyPackaging = true`:** Required in `app/build.gradle.kts` for `youtubedl-android` native libs.
- **API 26–28 storage:** `MediaStoreSaver` writes directly to `/Download` on API < 29 without `WRITE_EXTERNAL_STORAGE` declared; works permission-free on API 29+.
