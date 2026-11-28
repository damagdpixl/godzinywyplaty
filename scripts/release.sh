#!/usr/bin/env bash
# Publishes dist/godzinywyplaty-<version>.apk as a GitHub release (Obtainium reads releases).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VERSION="$(grep -o 'versionName "[^"]*"' "$ROOT/app/build.gradle" | head -1 | cut -d'"' -f2)"
APK="$ROOT/dist/godzinywyplaty-$VERSION.apk"
TAG="v$VERSION"

[ -f "$APK" ] || { echo "missing $APK — run scripts/build_all.sh first"; exit 1; }
command -v gh >/dev/null || { echo "gh CLI not found in PATH"; exit 1; }

SHA="$(sha256sum "$APK" | cut -d' ' -f1)"
NOTES="$ROOT/dist/RELEASE-$TAG.md"
{
  echo "Signed arm64-v8a APK, versionCode $(grep -o 'versionCode [0-9]*' "$ROOT/app/build.gradle" | awk '{print $2}')."
  echo
  echo "SHA-256: \`$SHA\`"
} > "$NOTES"

gh release create "$TAG" "$APK" --title "GodzinyWyplaty $VERSION" --notes-file "$NOTES" --generate-notes
echo "published $TAG ($SHA)"
