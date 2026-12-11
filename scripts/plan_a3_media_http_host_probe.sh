#!/usr/bin/env bash
# Exercise the exact Android-only authorized transport's pure host tests.
# No remote server, login, DRM, credential material or Android claim.
set -euo pipefail
cd "$(dirname "$0")/.."
native="$PWD/native/architecture-g"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir "$work/src"
cp "$native"/src/{media_http,media_delivery,bmff}.rs "$work/src/"
cp "$native/Cargo.lock" "$work/"
sed 's/\[target\.\x27cfg(target_os = "android")\x27\.dependencies\]/[dependencies]/' "$native/Cargo.toml" >"$work/Cargo.toml"
printf 'mod bmff;\nmod media_delivery;\nmod media_http;\n' >"$work/src/lib.rs"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"
export RUSTFLAGS="--cfg reqwest_unstable"
cargo +1.91.1 test --locked --lib --manifest-path "$work/Cargo.toml" -- --test-threads=1
