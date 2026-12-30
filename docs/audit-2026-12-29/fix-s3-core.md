# S3 core fixes — audit 2026-12-29 (RD-7 + RD-3 Rust part + rebuilt native libs)

Area: `core/**`, `app/src/main/jniLibs/**` and this report only. No Kotlin, server or other docs edits. FFI JSON contract unchanged (no request fields, response keys or serde attributes changed; `core/src/rules.rs` untouched).

## Items

| item | files | test | evidence |
|---|---|---|---|
| RD-7 — `netto`/`do_wyplaty` accumulation is unchecked `i64` | `core/src/payroll.rs:224-241` | `core/tests/fixture.rs::netto_and_do_wyplaty_overflow_come_back_as_json_errors` (new) | **Pre-fix:** 101 max-size in-netto extras (`"922337203685477.5807"`, i.e. the largest parseable amount) panicked in debug at `core/src/payroll.rs:228` with `attempt to add with overflow`; 101 max-size deductions hit the same `i64` subtraction at `:235`. **After:** both requests return exactly `{"error":"amount out of range"}` (`netto = netto.checked_add(grosz).ok_or_else(\|\| "amount out of range".to_string())?;` at `:227-230`, `do_wyplaty = do_wyplaty.checked_sub(grosz).ok_or_else(\|\| "amount out of range".to_string())?;` at `:236-239`, same error string/style as the existing brutto conversion). Boundary: 100 max-size items still succeed — netto/doWyplaty `"92233720368547758.00"`; 100 deductions give netto `"0.00"`, doWyplaty `"-92233720368547758.00"`. |
| RD-3 (Rust part) — overtime tail is taken in list order | `core/src/schedule.rs:31-62` (`out.sort_unstable()` at `:52`) | `schedule::tests::segment_order_does_not_change_overtime_or_night` (new); `core/tests/fixture.rs::out_of_order_segments_keep_overtime_night_the_same` (new) | **Pre-fix:** one date with segments `[(0,300),(0,180),(0,60),(600,660)]` (the overnight-tail-before-own-shifts shape), 02:00–06:00 night window and 8 h norm: `overtime(480, window)` returned `(120, 0)` for the shuffled list vs `(120, 60)` for the sorted list; through the FFI the shuffled request produced `overtime50 "2.00"`, `overtime100 "0.00"` while the sorted one produced `"1.00"`/`"1.00"`. **After:** `worked_segments()` validates and sorts `(start, end)` by start (then end) before the break trim and overtime walk; both unit assertions and the complete FFI response (`hours`, `lines`, `brutto`, `netto`, `doWyplaty`) match for sorted and shuffled input: worked `10.00`, night `4.00`, overtime50 `1.00`, overtime100 `1.00`. The `breakMin` tail trim is now chronological too. |

## Test runs (observed)

Docker route (per task):

```sh
docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src -e CARGO_TARGET_DIR=/tmp/target rust:1.99-bookworm cargo test
```

- **Pre-fix (new tests against unfixed source, reproduction):** unit `21 passed; 1 failed` (`left: (120, 0) right: (120, 60)`); `cargo test --test fixture` → `19 passed; 2 failed` (`src/payroll.rs:228: attempt to add with overflow`; `hours.overtime100 "0.00"` vs `"1.00"`).
- **After fix:** unit `22 passed; 0 failed; 0 ignored`; integration (`tests/fixture.rs`) `21 passed; 0 failed; 0 ignored`; doc-tests `0 passed; 0 failed`; exit 0. **Total 43 passed, 0 failed** (was 40; +3 new tests: 1 unit, 2 integration). No existing test was removed or weakened.
- Android and Rust server suites were not run from this node (outside this node's SCOPE; other parts own them).

## Cross-build and native libs (observed)

GNU host toolchain `stable-x86_64-pc-windows-gnu` (cargo/rustc 1.99.1), invoked as the toolchain's `cargo.exe` with `RUSTC`/`RUSTDOC` pointed at its `rustc.exe`/`rustdoc.exe` and `CARGO_TARGET_DIR` left at the default `core/target` (NDK 26.3 clang linker and 16 KB page-size flags come from `core/.cargo/config.toml`):

```sh
cd D:/Ai/projects/godzinywyplaty/core
RUSTC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe \
RUSTDOC=C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe \
C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/cargo.exe build --release --target aarch64-linux-android
# same for --target x86_64-linux-android
```

- Both finished `release` profiles (exit 0; 13.28 s / 10.31 s). Copied `core/target/aarch64-linux-android/release/libgodziny_core.so` → `app/src/main/jniLibs/arm64-v8a/` and `core/target/x86_64-linux-android/release/libgodziny_core.so` → `app/src/main/jniLibs/x86_64/`; packaged sha256 equals the corresponding build output sha256.
- Both `.so` are ELF64 AArch64 / X86-64 with `LOAD ... align 0x4000` (16 KB page size) and export `Java_pl_godzinywyplaty_NativeCalc_add` and `Java_pl_godzinywyplaty_NativeCalc_summary`.
- Build dir `core/target` (248 MB, git-ignored) was removed after copying; the packaged `.so` are the only build outputs kept.

| ABI | sha256 before | sha256 after | ELF | JNI exports | size |
|---|---|---|---|---|---|
| arm64-v8a | `70bcccfbe092c83db71be03d24c111aaaa3285d51e42af802c70ce0f481603ff` | `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` | ELF64 AArch64, LOAD align 0x4000 | `Java_pl_godzinywyplaty_NativeCalc_add`, `Java_pl_godzinywyplaty_NativeCalc_summary` | 454024 B (was 449472) |
| x86_64 | `aed359a1dc2ae05288196a1b2a69dbea411f06d685bc57c276761176aa7c691e` | `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` | ELF64 X86-64, LOAD align 0x4000 | same two exports | 500472 B (was 495680) |

- **Schema guard:** for every `rename = "..."` in `core/src/rules.rs` (`overtimeDayPercent`, `overtimeNightPercent`), `grep -qa` finds the field in **both** packaged `.so` (exit 0, 2/2 per ABI). The validation error strings `amount out of range` and `bad dow` are also present in both `.so`.
- Re-running `sha256sum app/src/main/jniLibs/arm64-v8a/libgodziny_core.so app/src/main/jniLibs/x86_64/libgodziny_core.so` after cleanup gives the two "after" hashes above.

## Notes / still open

- **APK not rebuilt here** (outside CORE scope): the v1.3.2 APK build must run so Gradle packages the new `.so`; the `release-built` and Android/server `suites-green` criteria are owned by the parent/other parts.
- `app/src/main/jniLibs/*.so` are git-ignored (`.gitignore:9` `*.so`) and were replaced in place; `core/target` is git-ignored (`.gitignore:4`).
- No git commit/checkout/reset/stash/index changes were made. Other agents' working-tree changes (`app/**`, `server/**`) were not touched.
