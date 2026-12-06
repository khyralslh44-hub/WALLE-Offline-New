# Nature AI Director + AutoMall — Android

## Android integration added
- The app keeps the normal full-clip composition path.
- AutoMall is an optional mode controlled by the in-app checkbox.
- When enabled, AutoMall analyzes each selected video locally on the phone at 0.5-second intervals.
- It estimates scene boundaries using frame-to-frame visual difference and scores segments using edge sharpness, exposure balance, and motion.
- It selects up to 12 higher-scoring segments, restores their original chronological order, and renders them as a portrait 1080×1920 MP4.
- The output duration is the sum of the selected segment durations; there is no fixed 14-second target.
- Both modes use AndroidX Media3 Transformer and preserve the source audio stream where supported by the input/export path.

## Offline behavior
- No Internet permission is requested by the Android app.
- Analysis and export run on the device after installation.
- Internet is only needed during the cloud build to download Gradle/Android dependencies.

## Important scope and limitations
- This commit ports the AutoMall scene-selection core into native Kotlin so it can run inside the APK; it does not execute the Python module inside Android.
- The Nature Python project files remain preserved in the repository. The Python neural mini-director and optional MobileNet ONNX semantic model have not yet been ported into this APK.
- Current scene analysis is a lightweight heuristic (visual-change, edge, exposure, and motion scoring), not object detection, semantic recognition, or object tracking.
- Advanced FFmpeg-only effects from the original template (denoise/loudness normalization, crossfade, animated zoompan, and full HUD design) are not yet implemented in the Android renderer.
- This is a build candidate; it must still pass the Android CI build and a real-device playback/export test before it can be called complete.

## Build
GitHub Actions workflow: `.github/workflows/build-automall-android.yml`.
