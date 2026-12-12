#!/usr/bin/env python3
"""Independently decode a fixed one-to-two-camera Rust HEVC replay switch."""
import argparse
from pathlib import Path
from tempfile import TemporaryDirectory

from synthetic_memory.m75_native_fixture import FRAMES, FPS, TILE, generate, hashes, packet_timeline, require, run


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("probe", type=Path, help="compiled m75_atlas_probe executable")
    options = cli.parse_args()
    with TemporaryDirectory(prefix="grandvisor-fixed-atlas-") as directory:
        root = Path(directory)
        inputs = root / "inputs"
        inputs.mkdir()
        output = root / "native"
        sources = inputs / "uniform"
        generate(sources, 2, False)
        for camera_state in ("reserved_empty", "reserved_filled"):
            run([options.probe.resolve(), inputs, output, camera_state])
        initial = (output / "reserved_empty-init.mp4").read_bytes()
        require(initial == (output / "reserved_filled-init.mp4").read_bytes(), "decoder initialization changed")
        stream = output / "switch.mp4"
        stream.write_bytes(initial + (output / "reserved_empty-fragment-0.m4s").read_bytes()
                           + (output / "reserved_filled-fragment-1.m4s").read_bytes())
        width, height = TILE
        dims, clock = packet_timeline(stream, FPS)
        require(dims == (2 * width, height), "fixed coded geometry changed")
        require(clock == packet_timeline(sources / "feed-0.mp4", FPS)[1], "programme clock changed")
        main = hashes(sources / "feed-0.mp4")
        camera = hashes(sources / "feed-1.mp4")
        require(len(main) == len(camera) == FRAMES and main != camera, "distinct aligned source frames required")
        require(hashes(stream, (0, 0, width, height)) == main, "main picture changed at the boundary")
        secondary = hashes(stream, (width, 0, width, height))
        half = FRAMES // 2
        require(secondary == main[:half] + camera[half:], "new camera did not enter at the exact programme time")
        print(f"A25_FIXED_ATLAS_PASS frames={FRAMES} continuous_programme=true "
              f"first_camera_frame={half} unchanged_init=true scope=HOST_SOFTWARE_DECODE")


if __name__ == "__main__":
    main()
