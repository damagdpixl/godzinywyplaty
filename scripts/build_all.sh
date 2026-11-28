#!/usr/bin/env bash
# Builds everything on this Windows host. Rust is cross-compiled HERE; the homelab only receives
# the artifacts in dist/ and never needs a Rust toolchain.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export PATH="/c/Users/Admin/.cargo/bin:$PATH"          # rustup proxies must precede standalone Rust
JAVA_HOME="${JAVA_HOME:-C:\\Users\\Admin\\AppData\\Local\\Android\\jdk17}"
GRADLE="${GRADLE:-/d/tools/gradle-8.7/bin/gradle}"
VERSION="$(grep -o 'versionName "[^"]*"' "$ROOT/app/build.gradle" | head -1 | cut -d'"' -f2)"

echo "== Rust core (arm64 for the phone, x86_64 for the emulator) =="
cd "$ROOT/core"
cargo test
cargo build --release --target aarch64-linux-android
cargo build --release --target x86_64-linux-android
cp target/aarch64-linux-android/release/libgodziny_core.so "$ROOT/app/src/main/jniLibs/arm64-v8a/"
cp target/x86_64-linux-android/release/libgodziny_core.so  "$ROOT/app/src/main/jniLibs/x86_64/"

echo "== APK =="
cd "$ROOT"
export JAVA_HOME
"$GRADLE" assembleRelease --no-daemon

echo "== dist/ =="
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "dist/godzinywyplaty-$VERSION.apk"
cp app/src/main/jniLibs/arm64-v8a/libgodziny_core.so "dist/libgodziny_core-arm64-$VERSION.so"
( cd dist && sha256sum "godzinywyplaty-$VERSION.apk" "libgodziny_core-arm64-$VERSION.so" > SHA256SUMS )

echo
echo "Artifacts (send these to the homelab, nothing else is needed):"
ls -la "$ROOT/dist"
cat "$ROOT/dist/SHA256SUMS"
