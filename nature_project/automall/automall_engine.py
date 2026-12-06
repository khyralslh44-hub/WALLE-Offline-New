#!/usr/bin/env python3
"""AutoMall walkthrough editor - standalone optional engine for Nature AI Director.

Requires: ffmpeg, ffprobe, opencv-python, numpy.
This module is deliberately separate; it does not replace Nature AI Director.
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import subprocess
import tempfile
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Iterable

import cv2
import numpy as np


@dataclass
class Shot:
    source: str
    start: float
    end: float
    score: float
    sharpness: float
    exposure: float
    motion: float

    @property
    def duration(self) -> float:
        return max(0.0, self.end - self.start)


def run(cmd: list[str]) -> str:
    p = subprocess.run(cmd, check=True, stdout=subprocess.PIPE,
                       stderr=subprocess.PIPE, text=True)
    return p.stdout.strip()


def probe(path: Path) -> dict:
    data = json.loads(run([
        "ffprobe", "-v", "error", "-show_entries",
        "format=duration:stream=codec_type,width,height,r_frame_rate",
        "-of", "json", str(path)
    ]))
    duration = float(data.get("format", {}).get("duration", 0) or 0)
    if duration <= 0:
        raise ValueError(f"تعذر قراءة مدة الفيديو: {path}")
    streams = data.get("streams", [])
    video = next((s for s in streams if s.get("codec_type") == "video"), {})
    audio = any(s.get("codec_type") == "audio" for s in streams)
    return {"duration": duration, "width": video.get("width", 0),
            "height": video.get("height", 0), "has_audio": audio}


def frame_metrics(frame: np.ndarray) -> tuple[float, float]:
    gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
    sharp = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    exposure = float(np.mean(gray))
    return sharp, exposure


def analyze_video(path: Path, min_shot: float = 1.1,
                  sample_step: float = 0.4) -> list[Shot]:
    meta = probe(path)
    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        raise ValueError(f"لا يمكن فتح الفيديو: {path}")
    fps = cap.get(cv2.CAP_PROP_FPS) or 25.0
    duration = meta["duration"]
    samples: list[tuple[float, float, float, float]] = []
    previous = None
    t = 0.0
    while t < duration:
        cap.set(cv2.CAP_PROP_POS_MSEC, t * 1000)
        ok, frame = cap.read()
        if ok:
            h, w = frame.shape[:2]
            frame = cv2.resize(frame, (min(320, w), max(1, int(h * min(320, w) / w))))
            sharp, exposure = frame_metrics(frame)
            gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
            motion = 0.0 if previous is None else float(
                cv2.absdiff(gray, previous).mean())
            samples.append((t, sharp, exposure, motion))
            previous = gray
        t += sample_step
    cap.release()
    if not samples:
        return [Shot(str(path), 0.0, duration, 0.0, 0.0, 0.0, 0.0)]

    # Detect broad scene changes from sampled frame-to-frame visual difference.
    cuts = [0.0]
    for i in range(1, len(samples)):
        if samples[i][3] > 26 and samples[i][0] - cuts[-1] >= min_shot:
            cuts.append(samples[i][0])
    cuts.append(duration)

    shots: list[Shot] = []
    for a, b in zip(cuts, cuts[1:]):
        if b - a < min_shot:
            continue
        rows = [r for r in samples if a <= r[0] < b]
        if not rows:
            continue
        sharp = float(np.median([r[1] for r in rows]))
        exposure_values = [r[2] for r in rows]
        exposure = float(np.mean(exposure_values))
        motion = float(np.mean([r[3] for r in rows]))
        # Normalize metrics so one unusually sharp scene cannot dominate.
        sharp_score = min(1.0, math.log1p(sharp) / math.log1p(500))
        light_score = max(0.0, 1.0 - abs(exposure - 128.0) / 128.0)
        motion_score = max(0.0, 1.0 - abs(motion - 9.0) / 45.0)
        score = 0.55 * sharp_score + 0.30 * light_score + 0.15 * motion_score
        shots.append(Shot(str(path), a, b, score, sharp, exposure, motion))

    if not shots:
        rows = samples
        shots = [Shot(str(path), 0.0, duration,
                      0.5, float(np.median([r[1] for r in rows])),
                      float(np.mean([r[2] for r in rows])),
                      float(np.mean([r[3] for r in rows])))]
    return shots


def select_shots(shots: list[Shot], max_shots: int = 12,
                 min_duration: float = 1.1) -> list[Shot]:
    candidates = [s for s in shots if s.duration >= min_duration]
    if not candidates:
        candidates = shots[:]
    # Keep a chronological, representative spread while prioritizing quality.
    candidates.sort(key=lambda s: (s.source, s.start))
    if len(candidates) <= max_shots:
        return candidates
    ranked = sorted(candidates, key=lambda s: s.score, reverse=True)[:max_shots]
    keep = { (s.source, round(s.start, 3)) for s in ranked }
    return [s for s in candidates if (s.source, round(s.start, 3)) in keep]


def render(shots: list[Shot], output: Path, width: int = 1080,
           height: int = 1920, fps: int = 30, crf: int = 21,
           transition: float = 0.4, hud: bool = False) -> dict:
    if not shots:
        raise ValueError("لم يتم العثور على لقطات صالحة")
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise RuntimeError("FFmpeg غير مثبت")
    with tempfile.TemporaryDirectory(prefix="automall_") as tmp:
        tmpdir = Path(tmp)
        clips = []
        for i, shot in enumerate(shots):
            clip = tmpdir / f"clip_{i:03d}.mp4"
            filters = (f"scale={width}:{height}:force_original_aspect_ratio=increase,"
                       f"crop={width}:{height},setsar=1,fps={fps},"
                       "eq=contrast=1.12:brightness=0.01:saturation=1.16:gamma=0.94")
            if hud:
                filters += (",drawbox=x=35:y=210:w=190:h=64:color=black@0.35:t=fill,"
                            "drawtext=text='REC':x=55:y=228:fontsize=30:fontcolor=white")
            cmd = [ffmpeg, "-y", "-ss", f"{shot.start:.3f}", "-i", shot.source,
                   "-t", f"{shot.duration:.3f}", "-vf", filters,
                   "-an", "-c:v", "libx264", "-preset", "medium",
                   "-crf", str(crf), "-pix_fmt", "yuv420p", str(clip)]
            subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL,
                           stderr=subprocess.PIPE)
            clips.append(clip)

        # Use a deterministic concat stage; the configured transition length is
        # retained in the report. Crossfades can be enabled in a later renderer
        # adapter without changing shot analysis or the Nature AI engine.
        listfile = tmpdir / "concat.txt"
        listfile.write_text("".join(f"file '{p.as_posix()}'\n" for p in clips),
                            encoding="utf-8")
        output.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run([ffmpeg, "-y", "-f", "concat", "-safe", "0",
                        "-i", str(listfile), "-c", "copy", str(output)],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    total = sum(s.duration for s in shots)
    return {"output": str(output), "shots": len(shots),
            "duration_seconds_before_transition_adjustment": round(total, 2),
            "transition_seconds_configured": transition,
            "hud_enabled": hud}


def main() -> None:
    ap = argparse.ArgumentParser(description="AutoMall optional walkthrough engine")
    ap.add_argument("videos", nargs="+", help="One or more source video paths")
    ap.add_argument("-o", "--output", default="automall_walkthrough.mp4")
    ap.add_argument("--max-shots", type=int, default=12)
    ap.add_argument("--hud", action="store_true")
    ap.add_argument("--report", default="automall_report.json")
    args = ap.parse_args()

    all_shots: list[Shot] = []
    for name in args.videos:
        path = Path(name).expanduser().resolve()
        if not path.is_file():
            raise FileNotFoundError(path)
        all_shots.extend(analyze_video(path))
    chosen = select_shots(all_shots, max_shots=max(1, args.max_shots))
    result = render(chosen, Path(args.output).expanduser().resolve(),
                    hud=args.hud)
    result["selected_shots"] = [asdict(s) for s in chosen]
    Path(args.report).write_text(json.dumps(result, ensure_ascii=False, indent=2),
                                 encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
