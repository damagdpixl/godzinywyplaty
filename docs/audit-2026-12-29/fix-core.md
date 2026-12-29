# CORE fixes — audit 2026-12-29 (T-14 + deferred CORE runtime findings shipped)

Area: `core/**` and `app/src/main/jniLibs/**` only. No Kotlin, server, scripts or docs edits.

## What was done

- **T-14** (the only CORE T-id in triage): added `night_base_rate_uses_the_own_rate` in `core/tests/fixture.rs` proving `nightBase: "rate"` pays the own-rate night base (50.40 on the 8 h night fixture, not 43.69); extended `rules::tests::parses_rates_into_fixed_point` with `"own"`.
- **Deferred CORE runtime findings are now implemented too.** Triage §4/§5 deferred CC-2, CC-3, CC-6, CC-7, CC-8, CC-9 and the Rust half of CC-1 because "host cross-build is blocked". That block only applies to the default MSVC cargo: this host has the **GNU host toolchain** (`stable-x86_64-pc-windows-gnu`), which links the host build scripts and then cross-compiles both Android targets with the NDK clang from `core/.cargo/config.toml`. So all confirmed CORE runtime defects are fixed in `core/src`, covered by regression tests, and shipped in rebuilt `libgodziny_core.so` for both ABIs (sha256 below).
- **FFI JSON contract is unchanged**: no field renames or additions; the `overtimeFirst2hPercent`/`overtimeBeyondPercent` serde aliases are untouched; response keys are untouched. `nightBase` now accepts `"own"` in addition to `"rate"` (backward compatible with both the old and the new Kotlin wire value). Behaviour change is limited to inputs the app can never produce: they now return `{"error": "..."}` instead of silently paying a wrong amount.
- **CC-4** is the BUILD-DOCS item T-23 (docs only; already updated by that area) — not touched here. **CC-5** is BY-DESIGN per triage — left as-is.

| T-id | status | files | test | evidence |
|---|---|---|---|---|
| T-14 | done | `core/tests/fixture.rs`, `core/src/rules.rs` | `core/tests/fixture.rs::night_base_rate_uses_the_own_rate` (new); `rules::tests::parses_rates_into_fixed_point` (extended with `"own"`) | 8 h night fixture (1320..1440 + 0..360, no bonuses/extras): `nightBase:"rate"` → `hours.night "8.00"`, lines `[("Wynagrodzenie zasadnicze","252.00"), ("Wyn. godziny nocne","50.40")]`, `brutto "302.40"`; `"minimum"` → night `43.69`, brutto `295.69`; `"own"` → night `50.40`, brutto `302.40`. Fails on pre-fix source (old value 43.69). |
| CC-1 (Rust half) | done | `core/src/rules.rs` | same as T-14 + `rules::tests::parses_rates_into_fixed_point` | `use_night_min_rate: !matches!(self.night_base.as_str(), "own" \| "rate")`; `"minimum"` (and missing/unknown) still uses `minRate`. App side T-1 sends `"rate"`; core now accepts both wire values. |
| CC-2 | done | `core/src/schedule.rs` | `schedule::tests::rejects_negative_break_and_survives_a_huge_break`, `break_is_trimmed_from_the_end_for_night_and_overtime`, `break_spills_into_earlier_segments`; `tests/fixture.rs::bad_dow_and_bad_break_min_come_back_as_json_errors` | `breakMin: -1` and `i64::MIN` → `{"error":"bad breakMin ... (dow 1)"}` (no panic, no extra paid minutes; was 330.75 brutto for -60); `i64::MAX` → worked 0, brutto 0.00 (no overflow); existing `break > duration` → 0 still holds (`unpaid_break_is_subtracted_once_per_day`). |
| CC-3 | done | `core/src/schedule.rs` | `schedule::tests::break_is_trimmed_from_the_end_for_night_and_overtime`, `break_spills_into_earlier_segments`; `tests/fixture.rs::night_shift_with_unpaid_break_never_exceeds_worked_hours`, `overtime_tail_with_unpaid_break_is_trimmed_first` | Normalized view `worked_segments()` (break trimmed off the tail once, spilling into earlier segments — same model as Kotlin `MonthRequest.kt:105-121`) feeds `worked()`, `night()` and `overtime()`. Example A: dow1 1320..1440 + dow2 0..360 `breakMin 60` → worked 7.00, night 7.00 (was 8.00 > worked), lines `220.50` + `38.23` (was `43.69`). Example B: 780..1440 `breakMin 30` → worked 10.50, overtime50 1.00, overtime100 1.50, night 1.50, lines `330.75 / 78.75 / 8.19 / 63.00` (bonus was 70.88). Existing `unpaid_break_comes_off_the_day` (299.25 / 47.25 / 23.63) still passes. |
| CC-6 | done | `core/src/rules.rs`, `core/src/payroll.rs` | `rules::tests::rejects_negative_and_over_100_percent_settings`; `tests/fixture.rs::negative_settings_and_amounts_come_back_as_json_errors` | `rate "-31.50"` → `error "negative rate: -31.50"` (was a −197.88 netto payslip); negative `minimumRate`/`saturdayFlat`/`pitRelief` and any percent `< 0` rejected; percents `> 100 %` rejected (`overtimeDayPercent "150"` → `error "overtimeDayPercent above 100 %: 150"`); negative bonus/extra/deduction amounts rejected (`negative amount for <name>`). App's `Money.parseInput` already rejects negatives and `PercentField` caps at 100 (`ScreenKit.kt:304`), so no legitimate app request changes. |
| CC-7 | done | `core/src/schedule.rs` | `schedule::tests::rejects_bad_dow`; `tests/fixture.rs::bad_dow_and_bad_break_min_come_back_as_json_errors` | `dow` 0, 8, -1 → `{"error":"bad dow <n> (expected 1..=7)"}` instead of an ordinary working day; `dow` 1..=7 unchanged (all existing Sunday/Saturday/holiday tests pass). Kotlin sends `dayOfWeek.value` (1..7). |
| CC-8 | done | `core/src/money.rs`, `core/src/payroll.rs` | `money::tests::rejects_amounts_that_overflow_i64`, `round_div_rejects_a_quotient_beyond_i64`; `tests/fixture.rs::overflowing_numbers_come_back_as_json_errors` | `parse` fraction/rounding now `checked_add`: `"922337203685477.5807"` = `i64::MAX` parses, `"...5808"` and `"...9999"` → `error "number too long"` (old code panicked in debug at `money.rs:32` and wrapped negative in release). `round_div` returns `Result<i64,String>` (`"amount out of range"` instead of an `as i64` truncation); `fmt_hours` formats from i128; month total `brutto` is summed in i128 and converted once. Max-size rate over the golden month now → `{"error":"amount out of range"}` (was a wrapped line amount). |
| CC-9 | done | `core/src/money.rs` | `money::tests::percent_rounds_at_most_once`; `tests/fixture.rs::percent_with_extra_decimals_rounds_once` | `parse_percent` parses into i128 percent × 100 and rounds half-up once on the 3rd decimal of the percent: `"9.76495"` → 976 (was 977); `"9.765"` → 977; `"-9.76495"` → -976. Via FFI: 8 h night at `nightPercent "9.76495"` → night line `21.32` (double rounding gave 21.34); `"20"` → `43.69`. |

`core/src/lib.rs` and `core/Cargo.toml` were not changed. `triage.md`, `core.md` and the other audit docs were not touched. No git commit/checkout/reset/stash and no git index changes were made (`core/src`, `core/tests` remain unstaged working-tree edits like the other areas' files; `app/src/main/jniLibs/*.so` is git-ignored via `.gitignore:9` `*.so` and updated in place on disk).

## Worked numbers (regression tests assert the new values)

| Case | Old core | New core |
|---|---|---|
| 8 h night, `nightBase "rate"` (or `"own"`) | 43.69 / brutto 295.69 | 50.40 / brutto 302.40 |
| night shift + 60 min break on day 2 | night 8.00 h > worked 7.00 h; night 43.69 | night 7.00 h; night 38.23 |
| 780..1440 + 30 min break | ot50 0.50 / ot100 2.00; bonus 70.88; night 10.92 | ot50 1.00 / ot100 1.50; bonus 63.00; night 8.19 |
| night shift + 30 min break + `dow 8` day, `breakMin -60` | 330.75 brutto (no error) | `{"error":"bad breakMin ..."}` / `{"error":"bad dow ..."}` |
| `rate "-31.50"` | netto −197.88 | `{"error":"negative rate: -31.50"}` |
| `parse("922337203685477.9999")` | debug panic `money.rs:32` / release wrapped negative | `{"error":"number too long"}` |
| `parse_percent("9.76495")` | 977 | 976 (FFI night line 21.32 vs 21.34) |
| max rate over golden month | wrapped/truncated line | `{"error":"amount out of range"}` |

Pre-fix proof: the 7 new integration tests were run against the pre-fix sources (HEAD copies in a scratch build dir, since removed): **12 passed, 7 failed**; `overflowing_numbers_come_back_as_json_errors` panicked at old `src/money.rs:32`. After the fix: 40/40 pass.

## Test runs (observed)

1. **Host default toolchain `cd core && cargo test`** (MSVC 1.100.1): still fails at **link** before running any test — environment issue, not a test failure. Exact error (same as audit `core.md` §Test-run):
   ```text
   error: linking with `link.exe` failed: exit code: 1
     = note: link: extra operand '...build_script_build...rcgu.o'
             Try 'link --help' for more information.
     = note: `link.exe` returned an unexpected error
   ```
   (`link.exe` resolves to GNU coreutils `link`; no MSVC linker installed.)
2. **Working route A — GNU host toolchain (`stable-x86_64-pc-windows-gnu`, rustc 1.99.1)**:
   ```sh
   cd D:/Ai/projects/godzinywyplaty/core
   RUSTC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe \
   RUSTDOC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe \
   CARGO_TARGET_DIR=D:/Ai/projects/godzinywyplaty/core/target/gnu-test \
   C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/cargo.exe test --target x86_64-pc-windows-gnu
   ```
   → **21 passed; 0 failed; 0 ignored** (unit) · **19 passed; 0 failed; 0 ignored** (`tests/fixture.rs`) · **0 doc-tests**; exit 0. **Total 40 passed, 0 failed** (was 25).
3. **Working route B — triage's Docker command** (fresh `rust:1.99-bookworm` container, `/tmp/target` build dir):
   ```sh
   docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src -e CARGO_TARGET_DIR=/tmp/target rust:1.99-bookworm cargo test
   ```
   → **21 passed; 0 failed** (unit) · **19 passed; 0 failed** (integration) · **0 doc-tests**; exit 0. **Total 40 passed, 0 failed, 0 ignored.**

Test-count delta: unit 13 → 21 (money +3, schedule +4, rules +1); integration 12 → 19 (+7, incl. T-14). No existing test was removed or weakened.

## Cross-build and native libs (observed)

- **Default toolchain cross-build fails** (as triage said), exact error: `cargo build --release --target aarch64-linux-android` → `error: could not compile `jni-sys` (build script) ... error: linking with `link.exe` failed: exit code: 1 ... link: extra operand ...` (host build scripts link with the missing MSVC `link.exe`, exit 101). **Not blocked with the GNU host toolchain:**
  ```sh
  cd D:/Ai/projects/godzinywyplaty/core
  RUSTC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe \
  RUSTDOC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe \
  CARGO_TARGET_DIR=D:/Ai/projects/godzinywyplaty/core/target/gnu-android \
  C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/cargo.exe build --release --target aarch64-linux-android
  # same for --target x86_64-linux-android
  ```
  → both `Finished release profile` (exit 0); NDK 26.3 clang linker from `core/.cargo/config.toml`; `llvm-readelf -l` shows `LOAD ... 0x4000` (16 KB page size) for both.
- Copied to `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so` and `app/src/main/jniLibs/x86_64/libgodziny_core.so` (git-ignored files, replaced in place).
- Build artifacts (`core/target/gnu-android`, `gnu-test`, `pre-fix`) were removed after copying; the packaged `.so` are the only outputs kept.

| ABI | sha256 before | sha256 after | ELF | JNI exports | size |
|---|---|---|---|---|---|
| arm64-v8a | `f9985982b618dd183a0de46c8d34e5e179576c88eb6f6d9b89c49636add41b1b` | `70bcccfbe092c83db71be03d24c111aaaa3285d51e42af802c70ce0f481603ff` | ELF64 AArch64, LOAD align 0x4000 | `Java_pl_godzinywyplaty_NativeCalc_add`, `Java_pl_godzinywyplaty_NativeCalc_summary` | 449472 B (was 446264) |
| x86_64 | `b347440f5658be79268d7ba7abd1f0b25fd6a987cb70224ae279bef82f240cb8` | `aed359a1dc2ae05288196a1b2a69dbea411f06d685bc57c276761176aa7c691e` | ELF64 X86-64, LOAD align 0x4000 | same two exports | 495680 B (was 493136) |

- **Schema guard** (`scripts/build_all.sh` loop over every `rename = "..."` in `core/src/rules.rs`): both fields — `overtimeDayPercent`, `overtimeNightPercent` — are present in **both** arm64 and x86_64 packaged `.so` (`grep -qa`, exit 0). The new validation error strings (`bad dow`, `bad breakMin`, `negative `, `above 100 %`, `amount out of range`, `number too long`, `expected 1..=7`) are also present in both `.so`, confirming the rebuilt code is what ships.
- Re-running the equivalent of `sha256sum app/src/main/jniLibs/*/libgodziny_core.so` gives the two "after" hashes above.

## Not done in this area / notes for the parent

- **APK not rebuilt here** (out of CORE scope): the debug/release build must be re-run so Gradle repackages the new `.so`; then emulator-smoke applies. Expected emulator values after rebuild: T-1/E4 night own base `50,40` (now also accepted if the wire ever carries `"own"` again), E5 two shifts `12,00 h` + `4,00 h` OT, E6 22:00–00:10 with 30 min break → worked/night `1,67 h`, E1/E2/E3/E7–E12 unchanged. If the emulator smoke still runs against an APK built before this copy, the old `.so` (43.69 for own base) would be used — check the APK timestamp or rebuild first.
- The emulator was not driven from this node (shared machine; emulator smoke is the run-level `emulator-smoke` criterion). No crash path was added: every new rejection is a `Result::Err` turned into `{"error": ...}` by `summary()`, and release builds keep `panic = "abort"` with the checked arithmetic replacing the previous panicking/truncating paths.
- **Doc drift for BUILD-DOCS (not edited by me, `docs/**` is outside CORE scope):** `docs/engine.md:64` says `nightRate` is `rate` "only when the wire field `nightBase` is exactly `\"rate\"`" — the core now accepts `"rate"` or `"own"`; `docs/engine.md:30-31` formulas still show `night = Σ overlap(segment, …)` on raw segments — `breakMin` is now trimmed off the tail of the last segment before `worked`, `night` and `overtime` are computed (so `night ≤ worked` and the overtime tail shifts earlier), and negative/out-of-range `dow`/`breakMin`/negative amounts/percents `>100 %` now return errors. `docs/contracts.md` request rules could note `breakMin ≥ 0`, `dow` 1..=7, non-negative amounts, percents 0..=100.
- **Still open elsewhere (deferred, not CORE):** AC-10/AU-11 widget, AU-8/9/10/12/14/15/16, SV-2/7/8/11/14, BD-2 owner-gated, BD-10 — per triage §4.
