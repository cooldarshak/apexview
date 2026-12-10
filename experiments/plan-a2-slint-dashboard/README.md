# A2-33 isolated Slint feasibility

This is a separate crate, not an Android app dependency, and never replaces
the Media3/Compose host. It uses a deterministic synthetic 1/4/8-tile
dashboard, 20 timing rows, the same operation counts at 100/200% text scale,
touch/focusable controls and a text input. No entitlement, playback, protected
video, or production data is loaded.

Pin Slint 1.14.1 (Rust 1.88 minimum) and Rust 1.91.1, NDK 28.2.13676358.
Build a link-only probe with:

```sh
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
export JAVA_HOME=/path/to/jdk
cargo +1.91.1 ndk --platform 29 -t arm64-v8a -t x86_64 -o /tmp/a2-slint-abi build --locked --release --lib
```

A linked NativeActivity shared object does not prove Android TV launcher,
D-pad traversal, TalkBack, font scale or IME parity. The next physical stage
would package a distinct test-only NativeActivity with no production app data,
and compare exactly the same synthetic workload on the existing Android UI,
including startup, PSS, focus, rotation, keyboard, touch and accessibility.
Hardware video-surface integration is a distinct follow-up and must never
introduce another decoder or change authorization. No production library,
APK, release or licensing choice is made here. Before redistribution, review
Slint's GPL/commercial/royalty-free licensing and component obligations.
