# Deferred-fixes verification — audit 2026-12-29 / run gw-deferred-1230 (post-repair)

- Verifier node: `gw-deferred-1230/verify` (independent re-run; read-only on sources; wrote only this file).
- Repo: `D:/Ai/projects/godzinywyplaty`, branch `master`, HEAD `0ac4fa2` (`release(1.3.2)`) + working tree:
  `git diff 0ac4fa2 --stat` → **42 files changed, 1170 insertions(+), 318 deletions(-)**; 20 untracked entries
  (5 reports + new sources/tests). No source edits, no commits, no index changes made by this node.
- Inputs read: `gw-deferred-1230/{app-polish,core-hardening,server-hardening,review,repair-rf2}.md`;
  `docs/audit-2026-12-29/{core,server,app,review}-deferred.md`; `docs/audit-2026-12-29/repair-rf2.md`.
- This report supersedes the earlier pre-repair verification (which found RF2-1/RF2-2 open). Those two S2
  findings were fixed by `repair-rf2` before this run; all checks below were re-executed on the current tree.

## 1. Verdict per goal criterion

| criterion | verdict | basis |
|---|---|---|
| core-hardened | **met** | CC-1 Rust / CC-2 / CC-3 / CC-6..9 fix lines present in `0ac4fa2` (diff `6d573b5..0ac4fa2` touches `core/src/{money,payroll,rules,schedule}.rs` + `core/tests/fixture.rs`; working tree changes no `core/src`/`core/tests`); core suite re-run **43 passed / 0 failed**; BD-10 done (`git ls-files core/.cargo/config.toml` empty, staged deletion, `.gitignore:5`, `core/.cargo/config.toml.example` 1847 B with `<NDK>` placeholders, `docs/BUILD.md` copy+fill step); packaged `.so` sha256 equals the new shas in `core-deferred.md` (arm64 `4af60eb7…`, x86_64 `79fd2453…`) and both contain the 2 `rules.rs` `rename` fields. |
| server-hardened | **met** | SV-7 code part, SV-8, SV-11, SV-14 present with tests; server suite re-run **57 passed / 0 failed**; no-`DATABASE_URL` probe exits **101** with loud panic text (auth 15 / health 1 / ratelimit 3 / sync 17 fail, unit 21 pass); `docs/auth-contract.md` + `docs/sync-contract.md` document `invalid_email`, `bad_request`, rejection shape, `GW_TRUST_PROXY`, rate limits, integer `since`. |
| app-polished | **met** | AU-8/9/10/12/14/15/16, AC-10/AU-11, RF-2/3/4 present; 115 JVM tests 0 failures; new strings in all 4 locale dirs (13 keys checked); hardcoded TalkBack/UI literals gone; RF2-1 and RF2-2 (the two S2 review findings) fixed in `repair-rf2` — `AccountScreen.kt:648` maps `invalid_email`, `SettingsWriter` serializes/coalesces settings edits; RF2-3/4/5 also fixed. No open S1/S2 finding remains. |
| suites-green | **met** | Android **115** tests / 0 failures / 0 errors / 0 skipped (26 XML suites; baseline 75); Rust core **43** passed / 0 failed (22 unit + 21 fixture; baseline 43); Rust server **57** passed / 0 failed (21 unit + 15 auth + 1 health + 3 ratelimit + 17 sync; baseline 37). No test-count drop. |

## 2. Commands and literal outputs

### 2.1 Android JVM unit tests

```sh
cd D:/Ai/projects/godzinywyplaty
JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew :app:testDebugUnitTest --rerun --no-daemon
```

Literal output tail:

```
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 14s
25 actionable tasks: 2 executed, 23 up-to-date
ANDROID_TEST_EXIT=0
```

JUnit XML aggregation (`app/build/test-results/testDebugUnitTest/*.xml`, 26 files, all mtime
`2026-12-30T02:53:44` → fresh from this `--rerun`):

```
XML_FILES=26
XML_SUITES=26 XML_TESTS=115 XML_FAILURES=0 XML_ERRORS=0 XML_SKIPPED=0
SOURCE_ATEST=115
```

Per-suite (`tests / fail / err / skip`):

```
DayClockTest 1/0/0/0            PlanMathTest 9/0/0/0            ResourceParityTest 6/0/0/0
ThemeModeTest 2/0/0/0           AuthClientTest 13/0/0/0         SyncEngineTest 13/0/0/0
MonthRequestTest 4/0/0/0        MonthResultParseTest 2/0/0/0    AdditionsBookTest 2/0/0/0
AdditionsStoreTest 3/0/0/0      DocStampTest 2/0/0/0            RepoSettingsTest 6/0/0/0
SettingsStoreTest 7/0/0/0       SettingsWriterTest 7/0/0/0      ShiftStoreTest 4/0/0/0
BootReceiverTest 1/0/0/0        PayslipParserTest 5/0/0/0       PayslipStateCodecTest 4/0/0/0
ReconcileTest 3/0/0/0           FieldSyncTest 4/0/0/0           MonthLineLabelTest 3/0/0/0
NavPolicyTest 3/0/0/0           SettingsMappingTest 1/0/0/0     AccountAuthUiTest 4/0/0/0
AccountStateCodecTest 4/0/0/0   MonthWidgetTest 2/0/0/0
```

### 2.2 Android assembleDebug

```sh
JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew assembleDebug --no-daemon
```

```
> Task :app:assembleDebug UP-TO-DATE
BUILD SUCCESSFUL in 11s
39 actionable tasks: 1 executed, 38 up-to-date
ASSEMBLE_EXIT=0
-rw-r--r-- 1 Admin 197121 102736971 2026-12-30 02:50 app/build/outputs/apk/debug/app-debug.apk
```

### 2.3 Rust core suite (Docker)

```sh
docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src \
  -e CARGO_TARGET_DIR=/tmp/target rust:1.99-bookworm cargo test
```

```
     Running unittests src/lib.rs (/tmp/target/debug/deps/godziny_core-...)

running 22 tests
...
test result: ok. 22 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

     Running tests/fixture.rs (/tmp/target/debug/deps/fixture-...)

running 21 tests
...
test result: ok. 21 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.01s

   Doc-tests godziny_core

running 0 tests

test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

CORE_TEST_EXIT=0
```

Total **43 passed, 0 failed**. CC tests observed passing in this run: `rules::tests::parses_rates_into_fixed_point`,
`schedule::tests::{rejects_negative_break_and_survives_a_huge_break, break_is_trimmed_from_the_end_for_night_and_overtime,
break_spills_into_earlier_segments, rejects_bad_dow}`, `rules::tests::rejects_negative_and_over_100_percent_settings`,
`money::tests::{rejects_amounts_that_overflow_i64, round_div_rejects_a_quotient_beyond_i64, percent_rounds_at_most_once}`,
fixture `night_base_rate_uses_the_own_rate`, `bad_dow_and_bad_break_min_come_back_as_json_errors`,
`night_shift_with_unpaid_break_never_exceeds_worked_hours`, `overtime_tail_with_unpaid_break_is_trimmed_first`,
`negative_settings_and_amounts_come_back_as_json_errors`, `overflowing_numbers_come_back_as_json_errors`,
`percent_with_extra_decimals_rounds_once`.

Fix lines verified in current source (all in base commit `0ac4fa2`, `git diff 0ac4fa2 -- core/src core/tests` empty;
`git diff --stat 6d573b5..0ac4fa2 -- core/src core/tests` = 5 files, +587/−61):

- `core/src/rules.rs:61` `use_night_min_rate: !matches!(self.night_base.as_str(), "own" | "rate"),`
- `core/src/schedule.rs:31` `fn worked_segments(&self) -> Result<Vec<(i64, i64)>, String> {`; `:33` `bad dow`; `:36` `bad breakMin`; `:76,:108` callers in `overtime`/`night`
- `core/src/money.rs:46` `parse_percent`, `:84` `round_div`, `:93` `amount out of range`, `number too long` via `checked_mul`/`checked_add`
- `core/src/payroll.rs:289` `negative amount for {name}`

### 2.4 Packaged `.so` — hashes, rename fields, strings

```sh
sha256sum app/src/main/jniLibs/arm64-v8a/libgodziny_core.so app/src/main/jniLibs/x86_64/libgodziny_core.so
```

```
4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af *app/src/main/jniLibs/arm64-v8a/libgodziny_core.so
79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f *app/src/main/jniLibs/x86_64/libgodziny_core.so
app/src/main/jniLibs/arm64-v8a/libgodziny_core.so 454024 bytes
app/src/main/jniLibs/x86_64/libgodziny_core.so 500472 bytes
```

Both hashes and sizes equal the "after" values in `core-deferred.md` (§ Cross-build and native libs) and
`core-hardening.md`. mtime 2026-12-30T01:58:40.

`core/src/rules.rs` `rename` fields (2): `overtimeDayPercent` (line 26), `overtimeNightPercent` (line 29).
`grep -qaF` per `.so`:

```
== arm64-v8a/libgodziny_core.so          == x86_64/libgodziny_core.so
  FOUND:  overtimeDayPercent               FOUND:  overtimeDayPercent
  FOUND:  overtimeNightPercent             FOUND:  overtimeNightPercent
  FOUND:  nightBase                        FOUND:  nightBase
  FOUND:  bad dow                          FOUND:  bad dow
  FOUND:  expected 1..=7                   FOUND:  expected 1..=7
  FOUND:  bad breakMin                     FOUND:  bad breakMin
  FOUND:  negative                         FOUND:  negative
  FOUND:  above 100 %                      FOUND:  above 100 %
  FOUND:  negative amount for              FOUND:  negative amount for
  FOUND:  amount out of range              FOUND:  amount out of range
  FOUND:  number too long                  ABSENT: number too long   (FOUND: "too long")
```

2/2 rename fields in both ABIs. `number too long` is a contiguous literal on arm64 and split by codegen on x86_64
(`too long` present), as recorded in `core-deferred.md`; not part of the rename-field requirement.

### 2.5 Rust server suite (Docker, with DB)

```sh
cd D:/Ai/projects/godzinywyplaty/server && docker compose up -d db
# → Container server-db-1 Running
# → COMPOSE_EXIT=0

docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-verify-target:/target -v gw-server-registry:/usr/local/cargo/registry \
  -w /src -e CARGO_TARGET_DIR=/target \
  -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test
```

(Fresh target volume `gw-verify-target`; password is the compose default `gw`, as in `server/docker-compose.yml`.)

```
     Running unittests src/lib.rs (/target/debug/deps/gw_server-...)
running 21 tests
test result: ok. 21 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s
     Running unittests src/main.rs (/target/debug/deps/gw_server-...)
running 0 tests
test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s
     Running tests/auth.rs (/target/debug/deps/auth-...)
running 15 tests
test result: ok. 15 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 4.47s
     Running tests/health.rs (/target/debug/deps/health-...)
test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.07s
     Running tests/ratelimit.rs (/target/debug/deps/ratelimit-...)
running 3 tests
test result: ok. 3 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.51s
     Running tests/sync.rs (/target/debug/deps/sync-...)
running 17 tests
test result: ok. 17 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.92s
   Doc-tests gw_server
running 0 tests
test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

SERVER_TEST_EXIT=0
```

Total **57 passed, 0 failed** (baseline 37; +20). Key new tests present in source and passing:
`concurrent_allow_never_exceeds_the_cap`, `blocked_request_records_no_partial_hits`,
`allow_prunes_attempts_older_than_the_window` (`tests/ratelimit.rs`);
`malformed_json_rejections_are_json_bad_request`, `invalid_email_returns_documented_code`,
`login_ip_limit_uses_tcp_peer_not_forwarded_for`, `trusted_proxy_uses_rightmost_forwarded_for_hop`,
`reset_request_has_per_ip_limit` (`tests/auth.rs`); `malformed_query_is_json_bad_request` (`tests/sync.rs`);
`valid_email_accepts_idn_domain_labels` (unit, `src/auth/handlers.rs`).

### 2.6 Server no-`DATABASE_URL` probe (SV-14)

Same container/volumes, no `DATABASE_URL`:

```sh
docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-verify-target:/target -v gw-server-registry:/usr/local/cargo/registry \
  -w /src -e CARGO_TARGET_DIR=/target rust:1.99-bookworm cargo test --no-fail-fast
```

```
test result: ok. 21 passed; 0 failed; 0 ignored              (lib unit)
test result: FAILED. 0 passed; 15 failed; ... --test auth
test result: FAILED. 0 passed; 1 failed;  ... --test health
test result: FAILED. 0 passed; 3 failed;  ... --test ratelimit
test result: FAILED. 0 passed; 17 failed; ... --test sync
thread 'health_reports_db' (57) panicked at tests/health.rs:15:9:
DATABASE_URL is not set: start the test database with `cd server && docker compose up -d db`, then rerun with `DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (see server/README.md)
error: 4 targets failed:
    `--test auth`
    `--test health`
    `--test ratelimit`
    `--test sync`
NO_DB_EXIT=101
```

Fails loudly: exit 101, 36 integration tests fail with the explicit start-DB/rerun message, 0 silent skips.

### 2.7 Scope, BD-10, working tree

```sh
git rev-parse --short HEAD          # 0ac4fa2
git diff 0ac4fa2 --stat             # → 42 files changed, 1170 insertions(+), 318 deletions(-) (CRLF warnings only)
git ls-files core/.cargo/config.toml   # (empty)
git ls-files core/.cargo               # (empty)
git check-ignore -v core/.cargo/config.toml
# → .gitignore:5:core/.cargo/config.toml	core/.cargo/config.toml
git status --porcelain=v1           # 62 entries; `D  core/.cargo/config.toml` staged deletion
```

`git diff --name-only 0ac4fa2` (all in scope):

- `core-hardening` scope: `.gitignore`, `core/.cargo/config.toml` (deleted from index), `docs/BUILD.md`
- `app-polish` / `repair-rf2` scope: `app/src/main/java/**` (16 files), `app/src/main/res/**` (5 files: 4 `strings_screens.xml` + `values/themes.xml`; new `values-night/themes.xml`), `app/src/test/**` (2 modified + 9 new test files/dirs)
- `server-hardening` / `repair-rf2` scope: `docs/auth-contract.md`, `docs/sync-contract.md`, `server/README.md`, `server/deploy/*` (4), `server/src/*` (7 modified + new `extract.rs`), `server/tests/*` (3 modified + new `ratelimit.rs`)

Untracked (all in scope): `app/src/main/java/.../data/SettingsWriter.kt`, `app/src/main/res/values-night/`,
9 app test paths, `core/.cargo/config.toml.example`, `docs/audit-2026-12-29/{app,core,repair-rf2,review,server}-deferred.md`,
`server/src/extract.rs`, `server/tests/ratelimit.rs`, this report. No out-of-scope paths (no `scripts/`,
`app/build.gradle`, root README, `core/src`, manifest changes).

BD-10: `core/.cargo/config.toml.example` — 1847 B, sha256 `b996baeb7207663d54b4efc93184dba0d8b376027990d6297a136cd4cf984afa`,
`<NDK>` placeholders at lines 21-22/26-27/31-32 for `aarch64-linux-android`, `armv7-linux-androideabi`,
`x86_64-linux-android`; no real user path (only `<you>` in comments). `docs/BUILD.md:24`
"### Linker config (first-time setup on a new machine)", `:31` `cp .cargo/config.toml.example .cargo/config.toml`.
`core/.cargo/config.toml` still exists on disk (1163 B), ignored, removed from the index. Placeholder paths confirmed.

## 3. Per-item verification (diff + test/evidence)

| item | diff observed in tree | test / evidence observed | status |
|---|---|---|---|
| CC-1 Rust half (`nightBase: "own"`) | `core/src/rules.rs:61` `use_night_min_rate: !matches!(self.night_base.as_str(), "own" \| "rate")` | `rules::tests::parses_rates_into_fixed_point`, fixture `night_base_rate_uses_the_own_rate` pass in 43/0 run | fixed (base `0b71c03`/`0ac4fa2`) |
| CC-2 negative/overflow `breakMin` | `core/src/schedule.rs:36` error before arithmetic; `:53` clamp in `worked_segments` | `rejects_negative_break_and_survives_a_huge_break`, fixture `bad_dow_and_bad_break_min_come_back_as_json_errors` pass in 43/0 | fixed |
| CC-3 `breakMin` in `night()`/`overtime()` | `schedule.rs:31,76,108` single `worked_segments()` view | `break_is_trimmed_from_the_end_for_night_and_overtime`, `break_spills_into_earlier_segments`, fixture `night_shift_with_unpaid_break_never_exceeds_worked_hours`, `overtime_tail_with_unpaid_break_is_trimmed_first` pass in 43/0 | fixed |
| CC-6 negative/over-100 settings & amounts | `core/src/rules.rs` negative/`above 100 %` guards; `core/src/payroll.rs:289` `negative amount for` | `rejects_negative_and_over_100_percent_settings`, fixture `negative_settings_and_amounts_come_back_as_json_errors` pass in 43/0 | fixed |
| CC-7 `dow` 1..=7 | `core/src/schedule.rs:33` `bad dow {} (expected 1..=7)` | `schedule::tests::rejects_bad_dow`, fixture `bad_dow_and_bad_break_min_come_back_as_json_errors` pass in 43/0 | fixed |
| CC-8 overflow / `round_div` truncation | `core/src/money.rs:25-37` `checked_*` + `number too long`; `:84-93` `round_div -> Result<i64,String>` + `amount out of range` | `rejects_amounts_that_overflow_i64`, `round_div_rejects_a_quotient_beyond_i64`, fixture `overflowing_numbers_come_back_as_json_errors` pass in 43/0 | fixed |
| CC-9 single rounding in `parse_percent` | `core/src/money.rs:46-79` `parse_percent` with one half-up step | `percent_rounds_at_most_once`, fixture `percent_with_extra_decimals_rounds_once` pass in 43/0 | fixed |
| BD-10 hardcoded NDK path | `git ls-files core/.cargo` empty; `.gitignore:5`; `.example` 1847 B with `<NDK>` placeholders; `docs/BUILD.md:24,31`; `D  core/.cargo/config.toml` | §2.7 above | fixed |
| rebuilt `.so` | `app/src/main/jniLibs/{arm64-v8a,x86_64}/libgodziny_core.so` | §2.4 sha256 = `4af60eb7…` / `79fd2453…` = new shas in `core-deferred.md`; 2/2 `rename` fields in both; validation strings present | done |
| SV-7 peer trust boundary (code part) | `server/src/config.rs` `GW_TRUST_PROXY`; `server/src/main.rs` `into_make_service_with_connect_info::<SocketAddr>()`; `server/src/extract.rs` `PeerAddr`/`client_ip`; `ratelimit.rs` prune+sweep; `handlers.rs` per-IP reset rule; deploy comments | `extract::tests::*` 7 unit, `login_ip_limit_uses_tcp_peer_not_forwarded_for`, `trusted_proxy_uses_rightmost_forwarded_for_hop`, `reset_request_has_per_ip_limit`, `allow_prunes_attempts_older_than_the_window` pass in 57/0; owner-infra remainder documented in README/deploy (LAN bind still open by design) | fixed (code part) |
| SV-8 rate-limit race | `server/src/auth/ratelimit.rs` advisory xact lock + single transaction + rollback | `concurrent_allow_never_exceeds_the_cap`, `blocked_request_records_no_partial_hits` pass in 57/0 | fixed |
| SV-11 JSON error contract + e-mail | `server/src/extract.rs` (`ApiJson`/`ApiQuery`), `server/src/error.rs` (`invalid_email`/`bad_request`), `handlers.rs` `valid_email` (IDN per RF2-5), `sync/handlers.rs` | `malformed_json_rejections_are_json_bad_request`, `invalid_email_returns_documented_code`, `malformed_query_is_json_bad_request`, unit `valid_email_*` (4) pass in 57/0; contracts document codes + rejection shape | fixed (app mapping closed by RF2-1) |
| SV-14 fail-loud DB tests | `server/tests/sync.rs` + `tests/health.rs` panic in `database_url()`; `server/README.md` Tests section | §2.6 probe exit 101; panic text explicit | fixed |
| AU-8 calc-error banner + widget dash | `AppNav.kt` `calcError` to Month/Payslip; `Month.kt:63-69`; `PayslipScreen.kt` banner + `compare = calcError == null`; `MonthWidget.kt` `widgetAmount` → `—` | `MonthWidgetTest` 2 pass; banner wiring static-only (device check open) | fixed |
| AU-9 hardcoded TalkBack/UI strings | `Paper.kt` `set_switch_on/off`; `WheelTimePicker.kt` `time_hours/time_minutes`; `Settings.kt` `set_lang_auto` | `ResourceParityTest` 6 pass (`hardcodedTalkBackStringsAreGone`, `newAndReusedStringsExistInEveryLocale`); `grep` for the 5 literals in `app/src/main/java` → none; 13 new keys present in values/-en/-uk/-ru | fixed |
| AU-10 core line labels | `Month.kt` `monthLineLabelRes`; 8 `month_line_*` keys ×4 locales | `MonthLineLabelTest` 3 pass; key parity check ×4 OK | fixed |
| AU-12 account rotation state | `AccountScreen.kt` `rememberSaveable` + `SyncUi` saver (`encodeSyncUi`/`decodeSyncUi`) | `AccountStateCodecTest` 4 pass; Compose rotation device-only | fixed |
| AU-14 account error copy | `AccountScreen.kt:648` `errorRes` new mappings; `acct_err_code`/`acct_err_server` ×4 | `AccountAuthUiTest` 4 pass; `invalid_email` gap closed (RF2-1) | fixed |
| AU-15 dark cold start | `res/values-night/themes.xml` `#17181C` + light bars false; explicit `Theme.App.Dark/Light` in `values/themes.xml` + `setTheme` before `super.onCreate` | `ResourceParityTest` (`nightThemeOverridesWindowBackground`, `explicitOverrideThemesExistOutsideValuesNight`) pass; device flash unverified | fixed (device residual RF2-3 documented) |
| AU-16 SwipeToAddRow tap | `SwipeToAddRow.kt` `.clickable(...){ commit() }`, duplicate semantics removed | compiles (`assembleDebug`); tap-vs-drag gesture device-only | fixed (device unverified) |
| AC-10 / AU-11 widget refresh + boot re-arm | `MonthWidget.kt` `refresh`/`scheduleMidnight`; `Repo.kt` `onWrite` hook; `AppLocale.kt` refresh; `Reminder.kt` `rearmAfterBoot` incl. refresh | `RepoSettingsTest` 6 pass; `BootReceiverTest` 1 pass (RF2-4); launcher/reboot device-only | fixed |
| RF-2 auth loading state | `AuthClient.kt` `AuthState.Loading`; `AccountScreen.kt` `acct_loading` card | `AuthClientTest` 13 pass (incl. `startsLoadingThenSettlesSignedInFromStoredTokens`, `startsLoadingThenSettlesSignedOutWithoutStoredTokens`) | fixed |
| RF-3 settings commit off UI thread | `MainActivity.kt` `onSaveSettings = writer::submit`; `SettingsWriter` on `Dispatchers.IO`; `Settings.kt` emits `SettingsEdit` | no `launch`/`ioScope`/`withContext` in `MainActivity.kt`; `SettingsWriterTest` 7 pass; StrictMode device-only | fixed (scheduling defect closed by RF2-2) |
| RF-4 tests for Repo.saveSettings / SettingsStore | `SettingsStore.kt` `SettingsPrefs`; `Repo.kt` internal ctor | `SettingsStoreTest` 7 + `RepoSettingsTest` 6 pass | fixed |
| RF2-1 `invalid_email` unmapped (S2) | `AccountScreen.kt:648` `"email_invalid", "invalid_email" -> R.string.acct_err_email` | `AccountAuthUiTest.kt:43-44` asserts both; `grep -rn invalid_email app/src/main` hits line 648; all 4 pass | closed |
| RF2-2 fire-and-forget settings saves (S2) | new `data/SettingsWriter.kt` (`SettingsQueue` + single-worker conflated `SettingsWriter`); `MainActivity.kt:99,127-139` process-wide writer, `:47-52` stored theme read; `Settings.kt` field edits (`onEdit { s -> s.copy(...) }`) | `SettingsWriterTest` 7 pass (compose/coalesce/rollback/rebase + worker serialization/coalesce/publish-after-success); `Repo.saveSettings` still commits before publishing `_settings.value` (`Repo.kt:83-92`) | closed |
| RF2-3 `values-night` system-only (S3) | `MainActivity.kt:50-52` `setTheme(Theme_App_Dark/Light)` before `super.onCreate` from `storedThemeMode`; explicit styles `values/themes.xml:13-28` | `ThemeModeTest` 2 pass; `ResourceParityTest.explicitOverrideThemesExistOutsideValuesNight` pass; device cold-start flash unverified (Android 12+ system splash residual documented) | closed |
| RF2-4 boot re-arm without repaint (S3) | `Reminder.kt:88-105` `rearmAfterBoot` (reminder → midnight → `MonthWidget.refresh`) | `BootReceiverTest` 1 pass (`listOf("reminder", "midnight", "refresh")`) | closed |
| RF2-5 `valid_email` rejects IDN (S3) | `server/src/auth/handlers.rs:657+` domain labels accept non-ASCII alphabetic; `docs/auth-contract.md` documents syntax | unit `valid_email_accepts_idn_domain_labels` passes in 57/0 run (also observed `ok` in the unit list) | closed |

Coverage: 29 rows = 28 listed items + the rebuilt `.so`.

## 4. Review findings status (`review-deferred.md`, verdict NEEDS-FIX at review time)

- **RF2-1 (S2)** — closed: `AccountScreen.kt:648` maps `email_invalid` + `invalid_email` → `acct_err_email`;
  `AccountAuthUiTest` asserts both + `bad_request` fallback (4 tests pass). Failing path owner (if it had been
  left open): `app-polish` (`app/src/main/java/**`).
- **RF2-2 (S2)** — closed: single process-wide `SettingsWriter` (conflated channel, `Dispatchers.IO`) applies
  `SettingsEdit` deltas onto the latest pending snapshot, one write at a time, rollback on failure, idle rebase
  to `repo.settings.value`; `MainActivity` has no per-snapshot `launch`; `Settings.kt` emits field edits.
  `SettingsWriterTest` 7 tests pass. Failing path owner (if left open): `app-polish` / `repair-rf2`
  (`app/src/main/java/**`).
- **RF2-3 / RF2-4 / RF2-5 (S3)** — all closed as well (see table); none was blocking.

No open S1/S2 finding remains.

## 5. Risks / not verified in this node

- **Stale test count in server docs (non-blocking):** `server/README.md:101-102` still says "56 tests: 36
  integration … and 20 unit"; the suite is now **57** (unit 21) after `repair-rf2` added
  `valid_email_accepts_idn_domain_labels`. `server-deferred.md` also says 56. Contracts
  (`docs/auth-contract.md`, `docs/sync-contract.md`) are coherent; README count is a doc nit left by
  `repair-rf2` because README is outside its scope (it is in `server-hardening` scope).
- **Device/emulator-only behaviours not exercised:** AU-8 banner with a forced stale `.so`; AU-12 Compose
  saved-state rotation; AU-15/RF2-3 cold-start flash (in-app `dark` on a light system; Android 12+ system
  splash residual documented in `repair-rf2.md`); AU-16 tap-vs-drag arbitration; AC-10/AU-11 launcher repaint and
  real reboot re-arm; RF-3 StrictMode main-thread check; RF2-2 slow-`commit()` timing. All compile; JVM logic is
  covered where a pure seam exists.
- **RF2-2 minor residual (non-blocking):** `ValidatedInput.LaunchedEffect(initial)` can still transiently snap a
  field's text back if an in-flight intermediate save publishes before the final coalesced snapshot arrives.
  The data-loss/reordering defect is fixed (deltas + single writer + rollback); no edit can be lost.
- **`.so` source correspondence:** judged from sha256 equality with the new shas in `core-deferred.md` plus
  embedded rename/validation strings; the cross-build was not recompiled here. `number too long` is split by
  x86_64 codegen (`too long` present); the 2 required rename fields are present in both ABIs.
- **Pre-fix failing-test reproduction** for the CC items was not re-executed (core fixes are in base commits;
  scratch crate removed by `core-hardening`); relies on `core-deferred.md` + `review-deferred.md`.
- **SV-7 remaining owner-infra hardening:** homelab compose still publishes the LAN port directly; bind
  loopback + Caddy then set `GW_TRUST_PROXY=1` (documented in README/deploy/report, not implemented).
- `docs/audit-2026-12-29/review-deferred.md` still carries its original verdict NEEDS-FIX (its S2s are closed
  in `repair-rf2.md`; the review file was not rewritten).
- `core-deferred.md`'s note that `docs/engine.md`/`docs/contracts.md` drift is open is stale per
  `review-deferred.md` (docs already match in `0b71c03`); no action needed.
- CRLF warnings from git on every tracked text file are pre-existing and harmless (`git diff --check` clean).
- Test-count trajectory: app 115 vs 75 baseline (+40), core 43 vs 43, server 57 vs 37 (+20).
