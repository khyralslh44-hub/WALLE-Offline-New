# Nature AI Director + AutoMall — Android

## Offline AI models
The Android build packages two local models into the APK:
- **MiniDirector 10-8-3**: the trained weights from the original `taste_example.json` are loaded from assets. Its three outputs influence shot keep/ranking, zoom, and speed decisions.
- **MobileNetV3-Small ImageNet**: exported to ONNX during GitHub Actions from the original export script and bundled with the 1,000 ImageNet labels. The app runs ONNX Runtime on the phone CPU and maps predictions conservatively to broad scene hints.

No model download is required after installation. The Android app does not request Internet permission.

## Android app behavior
- Select one or multiple local videos from the phone.
- AutoMall analyzes sampled frames, splits candidate segments, and scores image sharpness, exposure, and motion.
- ML Kit face detection, MiniDirector inference, and MobileNet scene classification are applied locally to representative frames from candidate shots.
- The detected face count is included in MiniDirector's feature vector before inference and also contributes to the shot-ranking score.
- Audio is decoded locally to PCM; a lightweight energy-envelope peak detector estimates BPM and snaps nearby candidate cut boundaries to detected beats when a stable rhythm is found. Clips without a detectable beat retain their original cut points.
- The MiniDirector keep output contributes to shot ranking; zoom and speed outputs are applied as Media3 effects when their confidence thresholds are met.
- Up to 12 selected segments are rendered in chronological order to portrait 1080×1920 MP4.
- The exported duration is based on the chosen clips and applied speed changes, not a fixed 14-second target.
- Unchecking AutoMall preserves the simple full-clip composition path.

## Important fidelity notes
- The original MiniDirector weights and network dimensions are preserved. The Android feature adapter currently derives some inputs from the available phone-side measurements; audio-energy and forward-divergence inputs remain neutral placeholders; face count is measured locally with ML Kit, while motion/sharpness/exposure/duration are measured or approximated. Therefore this is a native inference integration, not yet a bit-for-bit port of every OpenCV feature extractor in the Python pipeline.
- The MobileNet model is the original project's optional pretrained ImageNet MobileNetV3-Small classifier, not a custom detector. It predicts one broad ImageNet class per sampled representative frame; it does not provide bounding boxes or object tracking.
- The original Python training/feedback optimizer is not yet ported to Android. The APK currently runs inference using the saved trained weights; it does not retrain MiniDirector from in-app user feedback.
- Advanced FFmpeg effects from the Python editor (full stabilization, advanced denoise/loudness pipeline, and complete template/HUD controls) are not all ported into this Android build. Beat estimation here is a lightweight energy-based approximation, not a professional multi-band beat tracker; it does not yet synchronize a soundtrack across different source videos.

## Build
Workflow: `.github/workflows/build-automall-android.yml`.
The workflow extracts the original MiniDirector weights, exports MobileNet ONNX, bundles both assets, then builds the APK.
