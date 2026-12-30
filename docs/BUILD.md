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

### Linker config (first-time setup on a new machine)

`core/.cargo/config.toml` is machine-specific and **not tracked** (it is in `.gitignore`). Copy the
tracked template and fill in your own NDK root before the first Android cross-build:

```bash
cd core
cp .cargo/config.toml.example .cargo/config.toml
# then edit .cargo/config.toml: replace every <NDK> with your NDK root, e.g.
#   Windows: C:/Users/<you>/AppData/Local/Android/Sdk/ndk/26.3.11579264
#   Linux:   /home/<you>/Android/Sdk/ndk/26.3.11579264
#   macOS:   /Users/<you>/Library/Android/sdk/ndk/26.3.11579264
# on Linux/macOS also replace windows-x86_64 with linux-x86_64 / darwin-x86_64
```

The file points `ar`/`linker` at the NDK's `llvm-ar`/`clang` for each Android target and adds
`-Wl,-z,max-page-size=16384`, so the `.so` is 16 KB-page compatible (Android 15+). The NDK version
must equal `ndkVersion` in `app/build.gradle` (26.3.11579264). Host `cargo test` ignores the
template's `[target.*]` sections.

> **Two Rust installations?** If a standalone Rust is earlier in `PATH` than the rustup proxies,
> android-target builds fail with `can't find crate for 'core'`. Put `~/.cargo/bin` first, and run
> `cargo clean` once after switching host toolchains (stale proc-macro artifacts otherwise cause
> `E0461`).

## 2. APK

```bash
JAVA_HOME=/path/to/jdk17 ./gradlew assembleRelease -PauthBaseUrl=https://<your-host>
```

- The committed wrapper (`./gradlew`, Gradle 8.7) is the supported entry point.
- A release build **requires** `-PauthBaseUrl`. The task-graph gate in `app/build.gradle` fails on a
  missing, blank or non-`http(s)` value and fires for any task graph that touches a release variant
  (`assembleRelease`, `bundleRelease`, `build`, `assemble`). Debug builds get
  `AUTH_BASE_URL=http://10.0.2.2:8081` from the `debug` build type; the release value comes only
  from `-PauthBaseUrl`.
- Debug: `./gradlew assembleDebug` — every ABI found in `jniLibs/`.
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

Without it Gradle still builds, but the release APK is unsigned (`scripts/build_all.sh` refuses to
start when `keystore.properties` is missing). Back the keystore up: losing it means
`INSTALL_FAILED_UPDATE_INCOMPATIBLE` for every future update of the installed app.

## 4. Artifacts

`scripts/build_all.sh` runs the whole loop (cargo test, both Android targets, release APK, `dist/`)
and needs `JAVA_HOME` and `AUTH_BASE_URL`:

```bash
AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=/path/to/jdk17 ./scripts/build_all.sh
```

It uses the committed wrapper (`./gradlew`) by default, refuses to start without
`keystore.properties`, checks that **both** `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so` and
`app/src/main/jniLibs/x86_64/libgodziny_core.so` contain every field `core/src/rules.rs` declares
(failing if no field is found at all), and writes:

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

> **Core build on Windows.** `cargo build --target aarch64-linux-android` currently fails at the
> link step on this PC (the MSVC `link.exe` host linker is missing and GNU `link` shadows it), so a
> full `scripts/build_all.sh` run needs a host where the NDK cross-build links (Linux/macOS, or
> Windows with the MSVC build tools installed). The `.so` already in `app/src/main/jniLibs/` is the
> current core and passes the schema guard.
>
> **Checksum note.** `dist/` is git-ignored. The local `dist/SHA256SUMS` was not regenerated for
> 1.3.1 (it still listed APKs up to 1.3.0 and no `.so`). `scripts/build_all.sh` rewrites it on
> every full run; to regenerate it for the current tree without a rebuild:
>
> ```bash
> cd dist
> cp ../app/src/main/jniLibs/arm64-v8a/libgodziny_core.so libgodziny_core-arm64-1.3.1.so
> sha256sum godzinywyplaty-1.3.1.apk libgodziny_core-arm64-1.3.1.so > SHA256SUMS
> ```
