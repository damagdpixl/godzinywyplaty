#!/usr/bin/env bash
# Regression harness for scripts/build_all.sh.
# Runs the real script against a throwaway root with stub cargo/gradle, so it works on a host where
# the NDK cross-build does not link. Never touches the real repo or dist/.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/build_all.sh"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/gw-build-all-test.XXXXXX")"
WORK="$(cd "$WORK" && pwd)"
trap 'rm -rf "$WORK"' EXIT

pass() { echo "PASS: $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }

# make_root <name> — builds a fresh fake repo root and prints its path.
make_root() {
  local root="$WORK/$1"
  mkdir -p "$root/scripts" "$root/core/src" "$root/bin" "$root/so" \
           "$root/app/src/main/jniLibs/arm64-v8a" "$root/app/src/main/jniLibs/x86_64"
  cp "$SRC" "$root/scripts/build_all.sh"
  chmod +x "$root/scripts/build_all.sh"

  printf 'android {\n    defaultConfig {\n        versionName "1.3.1"\n    }\n}\n' > "$root/app/build.gradle"

  cat > "$root/core/src/rules.rs" <<'EOF'
pub struct Settings {
    #[serde(rename = "overtimeDayPercent", alias = "overtimeFirst2hPercent")]
    pub overtime_day_percent: String,
    #[serde(rename = "overtimeNightPercent", alias = "overtimeBeyondPercent")]
    pub overtime_night_percent: String,
}
EOF

  printf 'storeFile=keystore/release.jks\n' > "$root/keystore.properties"

  # What the stub cargo "builds": both ABIs carry the current schema fields.
  printf 'overtimeDayPercent overtimeNightPercent' > "$root/so/arm64.so"
  printf 'overtimeDayPercent overtimeNightPercent' > "$root/so/x86_64.so"
  printf 'overtimeDayPercent overtimeNightPercent' > "$root/app/src/main/jniLibs/arm64-v8a/libgodziny_core.so"
  printf 'overtimeDayPercent overtimeNightPercent' > "$root/app/src/main/jniLibs/x86_64/libgodziny_core.so"

  # Stub cargo: records the call, produces target/<triple>/release/libgodziny_core.so from $STUB_SO_DIR.
  cat > "$root/bin/cargo" <<'EOF'
#!/usr/bin/env bash
echo "cargo $*" >> "${STUB_LOG:?}"
mkdir -p target/aarch64-linux-android/release target/x86_64-linux-android/release
cp "${STUB_SO_DIR:?}/arm64.so" target/aarch64-linux-android/release/libgodziny_core.so
cp "${STUB_SO_DIR:?}/x86_64.so" target/x86_64-linux-android/release/libgodziny_core.so
EOF
  chmod +x "$root/bin/cargo"

  # Decoy system `gradle`: on PATH so a silent fallback to it would be visible in stub.log.
  cat > "$root/bin/gradle" <<'EOF'
#!/usr/bin/env bash
echo "gradle-call $0 $*" >> "${STUB_LOG:?}"
mkdir -p app/build/outputs/apk/release
printf 'stub-apk' > app/build/outputs/apk/release/app-release.apk
EOF
  chmod +x "$root/bin/gradle"

  # Stub gradle wrapper: records how it was invoked and writes the release APK.
  cat > "$root/gradlew" <<'EOF'
#!/usr/bin/env bash
echo "gradlew-call $0 $*" >> "${STUB_LOG:?}"
mkdir -p app/build/outputs/apk/release
printf 'stub-apk' > app/build/outputs/apk/release/app-release.apk
EOF
  chmod +x "$root/gradlew"

  printf '%s\n' "$root"
}

# run_script <root> [ENV=value ...] — runs the script under stubs; sets OUT and RC.
run_script() {
  local root="$1"
  shift
  : > "$root/stub.log"
  if OUT="$(cd "$root" && PATH="$root/bin:$PATH" STUB_LOG="$root/stub.log" STUB_SO_DIR="$root/so" \
        JAVA_HOME=/stub/jdk17 AUTH_BASE_URL=https://stub.example.test \
        env "$@" bash "$root/scripts/build_all.sh" 2>&1)"; then
    RC=0
  else
    RC=$?
  fi
}

# (a) missing keystore.properties -> non-zero before cargo/gradle
root="$(make_root missing_keystore)"
rm "$root/keystore.properties"
run_script "$root"
[ "$RC" -ne 0 ] || fail "(a) missing keystore.properties must fail, got rc=0: $OUT"
printf '%s' "$OUT" | grep -q 'keystore.properties missing' || fail "(a) message missing: $OUT"
[ ! -s "$root/stub.log" ] || fail "(a) cargo/gradle ran despite missing keystore: $(cat "$root/stub.log")"
pass "(a) missing keystore.properties fails before any build"

# (b) arm64 .so without a field -> non-zero
root="$(make_root arm64_stale)"
printf 'overtimeDayPercent' > "$root/so/arm64.so"
run_script "$root"
[ "$RC" -ne 0 ] || fail "(b) stale arm64 .so must fail, got rc=0: $OUT"
printf '%s' "$OUT" | grep -q "arm64-v8a/libgodziny_core.so does not contain the core field 'overtimeNightPercent'" \
  || fail "(b) message: $OUT"
pass "(b) arm64 .so missing a schema field fails"

# (c) only x86_64 .so stale -> non-zero (old script never checked it)
root="$(make_root x86_64_stale)"
printf 'overtimeDayPercent' > "$root/so/x86_64.so"
run_script "$root"
[ "$RC" -ne 0 ] || fail "(c) stale x86_64 .so must fail, got rc=0: $OUT"
printf '%s' "$OUT" | grep -q "x86_64/libgodziny_core.so does not contain the core field 'overtimeNightPercent'" \
  || fail "(c) message: $OUT"
pass "(c) x86_64 .so missing a schema field fails"

# (d) no rename fields at all -> non-zero (guard must not pass blind)
root="$(make_root no_fields)"
printf 'pub struct Settings { pub rate: String }\n' > "$root/core/src/rules.rs"
run_script "$root"
[ "$RC" -ne 0 ] || fail "(d) empty field list must fail, got rc=0: $OUT"
printf '%s' "$OUT" | grep -q 'no schema fields found' || fail "(d) message: $OUT"
pass "(d) empty schema field list fails instead of passing blind"

# (e) happy path
root="$(make_root happy)"
run_script "$root"
[ "$RC" -eq 0 ] || fail "(e) happy path failed rc=$RC: $OUT"
[ -f "$root/dist/godzinywyplaty-1.3.1.apk" ] || fail "(e) dist APK missing"
[ -f "$root/dist/SHA256SUMS" ] || fail "(e) dist/SHA256SUMS missing"
grep -q 'godzinywyplaty-1.3.1.apk' "$root/dist/SHA256SUMS" || fail "(e) SHA256SUMS lacks the APK line"
grep -q 'libgodziny_core-arm64-1.3.1.so' "$root/dist/SHA256SUMS" || fail "(e) SHA256SUMS lacks the .so line"
grep -qF "$root/gradlew assembleRelease --no-daemon -PauthBaseUrl=https://stub.example.test" "$root/stub.log" \
  || fail "(e) gradlew not invoked with -PauthBaseUrl: $(cat "$root/stub.log")"
grep -q 'cargo build --release --target x86_64-linux-android' "$root/stub.log" \
  || fail "(e) cargo x86_64 build not called: $(cat "$root/stub.log")"
! grep -q 'gradle-call' "$root/stub.log" \
  || fail "(e) system gradle was used instead of the wrapper: $(cat "$root/stub.log")"
pass "(e) happy path builds, writes dist + SHA256SUMS, uses ./gradlew with -PauthBaseUrl"

# (f) gradlew without the exec bit (RW-9) -> run via `sh`, never the system `gradle`.
# Simulated without a shebang and mode 0644: on MSYS/Windows any `#!` script counts as executable,
# while on Linux mode 0644 is not executable; both hosts must take the `sh "$ROOT/gradlew"` path.
root="$(make_root gradlew_not_exec)"
sed '1d' "$root/gradlew" > "$root/gradlew.noexec" && mv "$root/gradlew.noexec" "$root/gradlew"
chmod 644 "$root/gradlew"
[ ! -x "$root/gradlew" ] || fail "(f) test setup: stub gradlew is still executable: $(ls -l "$root/gradlew")"
run_script "$root"
[ "$RC" -eq 0 ] || fail "(f) non-executable gradlew must still build rc=$RC: $OUT"
[ -f "$root/dist/godzinywyplaty-1.3.1.apk" ] || fail "(f) dist APK missing"
grep -qF "gradlew-call $root/gradlew assembleRelease --no-daemon -PauthBaseUrl=https://stub.example.test" "$root/stub.log" \
  || fail "(f) wrapper not invoked via sh: $(cat "$root/stub.log")"
! grep -q 'gradle-call' "$root/stub.log" \
  || fail "(f) fell back to the system gradle: $(cat "$root/stub.log")"
pass "(f) non-executable gradlew runs through sh, never the system gradle"

# (g) missing gradlew -> fail fast with an error, before cargo/gradle (system gradle is on PATH).
root="$(make_root missing_gradlew)"
rm "$root/gradlew"
run_script "$root"
[ "$RC" -ne 0 ] || fail "(g) missing gradlew must fail, got rc=0: $OUT"
printf '%s' "$OUT" | grep -q 'gradlew is missing' || fail "(g) message: $OUT"
[ ! -s "$root/stub.log" ] || fail "(g) cargo/gradle ran despite missing gradlew: $(cat "$root/stub.log")"
pass "(g) missing gradlew fails fast before any build"

# (h) GRADLE env override -> used instead of the wrapper.
root="$(make_root gradle_env)"
cat > "$root/alt-gradle" <<'EOF'
#!/usr/bin/env bash
echo "alt-gradle-call $0 $*" >> "${STUB_LOG:?}"
mkdir -p app/build/outputs/apk/release
printf 'stub-apk' > app/build/outputs/apk/release/app-release.apk
EOF
chmod +x "$root/alt-gradle"
run_script "$root" GRADLE="$root/alt-gradle"
[ "$RC" -eq 0 ] || fail "(h) GRADLE override failed rc=$RC: $OUT"
grep -qF "alt-gradle-call $root/alt-gradle assembleRelease --no-daemon -PauthBaseUrl=https://stub.example.test" "$root/stub.log" \
  || fail "(h) GRADLE override not invoked: $(cat "$root/stub.log")"
! grep -q 'gradlew-call' "$root/stub.log" \
  || fail "(h) wrapper ran despite GRADLE override: $(cat "$root/stub.log")"
pass "(h) GRADLE env override replaces the wrapper"

echo "all build_all.sh harness checks passed"
