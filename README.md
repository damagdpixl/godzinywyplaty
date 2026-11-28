# GodzinyWyplaty

A tiny, offline Android app for shift workers paid by the hour in Poland: log a shift, see what
actually lands on your account, and check the monthly payslip against the app's own math.

- **Paper UI** — warm cream, ink borders, hard shadows: a notebook you can tap, not a spreadsheet.
- **Rust payroll core** — night allowance, overtime 50/100 %, Saturdays, Sundays and holidays, ZUS,
  zdrowotna, PIT (including *ulga dla młodych*) — all integer arithmetic, tested to the grosz against
  a real October payslip.
- **No account, no network, no analytics.** Shift data stays in the app's private storage; a payslip
  photo is recognised on the device and never uploaded.

## Build

Prerequisites (this repo was built with):

| tool | version / path |
|---|---|
| JDK | 17 (`C:\Users\...\Android\jdk17`) |
| Gradle | 8.7 |
| Android SDK | platform 34, build-tools 34.0.0 |
| NDK | 26.3.11579264 |
| Rust | stable, target `aarch64-linux-android` |

```bash
# 1. Rust core -> app/src/main/jniLibs/arm64-v8a/libgodziny_core.so
cd core
cargo build --release --target aarch64-linux-android
cp target/aarch64-linux-android/release/libgodziny_core.so \
   ../app/src/main/jniLibs/arm64-v8a/

# 2. APK
cd ..
JAVA_HOME="C:\path\to\jdk17" gradle assembleRelease
```

`keystore.properties` (never committed) holds the signing config; without it Gradle produces an
unsigned release APK.

**Rust is compiled only on the Windows workstation.** The homelab receives finished artifacts
(`dist/*.apk`, `dist/*.so`, `SHA256SUMS`) and never needs cargo, Gradle or the NDK — see
[`docs/BUILD.md`](docs/BUILD.md) and `scripts/build_all.sh`.

> Windows note: if a standalone Rust is earlier in `PATH` than the rustup proxies, android-target
> builds fail with *"can't find crate for `core`"*. Put `~/.cargo/bin` first, and `cargo clean` once
> if you previously built with the MSVC toolchain.

## Layout

```
core/                     Rust crate (godziny_core) — payroll math + JNI entry points
app/src/main/java/pl/godzinywyplaty/
  core/                   domain types, Kotlin<->Rust request builder, money formatting
  data/                   atomic JSON store + settings
  ui/theme, ui/components paper design system
  ui/screens              Home, Month, Add shift, Calendar, Settings
  payslip/                ML Kit OCR, payslip parser, reconciliation
  notify/, widget/        evening reminder, home-screen widget
docs/contracts.md         JNI/JSON contract and the golden payslip fixture
docs/design.md            design tokens and component rules
docs/engine.md            formulas, rounding order, known limits
docs/council/             architecture review (four voices + verdict)
```

## License

MIT — see `LICENSE`. The payslip used as a test fixture is anonymised; amounts only.
