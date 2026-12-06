# AutoMall Walkthrough Engine (optional module)

This is a separate first implementation for the Nature AI Director project. It does not replace or modify the original editor.

## Current scope
- Reads one long video or multiple source videos.
- Samples frames and estimates scene boundaries using frame-to-frame visual change.
- Scores candidate scenes using sharpness, exposure, and motion.
- Selects a quality-ranked set while restoring chronological order.
- Produces a portrait 1080x1920 H.264 render and optional simple REC HUD overlay.
- The output duration is derived from the selected source-shot durations; there is no fixed 14-second target.

## Requirements
- Python 3.10+
- FFmpeg and ffprobe available on PATH
- Install Python packages: `pip install -r requirements.txt`

## Run
```bash
python automall_engine.py input.mp4 -o output.mp4
python automall_engine.py lobby.mp4 shop.mp4 details.mp4 --hud -o walkthrough.mp4
```

## Important current limitations
This is the initial standalone analysis/rendering module, not yet wired into the Android UI or the existing Nature AI Director pipeline. It currently concatenates selected clips without crossfade and renders video-only (source audio is not yet carried through). The HUD uses FFmpeg's default font. These are explicit follow-up integration items, not completed features. A real APK also requires the Android app layer to expose video picking and invoke a supported native/embedded processing backend.
