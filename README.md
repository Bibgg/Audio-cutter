# Audio Cutter (Android)

A modular Kotlin Android audio utility. The initial implementation focuses on privacy-friendly local media access and Android's native media pipeline; no server or account is required.

## Features

- Pick audio and video using Android's Storage Access Framework (no broad storage permission needed).
- Trim compatible audio tracks by start/end time and preview them.
- Extract compatible audio tracks from video to M4A/AAC.
- Save exports to `Music/AudioCutter` through MediaStore.
- Build debug APK and release AAB with GitHub Actions.

## Current media engine limits

This first version uses `MediaExtractor` and `MediaMuxer` to remux encoded audio without re-encoding. It supports source audio codecs accepted by the Android device and M4A/AAC output when the source track is AAC. It does **not** yet encode arbitrary sources to MP3, mix/merge multiple clips, apply gain/fades, or provide a full saved-library player. Those operations require a separately licensed/maintained codec pipeline and additional UI; they are not represented as completed features here.

## Build

- Android Studio: open this repository, sync Gradle, then run the `app` configuration.
- Local command: `gradle assembleDebug bundleRelease` (the workflow installs Gradle; this repository's `gradlew` delegates to the installed Gradle executable).
- Output: `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/bundle/release/app-release.aab`.

## GitHub Actions

Push to `main` or run **Actions → Android Build → Run workflow**. Download the `audio-cutter-builds` artifact from the workflow run. It contains the debug APK and release AAB.

## Signing later

For Play Store distribution, create an upload keystore locally and store it as GitHub Actions secrets (for example `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`). Decode the keystore to a temporary runner file, configure `signingConfigs.release` using those secrets, and remove the file in an `always()` cleanup step. Never commit the keystore or passwords. The current release bundle is unsigned and suitable for build verification only.

## Project layout

- `app/src/main/java/com/bigico/audiocutter/MainActivity.kt` — UI and document pickers.
- `app/src/main/java/com/bigico/audiocutter/MediaEngine.kt` — native trim/extract engine.
- `app/src/main/AndroidManifest.xml` — app entry point.
- `.github/workflows/build.yml` — CI build and artifact upload.

## License

Apache-2.0. Add the full license text before publishing a release.
