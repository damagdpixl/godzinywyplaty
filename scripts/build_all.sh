#!/usr/bin/env bash
# Builds the Rust core and the signed release APK, then writes dist/ with checksums.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17}"
GRADLE="${GRADLE:-gradle}"
# Release builds must point at the production server (app/build.gradle refuses to guess).
: "${AUTH_BASE_URL:?set AUTH_BASE_URL to the production server base URL (e.g. https://host or http://192.168.0.109:8090)}"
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
# Guard: a stale jniLibs/*.so (e.g. copied from an older release) makes the Rust core reject the
# request and the app show 0 h / 0,00 zł. The .so must be newer than the core sources.
if [ -n "$(find core/src -name '*.rs' -newer app/src/main/jniLibs/arm64-v8a/libgodziny_core.so 2>/dev/null)" ]; then
  echo "ERROR: app/src/main/jniLibs/arm64-v8a/libgodziny_core.so is older than core/src — rebuild the core first" >&2
  exit 1
fi
"$GRADLE" assembleRelease --no-daemon -PauthBaseUrl="$AUTH_BASE_URL"

echo "== dist/ =="
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "dist/godzinywyplaty-$VERSION.apk"
cp app/src/main/jniLibs/arm64-v8a/libgodziny_core.so "dist/libgodziny_core-arm64-$VERSION.so"
( cd dist && sha256sum "godzinywyplaty-$VERSION.apk" "libgodziny_core-arm64-$VERSION.so" > SHA256SUMS )

echo
ls -la "$ROOT/dist"
cat "$ROOT/dist/SHA256SUMS"
