# GodzinyWyplaty — Pre-Fix Test Baseline (Audit 2026-12-29)

Recorded before any fix was applied. No source files were modified; `git status --porcelain` was empty before and after the runs.

- Baseline window: 2026-12-29 13:52–13:58 local (UTC+01:00) / 12:52–12:58 UTC
- Revision: `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f` (branch `master`)
- Working tree: clean (`git status --porcelain` empty)

## Summary

| Suite | Command | Result | Counts | Notes |
|---|---|---|---|---|
| Android JVM unit tests | `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon` | PASS | 41 tests, 0 failures, 0 errors, 0 skipped (10 XML files) | `BUILD SUCCESSFUL in 1m 4s`; exit 0 |
| Rust payroll core | `cd D:/Ai/projects/godzinywyplaty/core && cargo test` | NOT RUN | 0 executed (no test binary built) | Host link step failed before any test ran: `link.exe` resolved to GNU `link` (`link: extra operand`); exit 101. Host toolchain not repaired, per task instructions. |
| Rust server (auth, sync, health + DB) | Host: `cd D:/Ai/projects/godzinywyplaty/server && DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test`<br>Docker: `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:gw@localhost:5433/gw rust:1.99-bookworm cargo test` | PASS (Docker route) | 20 passed, 0 failed, 0 ignored (4 lib unit, 6 auth, 1 health, 9 sync, 0 doc-tests) | Host route failed at link step (exit 101, same GNU `link` error). Docker route ran against Postgres 16 at `localhost:5433`; exit 0. |

## Environment

- OS: Windows 11 (MSYS/git-bash: `MSYS_NT-10.0-26200 3.6.10-5a1665c8.x86_64 2026-09-28 10:40 UTC`)
- Shell: git-bash (MSYS), working dir `D:/Ai/projects/godzinywyplaty`
- Git: `HEAD` = `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f`; `git status --porcelain` = empty
- JDK: `JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17` → `openjdk version "17.0.20.1" 2026-08-18`, Temurin, `javac 17.0.20.1`
- Gradle: wrapper `gradle-8.7-bin.zip`, run with `--no-daemon`
- Rust host: `rustc 1.100.1 (20ddd0171 2026-11-25)`, `cargo 1.100.1 (3acc79c0c 2026-11-05)`
- Docker: Client 29.10.1 / Server 29.10.1 (Docker Desktop 4.101.0), Compose v5.8.1, context `desktop-linux`
- Docker test image: `rust:1.99-bookworm` digest `sha256:e6f2cff35d0f309acf8433b4f05878ed77092602c5065cc81801177da0bb3a9c`
- Database: `postgres:16` in `server-db-1` (docker compose service `db`, `localhost:5433->5432`, healthy)
- adb: `emulator-5554 device` (present; not used by this baseline task)
- Host linker condition: invoking `link.exe` from git-bash resolves to GNU coreutils `link` (not MSVC `link.exe`), producing `link: extra operand ...` / `Try 'link --help' for more information.`

## Suite details

### 1. Android JVM unit tests — PASS

Command:

```bash
cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon
```

Literal output tail:

```text
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m 4s
25 actionable tasks: 13 executed, 12 up-to-date
```

Exit code: `0`.

XML counts from `app/build/test-results/testDebugUnitTest/*.xml`:

| Test XML | tests | failures | errors | skipped |
|---|---:|---:|---:|---:|
| TEST-pl.godzinywyplaty.PlanMathTest.xml | 8 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.auth.AuthClientTest.xml | 4 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.auth.SyncEngineTest.xml | 8 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.core.MonthResultParseTest.xml | 2 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.data.AdditionsStoreTest.xml | 2 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.data.DocStampTest.xml | 2 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.data.ShiftStoreTest.xml | 4 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.payslip.PayslipParserTest.xml | 4 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.payslip.ReconcileTest.xml | 3 | 0 | 0 | 0 |
| TEST-pl.godzinywyplaty.ui.screens.account.AccountAuthUiTest.xml | 4 | 0 | 0 | 0 |
| **Total (10 files)** | **41** | **0** | **0** | **0** |

Grep roll-up across the 10 XML files: `failures="0"` ×10, `errors="0"` ×10, `skipped="0"` ×10; `tests=` values 2×3, 3×1, 4×4, 8×2 = 41.

### 2. Rust payroll core — NOT RUN (host linker failure)

Command:

```bash
cd D:/Ai/projects/godzinywyplaty/core && cargo test
```

Exit code: `101`. Cargo failed while compiling build scripts (no crate test target was built or executed).

Literal error output (first error; identical pattern repeated for `quote`, `zmij`, `serde`, `proc-macro2`, `serde_core`):

```text
   Compiling proc-macro2 v1.0.107
   Compiling quote v1.0.47
   Compiling serde_core v1.0.229
   Compiling zmij v1.0.23
   Compiling serde v1.0.229
   Compiling serde_json v1.0.154
error: linking with `link.exe` failed: exit code: 1
  |
  = note: "link.exe" "/NOLOGO" "D:\\Ai\\projects\\godzinywyplaty\\core\\target\\debug\\build\\serde_json/7e67b2013b7622fc\\out\\rustcvYbucx\\symbols.o" ... "/OUT:D:\\Ai\\projects\\godzinywyplaty\\core\\target\\debug\\build\\serde_json/7e67b2013b7622fc\\out\\build_script_build.exe" ...
  = note: some arguments are omitted. use `--verbose` to show all linker arguments
  = note: link: extra operand 'D:\\Ai\\projects\\godzinywyplaty\\core\\target\\debug\\build\\serde_json/7e67b2013b7622fc\\out\\build_script_build.build_script_build.b8ba8868a8ea14fd-cgu.0.rcgu.o'
          Try 'link --help' for more information.

note: `link.exe` returned an unexpected error

note: you may need to install Visual Studio build tools with the "C++ build tools" workload

error: could not compile `serde_json` (build script) due to 1 previous error
warning: build failed, waiting for other jobs to finish...
error: could not compile `quote` (build script) due to 1 previous error
error: could not compile `zmij` (build script) due to 1 previous error
error: could not compile `proc-macro2` (build script) due to 1 previous error
error: could not compile `serde_core` (build script) due to 1 previous error
error: could not compile `serde` (build script) due to 1 previous error
```

Result: **NOT RUN** — 0 tests executed. Per task instructions the host toolchain was not repaired and no Docker alternate route was attempted for core.

### 3. Rust server — PASS via Docker route (host route failed at link step)

Database startup:

```bash
cd D:/Ai/projects/godzinywyplaty/server && docker compose up -d db
```

```text
Container server-db-1 Running
NAME          IMAGE         COMMAND                  SERVICE   CREATED         STATUS                   PORTS
server-db-1   postgres:16   "docker-entrypoint.s…"   db        8 minutes ago   Up 8 minutes (healthy)   0.0.0.0:5433->5432/tcp, [::]:5433->5432/tcp
```

#### Host route — failed at link step, did not run

```bash
cd D:/Ai/projects/godzinywyplaty/server && DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test
```

Exit code: `101`. No tests executed; same host linker failure signature (GNU `link` resolving as `link.exe`):

```text
error: linking with `link.exe` failed: exit code: 1
  |
  = note: "link.exe" "/NOLOGO" "D:\\Ai\\projects\\godzinywyplaty\\server\\target\\debug\\build\\icu_properties_data/a545f3bbf8c7cade\\out\\rustcoQpzDy\\symbols.o" ...
  = note: some arguments are omitted. use `--verbose` to show all linker arguments
  = note: link: extra operand 'D:\\Ai\\projects\\godzinywyplaty\\server\\target\\debug\\build\\icu_properties_data/a545f3bbf8c7cade\\out\\build_script_build.build_script_build.e9e0cd2aa172fbfc-cgu.0.rcgu.o'
          Try 'link --help' for more information.

note: `link.exe` returned an unexpected error

note: you may need to install Visual Studio build tools with the "C++ build tools" workload

error: could not compile `quote` (build script) due to 1 previous error
...
error: could not compile `generic-array` (build script) due to 1 previous error
```

#### Docker route — executed and PASSED

```bash
cd D:/Ai/projects/godzinywyplaty/server && docker run --rm --network host \
  -v D:/Ai/projects/godzinywyplaty/server:/src -w /src \
  -e DATABASE_URL=postgres://gw:gw@localhost:5433/gw \
  rust:1.99-bookworm cargo test
```

Exit code: `0`.

Literal output excerpts:

```text
Unable to find image 'rust:1.99-bookworm' locally
1.99-bookworm: Pulling from library/rust
...
Digest: sha256:e6f2cff35d0f309acf8433b4f05878ed77092602c5065cc81801177da0bb3a9c
Status: Downloaded newer image for rust:1.99-bookworm
...
    Finished `test` profile [unoptimized + debuginfo] target(s) in 2m 06s
     Running unittests src/lib.rs (target/debug/deps/gw_server-7bbd5c3ab68002c0)

running 4 tests
test auth::tokens::tests::code_is_six_digits_and_salted ... ok
test auth::ratelimit::tests::email_key_hashes_and_normalises ... ok
test auth::tokens::tests::refresh_roundtrip_and_rejects_garbage ... ok
test auth::tokens::tests::access_token_roundtrip ... ok

test result: ok. 4 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.01s

     Running unittests src/main.rs (target/debug/deps/gw_server-380f568c6e952e2e)

running 0 tests

test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

     Running tests/auth.rs (target/debug/deps/auth-1d2ab008c7e52053)

running 6 tests
test weak_password_is_rejected ... ok
test delete_account_erases_user_and_rows ... ok
test register_verify_login_me_refresh_reuse_logout ... ok
test register_and_reset_do_not_reveal_accounts ... ok
test login_rate_limit_kicks_in_after_five_tries ... ok
test reset_confirm_changes_password_and_revokes_family ... ok

test result: ok. 6 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 5.55s

     Running tests/health.rs (target/debug/deps/health-4cfe08d5c483ee48)

running 1 test
test health_reports_db ... ok

test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.31s

     Running tests/sync.rs (target/debug/deps/sync-1d953dc07e6514e0)

running 9 tests
test invalid_timestamp_rejects_whole_request ... ok
test push_two_rows_then_pull_from_zero_returns_them ... ok
test stale_push_conflicts_and_keeps_existing ... ok
test more_than_500_shifts_is_rejected ... ok
test cursor_advances_and_second_pull_is_empty ... ok
test tie_with_deleted_wins ... ok
test settings_and_additions_last_write_wins ... ok
test other_users_rows_are_invisible ... ok
test pull_pages_at_500_rows_and_cursor_continues ... ok

test result: ok. 9 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.47s

   Doc-tests gw_server

running 0 tests

test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s
```

Server totals: **20 passed, 0 failed, 0 ignored** (4 lib unit + 6 auth integration + 1 health + 9 sync; main binary and doc-tests 0).

## Failing tests

No failures in the suites that executed:

- Android JVM unit tests: 0 failures / 0 errors across 41 tests.
- Rust server (Docker route): 0 failures across 20 tests.
- Rust core: no test results — suite **NOT RUN** because compilation/linking of build scripts failed on the host (exit 101).

## Failure list / signatures

| Suite | Test id | Signature | Command | Environment | Revision |
|---|---|---|---|---|---|
| Rust core | (none executed) | `error: linking with \`link.exe\` failed: exit code: 1` / `link: extra operand '...\\core\\target\\...\\build_script_build...rcgu.o'` / `Try 'link --help'` / `note: \`link.exe\` returned an unexpected error` / exit 101 | `cd D:/Ai/projects/godzinywyplaty/core && cargo test` | Windows 11, git-bash, rustc/cargo 1.100.1, MSVC target; `link.exe` resolves to GNU coreutils `link` | `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f` |
| Rust server (host route only; Docker route passed) | (none executed on host) | Same `link.exe` / `link: extra operand '...\\server\\target\\...\\build_script_build...rcgu.o'` / `Try 'link --help'` / exit 101 | `cd D:/Ai/projects/godzinywyplaty/server && DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test` | Windows 11, git-bash, rustc/cargo 1.100.1, Postgres 16 on localhost:5433 | `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f` |

Root cause of both host failures is the environment (GNU `link` shadowing MSVC `link.exe` under git-bash), not a test assertion. Both were left unrepaired per task instructions.

## Notes

- Server host failure is superseded by the Docker route, which exercised all server tests against the real Postgres instance on `localhost:5433`.
- Core suite remains without an executed pre-fix baseline; a later audit step needing core results will have to use a working Rust toolchain/link step or a Linux container route (not attempted here).
- Emulator smoke run is outside this task's scope and was not performed.
