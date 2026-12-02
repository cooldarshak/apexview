#!/usr/bin/env bash
# Reuse the same audited FFmpeg distribution for all proof hosts.
set -euo pipefail
ready() {
  command -v ffprobe >/dev/null &&
    ffmpeg -hide_banner -decoders | grep -w hevc >/dev/null &&
    ffmpeg -hide_banner -encoders | grep -w libx265 >/dev/null &&
    ffmpeg -hide_banner -filters | grep -w drawtext >/dev/null
}
if ! ready; then
  dir="${RUNNER_TEMP:?}/pitwall-ffmpeg"
  archive="$RUNNER_TEMP/pitwall-ffmpeg-cache/ffmpeg.tar.xz"
  mkdir -p "$dir" "$(dirname "$archive")"
  release=autobuild-2026-11-18-12-39
  asset=ffmpeg-n8.1.3-36-ge22a4510c9-linux64-gpl-8.1.tar.xz
  sha=fce424851b0a982bdd4ac4e96f0e7b32cf29de999e54500676d41ad175ed0c79
  check() { printf '%s  %s\n' "$sha" "$1" | sha256sum --check --status; }
  if ! check "$archive"; then
    rm -f "$archive" "$archive.partial"
    curl --fail --location --retry 2 --retry-max-time 180 --max-time 120 \
      "https://github.com/BtbN/FFmpeg-Builds/releases/download/$release/$asset" -o "$archive.partial"
    check "$archive.partial"
    mv "$archive.partial" "$archive"
  fi
  check "$archive"
  tar -xJf "$archive" -C "$dir" --strip-components=1
  export PATH="$dir/bin:$PATH"
  echo "$dir/bin" >> "${GITHUB_PATH:?}"
fi
ready
ffmpeg -version > "$RUNNER_TEMP/ffmpeg-version.txt"
head -n 1 "$RUNNER_TEMP/ffmpeg-version.txt"
ffprobe -version | sed -n '1p'
