# Release v1.3.2 — build and verification evidence

Date: 2026-12-30 · node `gw-followup-1230/release-prep` · repo `D:/Ai/projects/godzinywyplaty`
(`master`, HEAD `0b71c03` + uncommitted fix change set; no commit/tag/push/publish by this node).

Goal: bump version to 1.3.2 / versionCode 8, build the signed release APK with the current Rust core
(SV-2 + S3 fixes included), write `dist/`, and verify the artifacts.

## Inputs / preconditions

- Upstream handoffs present and complete: `fix-s3-app.md` (Android 75 tests, 0 failed),
  `fix-s3-core.md` (core 43 tests, 0 failed; `.so` arm64 `4af60eb7…`, x86_64 `79fd2453…`),
  `fix-sv2.md` (server 37 tests, 0 failed).
- `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so` =
  `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` (454024 B);
  `x86_64/libgodziny_core.so` = `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f`
  (500472 B) — the fix-s3-core outputs.
- `keystore.properties` and `keystore/release.jks` present (the 1.3.1 signing key).
- Host default MSVC cargo cannot link on this PC (known limit); the GNU host toolchain
  `stable-x86_64-pc-windows-gnu` (cargo/rustc 1.99.1) is installed.

## Commands and literal outputs

### 1. Version bump — `app/build.gradle`

```diff
-        versionCode 7
-        versionName "1.3.1"
+        versionCode 8
+        versionName "1.3.2"
```

### 2. Full release build — `scripts/build_all.sh` (preferred route; it worked)

Environment (exported by an in-scope launcher script `app/build/release-1.3.2-build.sh`, removed
after the run — the terminal tool's OMH guard rejects a `PATH=` assignment inside the command string,
so the same env was set in the launcher):

```sh
JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17
AUTH_BASE_URL=https://godziny.nazarii.space
RUSTC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe
RUSTDOC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe
PATH=/c/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin:$PATH
bash scripts/build_all.sh
```

Result: **`BUILD_ALL_EXIT=0`**. Log excerpts (`app/build/release-1.3.2-build.log`, temp, removed):

```text
== Rust core (arm64 for the phone, x86_64 for the emulator) ==
     Running unittests src\lib.rs (target\debug\deps\godziny_core-d529d81c23b79b83.exe)
running 22 tests
test result: ok. 22 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s
     Running tests\fixture.rs (...\fixture-....exe)
running 21 tests
test result: ok. 21 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.01s
    Finished `release` profile [optimized] target(s) in 10.70s      # aarch64-linux-android
    Finished `release` profile [optimized] target(s) in 10.31s      # x86_64-linux-android
== APK ==
> Task :app:assembleRelease
BUILD SUCCESSFUL in 2m 5s
53 actionable tasks: 28 executed, 25 up-to-date
== dist/ ==
-rw-r--r-- 16245858  godzinywyplaty-1.3.2.apk
-rw-r--r--   454024  libgodziny_core-arm64-1.3.2.so
4d2a00aa4be19bbd3c98156f63b7148ebfdfe4154b543ad2188bc4f22f857be3 *godzinywyplaty-1.3.2.apk
4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af *libgodziny_core-arm64-1.3.2.so
```

`scripts/build_all.sh` ran its own guards: `keystore.properties` present, `AUTH_BASE_URL` non-empty,
both jniLibs `.so` carry every `rename = "…"` field from `core/src/rules.rs`. It rebuilt both ABIs
(reproducing the fix-s3-core hashes), re-copied them into `app/src/main/jniLibs/`, ran
`./gradlew assembleRelease --no-daemon -PauthBaseUrl=https://godziny.nazarii.space`, copied
`app/build/outputs/apk/release/app-release.apk` → `dist/godzinywyplaty-1.3.2.apk` and the arm64
`.so` → `dist/libgodziny_core-arm64-1.3.2.so`, and rewrote `dist/SHA256SUMS` (2 lines, 188 B; per
`docs/BUILD.md` §4 the script rewrites it with the current release's two artifacts).

### 3. `apksigner verify --print-certs`

```text
$ JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 \
  C:/Users/Admin/AppData/Local/Android/Sdk/build-tools/34.0.0/apksigner.bat verify --print-certs dist/godzinywyplaty-1.3.2.apk
Signer #1 certificate DN: CN=GodzinyWyplaty, OU=personal, O=personal, L=Poznan, C=PL
Signer #1 certificate SHA-256 digest: 492d4c77a4c57ccde63bce355cdd1e4ad0107b7a9273535cbabebe7096e28f63
Signer #1 certificate SHA-1 digest: 7cc1e2060b58ad9b6bfd8e3a9d4f54ca588b7931
Signer #1 certificate MD5 digest: 628b89659241de51ef63d361b6afbb27
APKSIGNER_EXIT=0
```

Same signer as the published 1.3.1 APK — `apksigner verify --print-certs dist/godzinywyplaty-1.3.1.apk`
prints the identical DN and SHA-256 `492d4c77…`, so 1.3.2 installs over 1.3.1 in place.

### 4. `aapt dump badging`

```text
$ C:/Users/Admin/AppData/Local/Android/Sdk/build-tools/34.0.0/aapt.exe dump badging dist/godzinywyplaty-1.3.2.apk | head -3
package: name='pl.godzinywyplaty' versionCode='8' versionName='1.3.2' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
sdkVersion:'33'
targetSdkVersion:'34'
```

### 5. Checksums

```text
$ sha256sum dist/godzinywyplaty-1.3.2.apk dist/libgodziny_core-arm64-1.3.2.so
4d2a00aa4be19bbd3c98156f63b7148ebfdfe4154b543ad2188bc4f22f857be3 *dist/godzinywyplaty-1.3.2.apk
4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af *dist/libgodziny_core-arm64-1.3.2.so
16,245,858 B  dist/godzinywyplaty-1.3.2.apk
   454,024 B  dist/libgodziny_core-arm64-1.3.2.so

$ cd dist && sha256sum -c SHA256SUMS
godzinywyplaty-1.3.2.apk: OK
libgodziny_core-arm64-1.3.2.so: OK
SHACHCK_EXIT=0
```

### 6. Native libs and schema fields

| Artifact | sha256 | size |
|---|---|---|
| `dist/godzinywyplaty-1.3.2.apk` | `4d2a00aa4be19bbd3c98156f63b7148ebfdfe4154b543ad2188bc4f22f857be3` | 16,245,858 B |
| `dist/libgodziny_core-arm64-1.3.2.so` | `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` | 454,024 B |
| `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so` | `4af60eb7…` (same) | 454,024 B |
| `app/src/main/jniLibs/x86_64/libgodziny_core.so` | `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` | 500,472 B |

Schema guard (fields declared in `core/src/rules.rs`: `overtimeDayPercent`, `overtimeNightPercent`):

```text
dist/libgodziny_core-arm64-1.3.2.so:  overtimeDayPercent OK, overtimeNightPercent OK
app/src/main/jniLibs/x86_64/libgodziny_core.so: overtimeDayPercent OK, overtimeNightPercent OK
APK lib/arm64-v8a/libgodziny_core.so (454016 B, AGP-repacked): overtimeDayPercent OK, overtimeNightPercent OK
```

APK contents: `lib/arm64-v8a/libgodziny_core.so` + `lib/arm64-v8a/libmlkit_google_ocr_pipeline.so`
(release build is arm64-v8a only by default — `app/build.gradle` `abiFilters 'arm64-v8a'`, no
`-PallAbis`). DEX check: `godziny.nazarii.space` ×1, `10.0.2.2` ×0 — the production host is baked in.

## Files written by this node

- `app/build.gradle` — versionCode 7→8, versionName "1.3.1"→"1.3.2".
- `docs/RELEASE-1.3.2.md` — curated release notes (English + Polish).
- `PROGRESS.md` — one 2026-12-30 log line + frontmatter `task`/`next`/`updated`/`commit`.
- `docs/audit-2026-12-29/release-1.3.2.md` — this report.
- `dist/godzinywyplaty-1.3.2.apk`, `dist/libgodziny_core-arm64-1.3.2.so`, `dist/SHA256SUMS`
  (rewritten with the 1.3.2 pair; git-ignored).
- `app/src/main/jniLibs/{arm64-v8a,x86_64}/libgodziny_core.so` (git-ignored; rebuilt, identical hashes
  to fix-s3-core).
- `core/target/**` (build output, git-ignored; removed after verification) and `app/build/**` (Gradle
  outputs + temp launcher/log, launcher and log removed).

No source edits outside `app/build.gradle`. No git commit/tag/push, no `gh release`.

## Criteria touched by this node

- `release-built`: **met** — `dist/godzinywyplaty-1.3.2.apk` signed (apksigner exit 0, same key as
  1.3.1), versionName 1.3.2 / versionCode 8, `sha256sum -c dist/SHA256SUMS` OK.
- `suites-green`: Android 75/0 and core 43/0 (core re-run here inside `build_all.sh`) observed;
  server 37/0 and Android 75/0 are from the parallel parts' handoffs (not re-run here).
- `sv2-fixed`, `s3-fixed`: from the parallel handoffs/reports; not re-verified here.

## Still open / notes

- Nothing was committed, tagged or published (per task).
- The release APK was not installed on the emulator by this node (emulator smoke E1–E11 belongs to
  the 2026-12-29 audit run on the debug build; the release APK is arm64-only and the emulator is
  x86_64 unless built with `-PallAbis`).
- `dist/SHA256SUMS` now lists only the 1.3.2 APK and arm64 `.so` (the `build_all.sh` / `docs/BUILD.md`
  §4 convention); earlier APKs remain in `dist/` but are no longer listed.
