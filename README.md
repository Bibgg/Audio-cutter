# Audio Cutter (Android)

A Kotlin Android media utility using Android's local media APIs. No account, backend, or network connection is needed for media processing.

## Implemented in this initial MVP

- Audio file picker via Android's Storage Access Framework.
- Audio preview with Android `MediaPlayer`.
- Start/end trimming of compatible encoded audio tracks.
- Extract the existing audio stream from a selected video file.
- Save M4A output in `Music/AudioCutter` (MediaStore on Android 10+, legacy Music directory on Android 6–9).
- Debug APK and release AAB build workflow with artifact upload.

## Media engine / limitations

The first engine uses `MediaExtractor` + `MediaMuxer` to remux encoded samples without decoding/re-encoding. This is fast and avoids quality loss, but is not a universal transcoder: the input audio codec must be supported by the device and muxer, and M4A output is best supported for AAC audio.

**Not implemented yet:** MP3 encoding, conversion from arbitrary audio codecs to AAC, joining multiple clips, volume boost, fade-in/fade-out, and a saved-file browser with share/delete. These were part of the requested roadmap, but are not falsely marked complete in this MVP. A codec pipeline with a maintained distribution and clear license review is needed for those.

## Permissions and file access

- Audio/video inputs use the Storage Access Framework (`OpenDocument`), so the user grants access to selected files. This avoids requesting broad `READ_MEDIA_AUDIO` / `READ_MEDIA_VIDEO` permissions on Android 13+.
- Android 10+ exports use MediaStore and do not need broad storage permission.
- Android 6–9 exports request `WRITE_EXTERNAL_STORAGE` at runtime; the manifest caps it at API 28.

## Build locally

Open the repository in Android Studio, allow Gradle sync, and run the `app` configuration.

For a local command-line build, install Gradle 8.9 and JDK 17, then run:

```sh
gradle assembleDebug bundleRelease
```

The checked-in `gradlew` is a lightweight CI shim that delegates to the Gradle executable installed by `gradle/actions/setup-gradle`; it is not the standard binary Gradle Wrapper distribution. In CI the workflow makes it executable and runs the requested `./gradlew assembleDebug bundleRelease` command.

Outputs:
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release AAB: `app/build/outputs/bundle/release/app-release.aab`

## GitHub Actions and artifacts

A push to `main`, pull request, or manual workflow run builds the APK and AAB. Open the repository's **Actions** tab, select **Android Build**, open a successful run, and download the `audio-cutter-builds` artifact ZIP. It contains both outputs. Artifacts are retained for 14 days.

## Release signing later

The current release AAB is unsigned. For Play Store upload, create an upload keystore locally and add GitHub Actions secrets such as `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Then decode the keystore to a temporary runner file, configure `signingConfigs.release` in `app/build.gradle.kts`, use it for the release build, and delete the temporary file in an `always()` cleanup step. Never commit the keystore or passwords.

## Project structure

- `app/src/main/java/com/bigico/audiocutter/MainActivity.kt` — simple UI, pickers, preview and export actions.
- `app/src/main/java/com/bigico/audiocutter/MediaEngine.kt` — native trim/extract engine and MediaStore saving.
- `app/src/main/AndroidManifest.xml` — launcher activity and legacy storage permission.
- `.github/workflows/build.yml` — build and artifact upload.
- `LICENSE` — MIT license.
