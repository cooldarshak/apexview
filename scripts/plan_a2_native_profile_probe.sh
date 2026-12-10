#!/usr/bin/env bash
# Host-only compiler comparison of the unchanged production feasibility kernel.
# Separate training/evaluation fixtures; no APK, no change to shipping profile.
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
python3 scripts/test_architecture_g0_kernel_vectors.py --generate "$work/all.txt"
awk 'NR%2==1' "$work/all.txt" >"$work/train.txt"
awk 'NR%2==0' "$work/all.txt" >"$work/evaluate.txt"
test -s "$work/train.txt"; test -s "$work/evaluate.txt"
sha256sum "$work/train.txt" "$work/evaluate.txt"
cd native/architecture-g
tool="$(rustc +1.91.1 --print sysroot)/lib/rustlib/$(rustc +1.91.1 -vV | sed -n 's/^host: //p')/bin/llvm-profdata"
test -x "$tool"
mkdir "$work/profiles"
# Build independent arms and exclude train-time instrumentation from scoring.
build() {
  local name="$1"; shift
  env CARGO_TARGET_DIR="$work/$name" "$@" cargo +1.91.1 build --locked --release --bin feasibility_bench
  echo "A2_PROFILE arm=$name bytes=$(stat -c%s "$work/$name/release/feasibility_bench")"
}
build baseline
build thin CARGO_PROFILE_RELEASE_LTO=thin
build train RUSTFLAGS="-Cprofile-generate=$work/profiles"
"$work/train/release/feasibility_bench" "$work/train.txt" >"$work/training.log"
"$tool" merge -o "$work/profile.profdata" "$work/profiles"
build pgo RUSTFLAGS="-Cprofile-use=$work/profile.profdata"
# Fixed six balanced orders; report every synthetic kernel receipt, not a
# universal performance win. No PGO arm is also an LTO change.
for order in 'baseline thin pgo' 'thin pgo baseline' 'pgo baseline thin' 'pgo thin baseline' 'thin baseline pgo' 'baseline pgo thin'; do
  echo "A2_PROFILE order=$order"
  for arm in $order; do
    "$work/$arm/release/feasibility_bench" "$work/evaluate.txt" | sed "s/^/arm=$arm /"
  done
done
echo 'A2_PROFILE_SCOPE=HOST_SYNTHETIC_ONLY_ANDROID_PHYSICAL_PENDING'
