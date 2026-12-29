# QuickSave

Android share-sheet and URL-paste video downloader powered by `yt-dlp` (`youtubedl-android`), with optional `<8 MB` hardware H.264 compression (Media3 `Transformer`) and anonymous-first Instagram support.

## Setup & Start
1. **Prerequisites:** Android 8.0+ (`arm64-v8a`) device and JDK 17.
2. **Build & Install:**
   ```powershell
   .\gradlew.bat :app:assembleDebug
   .\gradlew.bat :app:installDebug
   ```
3. **Usage:**
   - **Download:** Share any video link to **QuickSave** from another app, or paste a URL in the **Downloads** tab and tap **Download**.
   - **Compress:** Share a video from your Gallery to **QuickSave** (uses your **Compression Settings**, defaulting to **Lossless**), or open the **Compress** tab (or tap **Compress** on a completed download) to pick a quality preset or target storage size.
   - **Save Location, Format & Theme:** Open **Settings** to pick a custom save folder (defaults to `/Download`), switch download format between **Video** and **Audio** (with format-specific quality presets), or switch between **System**, **Light**, and **Dark** themes.

## What a Good Run Looks Like
- An ongoing progress notification appears with a **Cancel** action.
- On completion, a notification confirms the save, the MP4 appears in `/Download`, and tapping the entry in **Downloads** opens it in your video player.

## Troubleshooting
- **Instagram asks to sign in:** Tap **Sign in & Retry** on the card (or notification). Enable **Settings** → **Instagram Account** → **Save sign-in cookie** if you want to keep your session saved across downloads; if a saved cookie later expires, QuickSave explicitly notifies you that the cookie expired and prompts you to sign in again.
- **Download fails on a newly broken site:** Open **Settings** -> **Update yt-dlp now** to pull the latest `STABLE` extractor.
- **APK won't install on emulator:** The build targets `arm64-v8a` only; use a physical `arm64-v8a` device or an ARM64 emulator.
