# QuickSave — Agent Instructions

> **MANDATORY LIVING DOCUMENTATION RULE:**
> Before finishing any code or config change, update `README.md` and `DEV_NOTES.md` in the same change and verify `lint-dev-notes.ps1` exits `0`. Add newly discovered hard invariants or traps to `AGENTS.md`. Never leave critical findings only in chat history.

---

## Commands

```powershell
# Run active unit tests (UrlExtractorTest)
.\gradlew.bat :app:testDebugUnitTest

# Build Debug APK (outputs app\build\outputs\apk\debug\app-debug.apk)
.\gradlew.bat :app:assembleDebug

# Install Debug APK on connected arm64-v8a device
.\gradlew.bat :app:installDebug

# Default: push/install updated Debug APK to user's phone (SM-S916W) via adb-wifi
$ep = powershell -NoProfile -ExecutionPolicy Bypass -File "$env:USERPROFILE\.gemini\config\scripts\adb-wifi.ps1" -Quiet
adb -s $ep install -r app\build\outputs\apk\debug\app-debug.apk
```

---

## Critical Invariants & Guardrails

1. **Active source root is `app/src/main/java/`, NOT `app/src/main/kotlin/`:** `app/src/main/kotlin/com/quicksave/app/` (plus `test/kotlin` and `androidTest/kotlin`) is unused Android CLI template boilerplate. Always edit under `app/src/main/java/com/quicksave/app/`.
2. **`useLegacyPackaging = true` & `arm64-v8a` ABI (`app/build.gradle.kts`):** `packaging.jniLibs.useLegacyPackaging = true` is mandatory so `youtubedl-android` can extract and execute bundled Python/FFmpeg `.so` binaries; disabling it breaks `YoutubeDL.init()` at runtime. APK targets `arm64-v8a` only (will not install on x86_64 emulators unless `x86_64` is added).
3. **Async `ytDlpReady` gate:** Always `await()` `QuickSaveApp.ytDlpReady` before calling `YoutubeDL` in any worker (`DownloadWorker`, `YtDlpUpdateWorker`), since `YoutubeDL.init()` and `FFmpeg.init()` run asynchronously on `Dispatchers.IO` in `QuickSaveApp.onCreate()`.
4. **Foreground service (`dataSync`) contract (`targetSdk 35`):** `DownloadWorker.setForeground()` requires `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`, `SystemForegroundService` merged with `foregroundServiceType="dataSync"` in `AndroidManifest.xml`, and `ForegroundInfo(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)` on API 29+.
5. **Subprocess cancellation & temp cleanup:** Pass `id.toString()` to `YoutubeDL.execute()` and call `YoutubeDL.getInstance().destroyProcessById(id.toString())` on cancellation. Always delete `cacheDir/dl_<workId>` in `finally` so raw/intermediate videos do not fill app cache.
6. **Media3 `Transformer` Main Looper requirement:** `VideoCompressor.runTransformer()` must run `Transformer.start()`, polling, and `cancel()` on `Dispatchers.Main` (`Handler(Looper.getMainLooper())`) — do not move to `Dispatchers.IO`.
7. **Instagram anonymous-first cookie policy:** Never pass `CookieStore` cookies on initial Instagram downloads unless `forceCookies = true`; only retry with `--cookies` after `UrlExtractor.isInstagramAuthError()` fails, or launch `InstagramLoginActivity` if no cookies are saved.

---

## Repository & Documentation Map

| File | Purpose |
|---|---|
| `AGENTS.md` | Hard invariants, commands, and agent workflow rules |
| `README.md` | User-facing setup, build/install, usage, and troubleshooting |
| `DEV_NOTES.md` | Developer facts, file map with line numbers, extension points, gotchas |
| `app/build.gradle.kts` | Module config (`arm64-v8a`, `useLegacyPackaging = true`, `youtubedl-android`, Media3) |
| `app/src/main/AndroidManifest.xml` | Permissions, `ShareReceiverActivity`, `InstagramLoginActivity`, `SystemForegroundService` |
| `app/src/main/java/com/quicksave/app/` | Active Kotlin source root (UI, workers, MediaStore, compressor, cookies) |
| `app/src/test/java/com/quicksave/app/UrlExtractorTest.kt` | Active JUnit4 unit tests |
| `app/src/main/kotlin/` | Unused Android CLI template boilerplate (do not edit) |
