# Build & handoff to the homelab

The rule for this project: **Rust is compiled only on the Windows workstation.** The homelab never
installs rustup, the Android NDK or Gradle; it receives finished artifacts from `dist/`.

## 1. On this workstation

```bash
bash scripts/build_all.sh
```

It does, in order:

1. `cargo test` — the payroll fixture must stay green (24 tests).
2. `cargo build --release --target aarch64-linux-android` → `libgodziny_core.so` for the phone.
3. `cargo build --release --target x86_64-linux-android` → the same core for the emulator.
4. copies both `.so` into `app/src/main/jniLibs/<abi>/`.
5. `gradle assembleRelease` (R8 on, signed with `keystore.properties`).
6. writes `dist/` with the APK, the arm64 `.so` and `SHA256SUMS`.

### Toolchain facts (verified on this host)

| item | value |
|---|---|
| JDK | `C:\Users\Admin\AppData\Local\Android\jdk17` (17.0.20.1) |
| Gradle | `D:/tools/gradle-8.7/bin/gradle` |
| Android SDK | `C:\Users\Admin\AppData\Local\Android\Sdk` (platform 34, build-tools 34.0.0) |
| NDK | `26.3.11579264` (must equal `ndkVersion` in `app/build.gradle`) |
| Rust targets | `aarch64-linux-android`, `x86_64-linux-android` |

Two Rust installations exist on this machine. `C:\Program Files\Rust stable MSVC 1.99` sits first in
`PATH` and has **no** android std; the rustup toolchains have it. Always prefix `~/.cargo/bin`:

```bash
export PATH="/c/Users/Admin/.cargo/bin:$PATH"
```

Symptom if you forget: `error[E0463]: can't find crate for core`. After switching host toolchains
run `cargo clean` once, otherwise proc-macro artifacts built for the other host cause `E0461`.

### Signing

`keystore.properties` (git-ignored) holds `storeFile/storePassword/keyAlias/keyPassword`.
The release keystore lives in `keystore/release.jks` and must be backed up — losing it means
`INSTALL_FAILED_UPDATE_INCOMPATIBLE` for every future update.

## 2. What travels to the homelab

```
dist/godzinywyplaty-<version>.apk        # signed, arm64-v8a only, R8-shrunk
dist/libgodziny_core-arm64-<version>.so  # the Rust core that is inside the APK
dist/SHA256SUMS
```

`scp`/`rsync` those three files. Verify on the receiving side:

```bash
sha256sum -c SHA256SUMS
# the packaged .so is re-packed by AGP (8 bytes differ) — check symbols, not the hash:
unzip -p godzinywyplaty-<version>.apk lib/arm64-v8a/libgodziny_core.so > /tmp/core.so
llvm-nm -D --defined-only /tmp/core.so | grep Java_pl_godzinywyplaty_NativeCalc
```

The homelab does **not** rebuild anything: no cargo, no Gradle, no SDK. If the core changes, rebuild
here and ship a new APK (the `.so` alone is only useful for audits, not for updating the app).

## 3. Release checks

```bash
# signed?
apksigner verify --print-certs dist/godzinywyplaty-<version>.apk
# 16 KB page friendly? (needs llvm-readelf from the NDK)
llvm-readelf -l app/src/main/jniLibs/arm64-v8a/libgodziny_core.so | grep LOAD
# size
ls -lh dist/*.apk
```
