# Build

Requirements:

| tool | version |
|---|---|
| JDK | 17 |
| Gradle | 8.7 |
| Android SDK | platform 34, build-tools 34.0.0 |
| NDK | 26.3.11579264 (must equal `ndkVersion` in `app/build.gradle`) |
| Rust | stable + `rustup target add aarch64-linux-android` (and `x86_64-linux-android` for the emulator) |

## 1. Rust core → native libraries

```bash
cd core
cargo test
cargo build --release --target aarch64-linux-android
cargo build --release --target x86_64-linux-android          # emulator only
cp target/aarch64-linux-android/release/libgodziny_core.so ../app/src/main/jniLibs/arm64-v8a/
cp target/x86_64-linux-android/release/libgodziny_core.so  ../app/src/main/jniLibs/x86_64/
```

`core/.cargo/config.toml` points the linker at the NDK's clang and adds
`-Wl,-z,max-page-size=16384`, so the `.so` is 16 KB-page compatible (Android 15+).

> **Two Rust installations?** If a standalone Rust is earlier in `PATH` than the rustup proxies,
> android-target builds fail with `can't find crate for 'core'`. Put `~/.cargo/bin` first, and run
> `cargo clean` once after switching host toolchains (stale proc-macro artifacts otherwise cause
> `E0461`).

## 2. APK

```bash
JAVA_HOME=/path/to/jdk17 gradle assembleRelease
```

- Debug: `gradle assembleDebug` — every ABI found in `jniLibs/`.
- Release: R8 with `app/proguard-rules.pro` keeping the JNI symbols, `arm64-v8a` only by default.
  Pass `-PallAbis` to keep every ABI (needed to run the R8 build on an x86_64 emulator).

## 3. Signing

Create `keystore.properties` in the repo root (git-ignored):

```properties
storeFile=keystore/release.jks
storePassword=…
keyAlias=godziny
keyPassword=…
```

Without it Gradle still builds, but the release APK is unsigned. Back the keystore up: losing it
means `INSTALL_FAILED_UPDATE_INCOMPATIBLE` for every future update of the installed app.

## 4. Artifacts

`scripts/build_all.sh` runs the whole loop and writes:

```
dist/godzinywyplaty-<version>.apk
dist/libgodziny_core-arm64-<version>.so
dist/SHA256SUMS
```

The APK is the deliverable; the `.so` next to it is the exact core that went in. AGP re-packs the
library, so verify symbols rather than the hash:

```bash
apksigner verify --print-certs dist/godzinywyplaty-<version>.apk
unzip -p dist/godzinywyplaty-<version>.apk lib/arm64-v8a/libgodziny_core.so > /tmp/core.so
llvm-nm -D --defined-only /tmp/core.so | grep Java_pl_godzinywyplaty_NativeCalc
llvm-readelf -l /tmp/core.so | grep LOAD        # expect alignment 0x4000
```
