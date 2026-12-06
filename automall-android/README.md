# Nature AI Director — Android build

This is a standalone Android application module in `automall-android/`, separate from the existing Nature Python source tree.

## Current Android functionality
- Pick one or multiple local video files through Android's system document picker.
- Read the real duration of each selected source.
- Compose the selected clips in the order selected, retaining their natural duration (no fixed 14-second target).
- Export a portrait 1080×1920 MP4 locally using AndroidX Media3 Transformer.
- Share the exported MP4 using Android's secure FileProvider.

## Offline and privacy
The app does not request Internet permission. Video processing runs on the device after installation; Gradle downloads dependencies only during the cloud build.

## Important scope note
This is the first native Android editing shell and sequential clip-composition path. It does **not yet** port the Python AutoMall shot-scoring/scene-boundary detector, audio denoise/loudness chain, HUD, or crossfade transitions into Android. The Python engine remains a separate prototype under `nature_project/automall/`. Do not describe this APK as containing the complete AI director until those features are ported and verified.

## Build
The GitHub Actions workflow `.github/workflows/build-automall-android.yml` builds `automall-android/app/build/outputs/apk/debug/app-debug.apk` and uploads it as the `Nature-AI-Director-APK` artifact.
