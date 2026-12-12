#!/usr/bin/env python3
"""Decode the one/two/one outputs of the real archive replay test through one FFmpeg stream."""

import argparse
import json
from pathlib import Path
import subprocess


def command(args, data=None):
    result = subprocess.run(args, input=data, capture_output=True, check=True, timeout=60)
    if result.stderr:
        raise ValueError(result.stderr.decode(errors="replace"))
    return result.stdout


def decode(directory):
    groups = [
        command(["ffmpeg", "-v", "error", "-i", str(directory / f"a26_resize_{n}.mp4"),
                 "-map", "0:v:0", "-c:v", "copy", "-bsf:v", "hevc_mp4toannexb", "-f", "hevc", "pipe:1"])
        for n in range(3)
    ]
    stream = b"".join(groups)
    frames = json.loads(command(["ffprobe", "-v", "error", "-f", "hevc", "-show_frames",
                                "-show_entries", "frame=width,height,key_frame", "-of", "json", "pipe:0"], stream))["frames"]
    if len(frames) != 150 or any(not frames[i]["key_frame"] for i in (0, 50, 100)):
        raise ValueError("Expected three independent groups of 50 pictures")
    width, height = frames[0]["width"], frames[0]["height"]
    for i, frame in enumerate(frames):
        expected = (width * (2 if 50 <= i < 100 else 1), height)
        if (frame["width"], frame["height"]) != expected:
            raise ValueError(f"Incorrect output size at frame {i}")
    # These test fragments repeat the identical closed GOP for the retained
    # camera. Comparing all pixels detects a switched slot or stale picture.
    def main_plane(data):
        return command(["ffmpeg", "-v", "error", "-xerror", "-threads", "1", "-f", "hevc", "-i", "pipe:0",
                        "-vf", f"crop={width}:{height}:0:0,format=gray", "-fps_mode", "passthrough",
                        "-f", "rawvideo", "pipe:1"], data)
    retained = main_plane(stream)
    reference = main_plane(groups[0])
    if len(reference) != width * height * 50 or retained != reference * 3:
        raise ValueError("Retained main camera pixels differ from the repeated source")
    return {"frames": len(frames), "widths": [width, 2 * width, width], "height": height,
            "retainedLuma": "EXACT", "scope": "HOST_HEVC_DECODE_ONLY"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="GRANDVISOR_HEVC_OUTPUT_PARAMETER_DIR used by the JVM fixture")
    print(json.dumps(decode(parser.parse_args().directory)))
