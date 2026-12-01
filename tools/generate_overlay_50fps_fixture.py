#!/usr/bin/env python3
"""Independent clear atlas-shaped decode workload; not a native stitch proof."""
import hashlib
import json
import struct
import subprocess
import sys
from fractions import Fraction
from pathlib import Path

def main(path: Path, fps: int = 50) -> None:
    if fps not in (25, 50): raise ValueError('unsupported fixture fps')
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
        "-f", "lavfi", "-i", f"testsrc2=size=1920x540:rate={fps}", "-t", "52",
        "-an", "-c:v", "libx265", "-preset", "ultrafast", "-crf", "32",
        "-pix_fmt", "yuv420p", "-tag:v", "hvc1",
        "-x265-params", f"pools=2:frame-threads=2:keyint={fps}:min-keyint={fps}:scenecut=0:bframes=0:repeat-headers=0:log-level=error",
        "-movflags", "+frag_keyframe+empty_moov+default_base_moof+skip_trailer",
        str(path),
    ], check=True)
    info = json.loads(subprocess.check_output([
        "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_streams",
        "-show_packets", "-show_entries",
        "stream=width,height,codec_name,avg_frame_rate,r_frame_rate,time_base,duration:packet=pts,duration",
        "-of", "json", str(path),
    ]))
    stream, = info["streams"]
    assert (stream["width"], stream["height"], stream["codec_name"]) == (1920, 540, "hevc")
    assert Fraction(stream["avg_frame_rate"]) == Fraction(stream["r_frame_rate"]) == fps
    assert Fraction(stream["duration"]) == 52
    packets = info["packets"]
    assert len(packets) == 52 * fps
    step = Fraction(1, fps) / Fraction(stream["time_base"])
    assert step.denominator == 1
    assert all(int(p["pts"]) == i * step and int(p["duration"]) == step for i, p in enumerate(packets))
    # The Android fixture adapter accepts exactly init + consecutive moof/mdat pairs.
    raw = path.read_bytes()
    at, boxes = 0, []
    while at < len(raw):
        size, kind = struct.unpack_from(">I4s", raw, at)
        assert 8 <= size <= len(raw) - at
        boxes.append(kind)
        at += size
    first = boxes.index(b"moof")
    assert boxes[:first] == [b"ftyp", b"moov"]
    assert boxes[first:] == [b"moof", b"mdat"] * 52
    print(json.dumps({"fixture": path.name, "sha256": hashlib.sha256(raw).hexdigest(),
                      "width": 1920, "height": 540, "fps": fps, "packets": len(packets),
                      "durationSeconds": 52, "fragments": 52, "nativeStitchProof": False}))

if __name__ == "__main__":
    main(Path(sys.argv[1]), int(sys.argv[2]) if len(sys.argv)>2 else 50)
