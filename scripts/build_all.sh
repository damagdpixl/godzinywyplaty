#!/usr/bin/env bash
# Builds the Rust core and the signed release APK, then writes dist/ with checksums.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17}"
# Never fall back to a system `gradle`: docs/BUILD.md names the committed wrapper as the entry
# point. A fresh Linux/macOS clone may lack the exec bit on ./gradlew, so run it through `sh`
# in that case instead of silently substituting another Gradle. GRADLE overrides the wrapper.
if [ -n "${GRADLE:-}" ]; then
  run_gradle() { "$GRADLE" "$@"; }
elif [ -x "$ROOT/gradlew" ]; then
  run_gradle() { "$ROOT/gradlew" "$@"; }
elif [ -f "$ROOT/gradlew" ]; then
  run_gradle() { sh "$ROOT/gradlew" "$@"; }
else
  echo "ERROR: $ROOT/gradlew is missing — cannot run Gradle (restore the wrapper or set GRADLE)" >&2
  exit 1
fi
# Release builds must point at the production server (app/build.gradle refuses to guess).
: "${AUTH_BASE_URL:?set AUTH_BASE_URL to the production server base URL (e.g. https://host or http://192.168.0.109:8090)}"
[ -f "$ROOT/keystore.properties" ] || { echo "ERROR: keystore.properties missing (see docs/BUILD.md §3)" >&2; exit 1; }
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
# Both ABIs (arm64-v8a for the phone, x86_64 for the emulator) must carry every field, and an
# empty field list is a failure — the guard must never pass blind.
FIELDS="$(grep -o 'rename = "[a-zA-Z0-9]*"' "$ROOT/core/src/rules.rs" | sed 's/.*"\(.*\)"/\1/' || true)"
if [ -z "$FIELDS" ]; then
  echo "ERROR: no schema fields found in core/src/rules.rs — the stale-.so guard cannot run" >&2
  exit 1
fi
for abi in arm64-v8a x86_64; do
  SO="$ROOT/app/src/main/jniLibs/$abi/libgodziny_core.so"
  if [ ! -f "$SO" ]; then
    echo "ERROR: $SO is missing — build the Rust core before packaging" >&2
    exit 1
  fi
  for field in $FIELDS; do
    if ! grep -qa "$field" "$SO"; then
      echo "ERROR: $SO does not contain the core field '$field' — rebuild the Rust core before packaging" >&2
      exit 1
    fi
  done
done
run_gradle assembleRelease --no-daemon -PauthBaseUrl="$AUTH_BASE_URL"

echo "== dist/ =="
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "dist/godzinywyplaty-$VERSION.apk"
cp app/src/main/jniLibs/arm64-v8a/libgodziny_core.so "dist/libgodziny_core-arm64-$VERSION.so"
( cd dist && sha256sum "godzinywyplaty-$VERSION.apk" "libgodziny_core-arm64-$VERSION.so" > SHA256SUMS )

echo
ls -la "$ROOT/dist"
cat "$ROOT/dist/SHA256SUMS"
