#!/usr/bin/env bash
# Publishes dist/godzinywyplaty-<version>.apk as a GitHub release (Obtainium reads releases).
# Preconditions: curated docs/RELEASE-<version>.md, clean worktree, tag v<version> on HEAD.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# git is a native Windows binary here; give it a native-style path (D:/...) on git-bash/MSYS.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) ROOT="$(cd "$ROOT" && pwd -W)";;
esac
VERSION="$(grep -o 'versionName "[^"]*"' "$ROOT/app/build.gradle" | head -1 | cut -d'"' -f2)"
APK="$ROOT/dist/godzinywyplaty-$VERSION.apk"
TAG="v$VERSION"
NOTES="$ROOT/docs/RELEASE-$VERSION.md"

[ -f "$APK" ] || { echo "missing $APK — run scripts/build_all.sh first"; exit 1; }
command -v gh >/dev/null || { echo "gh CLI not found in PATH"; exit 1; }
[ -f "$NOTES" ] || { echo "ERROR: missing curated release notes docs/RELEASE-$VERSION.md" >&2; exit 1; }
[ -z "$(git -C "$ROOT" status --porcelain)" ] || { echo "ERROR: worktree is dirty — commit before releasing" >&2; exit 1; }
[ "$(git -C "$ROOT" rev-parse -q --verify "refs/tags/$TAG^{commit}" 2>/dev/null || true)" = "$(git -C "$ROOT" rev-parse HEAD)" ] \
  || { echo "ERROR: tag $TAG must exist on HEAD (create and push it first)" >&2; exit 1; }

if command -v apksigner >/dev/null; then
  apksigner verify "$APK" || { echo "ERROR: apksigner verify failed for $APK" >&2; exit 1; }
fi

SHA="$(sha256sum "$APK" | cut -d' ' -f1)"
gh release create "$TAG" "$APK" --title "GodzinyWyplaty $VERSION" --notes-file "$NOTES" --generate-notes --verify-tag
echo "published $TAG ($SHA)"
