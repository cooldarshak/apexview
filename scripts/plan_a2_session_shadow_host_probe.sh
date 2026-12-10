#!/usr/bin/env bash
# Production JNI and reducer, real Kotlin coordinator/observer, synthetic
# reorder/cancel/seek or replay of one process's recorded safe scalar trace.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"; work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/src" "$work/classes"
native="$root/native/architecture-g"
for module in session_core session_channel control_policy demand_scheduler; do cp "$native/src/$module.rs" "$work/src/"; done
cp "$native/Cargo.lock" "$work/"
sed 's/\[target\.\x27cfg(target_os = "android")\x27\.dependencies\]/[dependencies]/' "$native/Cargo.toml" > "$work/Cargo.toml"
cat > "$work/src/lib.rs" <<'RS'
mod session_core;
mod session_channel;
mod control_policy;
mod demand_scheduler;
use jni::{objects::{JClass,JLongArray},sys::{jlong,jint,jboolean},JNIEnv};
use std::panic::{catch_unwind,AssertUnwindSafe};
RS
sed -n '/^fn a2_session_channel()/,$p' "$native/src/jni_bridge.rs" >> "$work/src/lib.rs"
java="$root/app/src/main/java/app/grandvisor"
javac -d "$work/classes" "$java/NativeSessionShadow.java"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"
export RUSTFLAGS="--cfg reqwest_unstable"
cargo +1.91.1 build --locked --lib --manifest-path "$work/Cargo.toml"
kotlinc -cp "$work/classes" "$java/NativeSelectionShadowObserver.kt" "$java/SelectionTransitionCoordinator.kt" "$java/ControlSeekBatch.kt" "$java/PlaybackControlEffectPolicy.kt" "$root/experiments/plan-a2-session-shadow/Probe.kt" -include-runtime -d "$work/probe.jar"
java -Djava.library.path="$CARGO_TARGET_DIR/debug" -cp "$work/classes:$work/probe.jar" app.grandvisor.ProbeKt "$@"
