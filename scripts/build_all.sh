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
# request and the app show 0 h / 0,00 zł. Compare the schema the core declares with the one the
# packaged .so actually contains — a mtime check would false-positive on any touched source file.
SO="$ROOT/app/src/main/jniLibs/arm64-v8a/libgodziny_core.so"
for field in $(grep -o 'rename = "[a-zA-Z0-9]*"' "$ROOT/core/src/rules.rs" | sed 's/.*"\(.*\)"/\1/'); do
  if ! grep -qa "$field" "$SO"; then
    echo "ERROR: $SO does not contain the core field '$field' — rebuild the Rust core before packaging" >&2
    exit 1
  fi
done
"$GRADLE" assembleRelease --no-daemon -PauthBaseUrl="$AUTH_BASE_URL"

echo "== dist/ =="
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "dist/godzinywyplaty-$VERSION.apk"
cp app/src/main/jniLibs/arm64-v8a/libgodziny_core.so "dist/libgodziny_core-arm64-$VERSION.so"
( cd dist && sha256sum "godzinywyplaty-$VERSION.apk" "libgodziny_core-arm64-$VERSION.so" > SHA256SUMS )

echo
ls -la "$ROOT/dist"
cat "$ROOT/dist/SHA256SUMS"
