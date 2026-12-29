#!/usr/bin/env bash
# Regression harness for scripts/release.sh: a throwaway git repo + stub gh/apksigner.
# Never creates a tag in the real repo and never calls the real gh.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/release.sh"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/gw-release-test.XXXXXX")"
WORK="$(cd "$WORK" && pwd)"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) WORK_GIT="$(cd "$WORK" && pwd -W)";;
  *) WORK_GIT="$WORK";;
esac
trap 'rm -rf "$WORK"' EXIT

pass() { echo "PASS: $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }

git_() { git -C "$1" -c user.email=test@example.test -c user.name="gw-test" -c commit.gpgsign=false -c core.autocrlf=false "${@:2}"; }

# make_repo <name> — fake repo (versionName 1.3.1, notes, APK, stub gh/apksigner), all committed.
# Prints the POSIX path of the repo root; git commands use $WORK_GIT/<name>.
make_repo() {
  local name="$1" repo="$WORK/$1"
  mkdir -p "$repo/scripts" "$repo/app" "$repo/dist" "$repo/docs" "$repo/bin"
  cp "$SRC" "$repo/scripts/release.sh"
  chmod +x "$repo/scripts/release.sh"
  printf 'android {\n    defaultConfig {\n        versionName "1.3.1"\n    }\n}\n' > "$repo/app/build.gradle"
  printf 'stub-apk-bytes' > "$repo/dist/godzinywyplaty-1.3.1.apk"
  printf '# GodzinyWyplaty 1.3.1\n' > "$repo/docs/RELEASE-1.3.1.md"
  printf '.tmp/\n' > "$repo/.gitignore"

  cat > "$repo/bin/gh" <<'EOF'
#!/usr/bin/env bash
echo "gh $*" >> "${GH_LOG:?}"
EOF
  chmod +x "$repo/bin/gh"
  cat > "$repo/bin/apksigner" <<'EOF'
#!/usr/bin/env bash
echo "apksigner $*" >> "${GH_LOG:?}"
exit 0
EOF
  chmod +x "$repo/bin/apksigner"

  git_ "$WORK_GIT/$name" init -q
  git_ "$WORK_GIT/$name" add scripts/release.sh app/build.gradle dist/godzinywyplaty-1.3.1.apk \
    docs/RELEASE-1.3.1.md .gitignore bin/gh bin/apksigner
  git_ "$WORK_GIT/$name" commit -q -m "test repo"
  printf '%s\n' "$repo"
}

# run_release <repo> <gh log> — runs release.sh under stubs; sets OUT and RC.
run_release() {
  local repo="$1" log="$2"
  : > "$log"
  if OUT="$(cd "$repo" && PATH="$repo/bin:$PATH" GH_LOG="$log" bash "$repo/scripts/release.sh" 2>&1)"; then
    RC=0
  else
    RC=$?
  fi
}

# (a) missing curated notes -> non-zero, nothing published
repo="$(make_repo missing_notes)"
log="$WORK/missing_notes.gh.log"
rm "$repo/docs/RELEASE-1.3.1.md"
run_release "$repo" "$log"
[ "$RC" -ne 0 ] || fail "(a) missing docs/RELEASE-1.3.1.md must fail: $OUT"
printf '%s' "$OUT" | grep -q 'missing curated release notes docs/RELEASE-1.3.1.md' || fail "(a) message: $OUT"
[ ! -s "$log" ] || fail "(a) gh ran without notes: $(cat "$log")"
pass "(a) missing curated notes fails before publishing"

# (b) dirty worktree -> non-zero
repo="$(make_repo dirty_tree)"
log="$WORK/dirty_tree.gh.log"
printf '\n// dirty\n' >> "$repo/app/build.gradle"
run_release "$repo" "$log"
[ "$RC" -ne 0 ] || fail "(b) dirty worktree must fail: $OUT"
printf '%s' "$OUT" | grep -q 'worktree is dirty' || fail "(b) message: $OUT"
[ ! -s "$log" ] || fail "(b) gh ran on a dirty tree: $(cat "$log")"
pass "(b) dirty worktree fails before publishing"

# (c) tag exists but not on HEAD -> non-zero
repo="$(make_repo tag_not_head)"
log="$WORK/tag_not_head.gh.log"
git_ "$WORK_GIT/tag_not_head" tag v1.3.1
printf '\n// next\n' >> "$repo/app/build.gradle"
git_ "$WORK_GIT/tag_not_head" add app/build.gradle
git_ "$WORK_GIT/tag_not_head" commit -q -m "next"
run_release "$repo" "$log"
[ "$RC" -ne 0 ] || fail "(c) tag off HEAD must fail: $OUT"
printf '%s' "$OUT" | grep -q 'tag v1.3.1 must exist on HEAD' || fail "(c) message: $OUT"
[ ! -s "$log" ] || fail "(c) gh ran with tag off HEAD: $(cat "$log")"
pass "(c) tag not on HEAD fails before publishing"

# (c2) no tag at all -> non-zero
repo="$(make_repo no_tag)"
log="$WORK/no_tag.gh.log"
run_release "$repo" "$log"
[ "$RC" -ne 0 ] || fail "(c2) missing tag must fail: $OUT"
printf '%s' "$OUT" | grep -q 'tag v1.3.1 must exist on HEAD' || fail "(c2) message: $OUT"
pass "(c2) missing tag fails before publishing"

# (d) happy path: clean tree, tag on HEAD, notes present
repo="$(make_repo happy)"
log="$WORK/happy.gh.log"
git_ "$WORK_GIT/happy" tag v1.3.1
run_release "$repo" "$log"
[ "$RC" -eq 0 ] || fail "(d) happy path failed rc=$RC: $OUT"
grep -q 'gh release create v1.3.1' "$log" || fail "(d) gh release create not called: $(cat "$log")"
grep -q -- '--verify-tag' "$log" || fail "(d) --verify-tag missing: $(cat "$log")"
grep -q -- '--notes-file' "$log" || fail "(d) --notes-file missing: $(cat "$log")"
grep -q 'docs/RELEASE-1.3.1.md' "$log" || fail "(d) curated notes path missing: $(cat "$log")"
grep -q 'GodzinyWyplaty 1.3.1' "$log" || fail "(d) title missing: $(cat "$log")"
grep -q 'apksigner verify' "$log" || fail "(d) apksigner verify not run: $(cat "$log")"
pass "(d) happy path calls gh with --verify-tag, curated --notes-file and the 1.3.1 title"

echo "all release.sh harness checks passed"
