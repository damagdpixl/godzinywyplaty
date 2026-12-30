# CORE deferred findings — audit 2026-12-29 (CC-1 Rust half, CC-2/3/6/7/8/9, BD-10, rebuilt `.so`)

Area written by this node: `core/**`, `app/src/main/jniLibs/**`, `.gitignore`, `docs/BUILD.md`, this report. No Kotlin, server, scripts or other docs edits. No git commit/tag/push; the only index change is the BD-10 `git rm --cached core/.cargo/config.toml`.

Repo state: `D:/Ai/projects/godzinywyplaty`, branch `master`, HEAD `0ac4fa2` before and after this node's edits.

## What was already in the tree and what this node did

The CC runtime fixes and their regression tests were already committed on `master`: `0b71c03` ("30 triaged bugs fixed across app/core/server/build-docs") introduced the CC-1/2/3/6/7/8/9 fixes + tests and rebuilt the `.so`; `0ac4fa2` added the RD-3/RD-7 follow-up and rebuilt the `.so` again. Nothing in `core/src`, `core/tests` or `core/Cargo.toml` had to change in this node.

This node independently verified them and closed the remaining part of the item:

1. Re-ran the whole core suite (Docker, 43 passed / 0 failed).
2. Proved each CC test fails on the old source: copied `6d573b5:core/src/*.rs` into a scratch crate with the current `core/tests/fixture.rs` and ran it (`12 passed; 9 failed`; scratch removed afterwards).
3. BD-10: added `core/.cargo/config.toml.example`, `git rm --cached core/.cargo/config.toml` (file kept on disk), added the ignore rule, documented the copy+fill step in `docs/BUILD.md`.
4. Rebuilt both Android `.so` from the fixed source with the GNU host toolchain, copied them into `app/src/main/jniLibs/`, confirmed every `rename = "..."` field of `core/src/rules.rs` and the new validation strings are in both `.so`, recorded sha256 before/after.

FFI JSON contract unchanged: no request/response key, serde rename or alias changed (`overtimeFirst2hPercent` / `overtimeBeyondPercent` aliases intact). The only wire-acceptance widening is `nightBase` now also accepts `"own"` (was `"rate"` only). Error strings keep the existing style: plain sentences passed through `summary()` as `{"error": "..."}`.

## Items

| item | files | test | evidence |
|---|---|---|---|
| CC-1 Rust half — `nightBase: "own"` ignored | `core/src/rules.rs:43,60-61` | `rules::tests::parses_rates_into_fixed_point` (extended with `"own"`); `core/tests/fixture.rs::night_base_rate_uses_the_own_rate` | `use_night_min_rate: !matches!(self.night_base.as_str(), "own" \| "rate")`. Accepted values documented in the `Rates::use_night_min_rate` comment and above the match: `"minimum"` (default; also missing/unknown) pays the night hours on `minimumRate`; `"own"` (what the app's "Własna" setting sends) and legacy `"rate"` pay them on the user's own `rate`. Test: 8 h night fixture (1320..1440 + 0..360): `"own"` and `"rate"` → night line `50.40`, brutto `302.40`; `"minimum"` → `43.69`, brutto `295.69`. On old source the `"own"` leg failed: `left: ("Wyn. godziny nocne", "43.69") right: "50.40"`. |
| CC-2 — negative / overflowing `breakMin` | `core/src/schedule.rs:31-63` (`worked_segments`) | `schedule::tests::rejects_negative_break_and_survives_a_huge_break`; `core/tests/fixture.rs::bad_dow_and_bad_break_min_come_back_as_json_errors` | `break_min < 0` → `Err(format!("bad breakMin {} (dow {})", ...))` (checked before any arithmetic, so `i64::MIN` cannot overflow the subtraction); `left = self.break_min.min(total)` clamps a huge break so `i64::MAX` yields worked 0 / brutto `0.00` without overflow. `breakMin: -1` and `i64::MIN` → `{"error":"bad breakMin ... (dow 1)"}` (old code paid 330.75 brutto for a negative break, panicked on `i64::MIN` in debug / wrapped in release). Existing `break > duration` → 0 test unchanged. Fails on old source (no error returned). |
| CC-3 — `breakMin` ignored by `night()` / `overtime()` | `core/src/schedule.rs:27-63,73-124` | `schedule::tests::break_is_trimmed_from_the_end_for_night_and_overtime`, `break_spills_into_earlier_segments`; `core/tests/fixture.rs::night_shift_with_unpaid_break_never_exceeds_worked_hours`, `overtime_tail_with_unpaid_break_is_trimmed_first` | One normalized view `worked_segments()` trims `break_min` off the chronological tail (spilling into earlier segments, same model as Kotlin for `breakPaid == false`) and feeds `worked()`, `night()` and `overtime()`. Example A: dow1 1320..1440 + dow2 0..360 with `breakMin 60` → worked `7.00`, night `7.00` (was 8.00 > worked), lines `220.50` + `38.23` (was `43.69`). Example B: 780..1440 + `breakMin 30` → worked `10.50`, overtime50 `1.00`, overtime100 `1.50`, night `1.50`, lines `330.75 / 78.75 / 8.19 / 63.00` (bonus was 70.88). Pre-fix failures: `left: "8.00" right: "7.00"` and `left: "0.50" right: "1.00"`. |
| CC-6 — negative rates/percents/amounts accepted | `core/src/rules.rs:55-95`; `core/src/payroll.rs:285-292` | `rules::tests::rejects_negative_and_over_100_percent_settings`; `core/tests/fixture.rs::negative_settings_and_amounts_come_back_as_json_errors` | `money_amount()` rejects `< 0` as `negative <name>: <s>` (rate, minimumRate, saturdayFlat, pitRelief); `percent()` rejects `< 0` as `negative <name>: <s>` and `> 100 %` as `<name> above 100 %: <s>` (nightPercent, overtimeDayPercent, overtimeNightPercent, sundayPercent, holidayPercent, pitRate); `amount()` rejects negative bonus/extra/deduction as `negative amount for <name>: <s>`. `rate "-31.50"` now `{"error":"negative rate: -31.50"}` (old code returned a −197.88 netto payslip). Fails on old source. |
| CC-7 — `dow` not validated 1..=7 | `core/src/schedule.rs:31-34` | `schedule::tests::rejects_bad_dow`; `core/tests/fixture.rs::bad_dow_and_bad_break_min_come_back_as_json_errors` | `if !(1..=7).contains(&self.dow) { return Err(format!("bad dow {} (expected 1..=7)", self.dow)); }`. `dow` 0, 8, -1 → `{"error":"bad dow <n> (expected 1..=7)"}` instead of an ordinary working day; dow 1..=7 unchanged (all Sunday/Saturday/holiday tests pass). Fails on old source (returns a normal payslip, no error). |
| CC-8 — `parse` fraction overflow / `round_div` truncating cast | `core/src/money.rs:19-40,82-99,110-118`; `core/src/payroll.rs:173-177,212` | `money::tests::rejects_amounts_that_overflow_i64`, `round_div_rejects_a_quotient_beyond_i64`; `core/tests/fixture.rs::overflowing_numbers_come_back_as_json_errors` | `parse` fraction and half-up steps now use `checked_add` → `Err("number too long")`: `"922337203685477.5807"` = `i64::MAX` parses, `"922337203685477.5808"` and `"922337203685477.9999"` → `{"error":"number too long"}`. `round_div` returns `Result<i64, String>` with `i64::try_from` → `Err("amount out of range")` instead of `as i64` truncation; `brutto` is summed in `i128` and converted once; `fmt_hours` formats from `i128`. Max-size rate over the golden month → `{"error":"amount out of range"}`. Pre-fix: panicked at `src/money.rs:32:13` (debug) / wrapped negative (release). |
| CC-9 — `parse_percent` double-rounds > 4 dp | `core/src/money.rs:43-80` | `money::tests::percent_rounds_at_most_once`; `core/tests/fixture.rs::percent_with_extra_decimals_rounds_once` | `parse_percent` parses directly into an `i128` percent × 100 and rounds half-up once on the 3rd decimal of the percent (`"9.76495"` → 976, `"9.765"` → 977, `"-9.76495"` → -976; old `parse` then `round_div(...,100)` gave 977). Via FFI: 8 h night with `nightPercent "9.76495"` → night line `21.32` (double rounding paid 21.34). Fails on old source (`left: "21.34" right: "21.32"`). |
| BD-10 — hardcoded NDK paths in tracked `core/.cargo/config.toml` | `core/.cargo/config.toml.example` (new, 1847 B, sha256 `b996baeb7207663d54b4efc93184dba0d8b376027990d6297a136cd4cf984afa`); `.gitignore:5`; `docs/BUILD.md:24-45`; index removal of `core/.cargo/config.toml` | Build-config item (no Rust test): verified by the two cross-builds below, which used the on-disk `core/.cargo/config.toml` | Template carries `<NDK>` placeholders plus comments (copy to `.cargo/config.toml`, replace `<NDK>`, NDK version = `ndkVersion` in `app/build.gradle` = 26.3.11579264, `windows-x86_64` → `linux-x86_64`/`darwin-x86_64` on other hosts, 16 KB `max-page-size` rationale) for all three targets (`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`). `git rm --cached core/.cargo/config.toml` → `rm 'core/.cargo/config.toml'`, index status `D`, file still on disk (1163 B, sha256 `1545121b2d6de734af8dc6e341ff3ec5b2d485523f6e41464b660c62deca977d`, unchanged mtime). `git check-ignore -v core/.cargo/config.toml` → `.gitignore:5:core/.cargo/config.toml`. `docs/BUILD.md` §1 has a new "Linker config (first-time setup on a new machine)" block with `cp .cargo/config.toml.example .cargo/config.toml` + fill-in instructions. |

## Test runs (observed)

Docker route:

```sh
docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src -e CARGO_TARGET_DIR=/tmp/target rust:1.99-bookworm cargo test
```

- **After (current fixed source):** unit `22 passed; 0 failed; 0 ignored`; `tests/fixture.rs` `21 passed; 0 failed; 0 ignored`; doc-tests 0; exit 0 → **43 passed, 0 failed** (matches the 43 baseline, no test removed or weakened; the CC tests are part of that 43).
- **Pre-fix reproduction:** scratch crate `core/target/prefix-verify` = `6d573b5` `core/src/*.rs` + current `tests/fixture.rs` + current `Cargo.toml`/`Cargo.lock`, same Docker command with `--test fixture` → **12 passed; 9 failed** (exit 101). Failures: `night_base_rate_uses_the_own_rate` (CC-1: 43.69 vs 50.40), `bad_dow_and_bad_break_min_come_back_as_json_errors` (CC-2/CC-7: expected error, got payslip), `night_shift_with_unpaid_break_never_exceeds_worked_hours` (CC-3 A: `8.00` vs `7.00`), `overtime_tail_with_unpaid_break_is_trimmed_first` (CC-3 B: `0.50` vs `1.00`), `negative_settings_and_amounts_come_back_as_json_errors` (CC-6: expected error, got payslip), `overflowing_numbers_come_back_as_json_errors` (CC-8: panicked at `src/money.rs:32:13`), `percent_with_extra_decimals_rounds_once` (CC-9: `21.34` vs `21.32`), plus `out_of_order_segments_keep_overtime_night_the_same` (RD-3: ot50/ot100 `2.00/0.00` vs `1.00/1.00`) and `netto_and_do_wyplaty_overflow_come_back_as_json_errors` (RD-7: panicked at `src/payroll.rs:227:9`). Scratch directory removed afterwards.

## Cross-build and native libs (observed)

GNU host toolchain `stable-x86_64-pc-windows-gnu` (cargo/rustc 1.99.1), invoked as the toolchain's `cargo.exe` with `RUSTC`/`RUSTDOC` pointed at its `rustc.exe`/`rustdoc.exe`; `CARGO_TARGET_DIR` left at the default `core/target`; NDK 26.3.11579264 clang linker and `-Wl,-z,max-page-size=16384` come from the on-disk `core/.cargo/config.toml`:

```sh
cd D:/Ai/projects/godzinywyplaty/core
RUSTC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe \
RUSTDOC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe \
C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/cargo.exe build --release --target aarch64-linux-android
# same for --target x86_64-linux-android
```

- Both finished `release` (exit 0; 11.02 s / 8.66 s). Copied `core/target/aarch64-linux-android/release/libgodziny_core.so` → `app/src/main/jniLibs/arm64-v8a/` and `core/target/x86_64-linux-android/release/libgodziny_core.so` → `app/src/main/jniLibs/x86_64/`. Packaged sha256 equals the matching build-output sha256 in both cases. Build dir `core/target` (including the `prefix-verify` scratch) was removed after copying.

| ABI | sha256 before (packaged on disk) | sha256 after (this rebuild, packaged) | ELF | JNI exports | size |
|---|---|---|---|---|---|
| arm64-v8a | `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` | `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` | ELF64 AArch64, LOAD align 0x4000 | `Java_pl_godzinywyplaty_NativeCalc_add`, `Java_pl_godzinywyplaty_NativeCalc_summary` | 454024 B |
| x86_64 | `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` | `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` | ELF64 X86-64, LOAD align 0x4000 | same two exports | 500472 B |

The rebuild is **byte-identical** to the `.so` already packaged on disk (the `0ac4fa2` rebuild), which confirms the shipped binaries are built from the current fixed source. sha256 chain across the audit: pre-audit (v1.3.1) arm64 `f9985982b618dd183a0de46c8d34e5e179576c88eb6f6d9b89c49636add41b1b` / x86_64 `b347440f5658be79268d7ba7abd1f0b25fd6a987cb70224ae279bef82f240cb8` → after CC fixes (`0b71c03`) arm64 `70bcccfbe092c83db71be03d24c111aaaa3285d51e42af802c70ce0f481603ff` / x86_64 `aed359a1dc2ae05288196a1b2a69dbea411f06d685bc57c276761176aa7c691e` → after RD-3/RD-7 (`0ac4fa2`) and after this node's rebuild arm64 `4af60eb7...` / x86_64 `79fd2453...`.

- **Schema guard:** for every `rename = "..."` in `core/src/rules.rs` (2 fields: `overtimeDayPercent`, `overtimeNightPercent`), `grep -qa` finds it in **both** packaged `.so` (2/2 per ABI).
- **Validation strings:** `bad dow`, `expected 1..=7`, `bad breakMin`, `negative `, `above 100 %`, `negative amount for`, `amount out of range` are present in both `.so`; `number too long` is a contiguous literal in arm64 and is materialized as mov-immediate code bytes on x86_64 (so a byte-grep finds `number t...` split, not the whole run — codegen, not a missing string; `too long` occurrences and the error path are there).
- Re-running `sha256sum app/src/main/jniLibs/arm64-v8a/libgodziny_core.so app/src/main/jniLibs/x86_64/libgodziny_core.so` after cleanup gives the two "after" hashes above.

## Notes / still open

- **APK not rebuilt here** (out of CORE scope): Gradle must repackage the `.so`; `release-built` and Android/server suites are owned by the parent/other parts.
- **Docs drift** noted by `fix-core.md` for the BUILD-DOCS area (outside this node's scope): `docs/engine.md` still says `nightBase` is `"rate"` only (core now accepts `"own"` too) and shows `night`/`overtime` on raw segments (now break-trimmed); `docs/contracts.md` could note `dow` 1..=7, `breakMin >= 0`, non-negative amounts, percents 0..=100 %. `docs/engine.md` and `docs/contracts.md` were not edited here.
- Working-tree/index state left by this node: `.gitignore` modified, `docs/BUILD.md` modified, `core/.cargo/config.toml` deleted from the index only (still on disk, ignored), `core/.cargo/config.toml.example` untracked (new), this report untracked. `app/src/main/jniLibs/*.so` are git-ignored and replaced in place.
- No git commit, tag, push, reset or stash; no other agents' files touched. `core/target` and the scratch crate were removed.
