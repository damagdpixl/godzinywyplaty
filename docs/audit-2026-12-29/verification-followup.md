# Follow-up verification — SV-2 + S3 fixes + v1.3.2 release (2026-12-30)

- Verifier: `gw-followup-1230/verify` (independent re-run of every suite/artifact check; no source edits, no commits, no staging).
- Repo: `D:/Ai/projects/godzinywyplaty`, HEAD `0b71c03` + working-tree follow-up fix set (21 modified files, +748/−41; new docs untracked; `dist/` and `app/src/main/jniLibs/*.so` git-ignored). `gradlew` mode change is staged (`M  gradlew`, index `100755`).
- Inputs read: `docs/audit-2026-12-29/{fix-sv2,fix-s3-app,fix-s3-core,review-followup,repair-rw9}.md`, `docs/RELEASE-1.3.2.md`, handoffs `fix-sv2.md`, `fix-s3-app.md`, `fix-s3-core.md`, `release-prep.md`, `review.md`, `repair-rw9.md`.
- Environment: Windows 11 git-bash; Docker `rust:1.99-bookworm`, `postgres:16` (`server-db-1` healthy on `localhost:5433`); JDK 17 at `C:/Users/Admin/AppData/Local/Android/jdk17`; Android build-tools 34.0.0; NDK 26.3.11579264.
- **Verdict: 4 of 4 criteria met.** Independent re-run confirms suites green (Android 75/0, core 43/0, server 37/0), SV-2 lock+regression tests present and passing, all 13 S3 items fixed/justified (RW-9 closed by `repair-rw9`, verified here), and the signed v1.3.2 APK matches `SHA256SUMS` and packages the rebuilt core.

## Per-criterion table

| criterion | status | evidence (re-run by this node) |
|---|---|---|
| `sv2-fixed` | **met** | `server/src/sync/handlers.rs:131` `lock_sync_user(&mut tx, user).await?;` in `push` before any `nextval`; `:195` `set transaction isolation level repeatable read, read only`; `:198` same lock in `pull`; `:251-255` `pg_advisory_xact_lock(hashtext($1))`. Server suite re-run: `tests/sync.rs` **16 passed, 0 failed**, incl. `incremental_pulls_with_interleaved_pushes_never_miss_rows`, `push_waits_for_inflight_push_lock_and_pull_sees_both_rows`, `pull_waits_for_inflight_push_lock_and_delivers_committed_row`, `push_then_pull_from_zero_includes_row_and_next_matches_snapshot_max`. Pre-fix failure (13/3, 15/60 ids missed) is recorded in `fix-sv2.md` and reasoned in `review-followup.md` (not re-run here — reverting source is outside verify scope). |
| `s3-fixed` | **met** | All 13 items: RD-2, RD-3, RD-4, RD-6, RD-7, RW-5, RW-6, RW-7, RW-8, RW-11 fixed with passing regression tests; RD-5 already fixed at base `0b71c03` with evidence; **RW-9 fixed and verified here** — `git ls-files -s gradlew` → `100755 1aa94a42… 0 gradlew`; `scripts/build_all.sh` diff (+17/−2) removes the silent `GRADLE=gradle` fallback (`grep 'GRADLE=gradle'` rc=1); `scripts/test_build_all.sh` (+58/−2) adds cases (e)–(h); `bash scripts/test_build_all.sh` → PASS (a)–(h), exit 0; `bash scripts/test_release.sh` → PASS (a)–(d), exit 0. No open S1/S2 review-followup finding (RF-1 S3 now closed by repair-rw9; RF-2..RF-4 are S3 non-blocking notes). |
| `suites-green` | **met** | Android: `BUILD SUCCESSFUL in 14s`, exit 0; XML parse → 17 suites, **75 tests, 0 failures, 0 errors, 0 skipped** (≥68, no drop). Core: **43 passed, 0 failed** (22 unit + 21 fixture, 0 doc-tests, ≥40), exit 0; jniLibs shas equal `fix-s3-core.md` "after" values. Server: **37 passed, 0 failed** (10 lib + 10 auth + 1 health + 16 sync, ≥33, incl. 4 SV-2 tests), exit 0. |
| `release-built` | **met** | `dist/godzinywyplaty-1.3.2.apk` (16,245,858 B) exists; `cd dist && sha256sum -c SHA256SUMS` → both lines `OK` (exit 0); `apksigner verify --print-certs` exit 0, cert SHA-256 `492d4c77a4c57ccde63bce355cdd1e4ad0107b7a9273535cbabebe7096e28f63` (identical to 1.3.1); `aapt dump badging` → `versionCode='8' versionName='1.3.2'`; `docs/RELEASE-1.3.2.md` exists (10,897 B); APK carries the rebuilt core — packaged `lib/arm64-v8a/libgodziny_core.so` (454,016 B, sha `5645d8f0…`) equals `llvm-strip --strip-unneeded` of jniLibs arm64 `.so` (`4af60eb7…`, 454,024 B), and contains both schema fields, both error strings and both JNI exports. |

## 1. Android suite (re-run)

```sh
cd D:/Ai/projects/godzinywyplaty
JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew :app:testDebugUnitTest --rerun --no-daemon
```

Literal tail:

```text
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 14s
25 actionable tasks: 2 executed, 23 up-to-date
GRADLE_EXIT=0
```

XML count from `app/build/test-results/testDebugUnitTest/*.xml` (parsed with Python `xml.etree`):

```text
pl.godzinywyplaty.DayClockTest: tests=1 failures=0 errors=0 skipped=0
pl.godzinywyplaty.PlanMathTest: tests=9 failures=0 errors=0 skipped=0
pl.godzinywyplaty.auth.AuthClientTest: tests=11 failures=0 errors=0 skipped=0
pl.godzinywyplaty.auth.SyncEngineTest: tests=13 failures=0 errors=0 skipped=0
pl.godzinywyplaty.core.MonthRequestTest: tests=4 failures=0 errors=0 skipped=0
pl.godzinywyplaty.core.MonthResultParseTest: tests=2 failures=0 errors=0 skipped=0
pl.godzinywyplaty.data.AdditionsBookTest: tests=2 failures=0 errors=0 skipped=0
pl.godzinywyplaty.data.AdditionsStoreTest: tests=3 failures=0 errors=0 skipped=0
pl.godzinywyplaty.data.DocStampTest: tests=2 failures=0 errors=0 skipped=0
pl.godzinywyplaty.data.ShiftStoreTest: tests=4 failures=0 errors=0 skipped=0
pl.godzinywyplaty.payslip.PayslipParserTest: tests=5 failures=0 errors=0 skipped=0
pl.godzinywyplaty.payslip.PayslipStateCodecTest: tests=4 failures=0 errors=0 skipped=0
pl.godzinywyplaty.payslip.ReconcileTest: tests=3 failures=0 errors=0 skipped=0
pl.godzinywyplaty.ui.screens.FieldSyncTest: tests=4 failures=0 errors=0 skipped=0
pl.godzinywyplaty.ui.screens.NavPolicyTest: tests=3 failures=0 errors=0 skipped=0
pl.godzinywyplaty.ui.screens.SettingsMappingTest: tests=1 failures=0 errors=0 skipped=0
pl.godzinywyplaty.ui.screens.account.AccountAuthUiTest: tests=4 failures=0 errors=0 skipped=0
SUITES=17 TOTAL=75 FAILURES=0 ERRORS=0 SKIPPED=0
```

All 7 new app regression tests found as passed `<testcase>` entries:

```text
AuthClientTest::wipeRacingLoginNeverLeavesSignedInWithEmptyStore            passed
AuthClientTest::tokenLoadRunsOffCallerThread                                passed
SyncEngineTest::failedSettingsWriteKeepsCursor                              passed
SyncEngineTest::pushIsChunkedAtTheServerLimit                               passed
AdditionsBookTest::concurrentSavesOfDifferentMonthsAllSurvive               passed
NavPolicyTest::calendarMonthFollowsRolloverButSurvivesRotation              passed
MonthRequestTest::mergedDaySegmentsAreSortedByStartTime                     passed
```

75 ≥ 68 baseline, no drop.

## 2. Rust core suite (re-run)

```sh
docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src -e CARGO_TARGET_DIR=/tmp/target rust:1.99-bookworm cargo test
```

Literal results: unit `test result: ok. 22 passed; 0 failed; 0 ignored`; `tests/fixture.rs` `test result: ok. 21 passed; 0 failed; 0 ignored`; doc-tests `0 passed; 0 failed`; `CORE_EXIT=0`. Total **43 passed, 0 failed** (≥40). New tests observed `ok`:

```text
schedule::tests::segment_order_does_not_change_overtime_or_night ... ok
out_of_order_segments_keep_overtime_night_the_same ... ok
netto_and_do_wyplaty_overflow_come_back_as_json_errors ... ok
```

Source: `core/src/payroll.rs:229` `.checked_add(grosz)`, `:238` `.checked_sub(grosz)`; `core/src/schedule.rs:52` `out.sort_unstable();`.

jniLibs sha256 vs `fix-s3-core.md` "after" values:

```text
4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af *app/src/main/jniLibs/arm64-v8a/libgodziny_core.so  (454024 B)
79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f *app/src/main/jniLibs/x86_64/libgodziny_core.so   (500472 B)
4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af *dist/libgodziny_core-arm64-1.3.2.so          (454024 B)
```

Exact match with `fix-s3-core.md` "after" hashes.

## 3. Rust server suite (re-run)

```sh
cd D:/Ai/projects/godzinywyplaty/server && docker compose up -d db
# -> Container server-db-1 Running      (COMPOSE_EXIT=0)
# docker compose ps -> server-db-1 postgres:16 Up 28 minutes (healthy) 0.0.0.0:5433->5432/tcp
# docker inspect -> /server-db-1 health=healthy

docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-server-target:/target -v gw-server-registry:/usr/local/cargo/registry -w /src \
  -e CARGO_TARGET_DIR=/target -e DATABASE_URL=postgres://gw:***@localhost:5433/gw \
  rust:1.99-bookworm cargo test
```

(`***` is the local dev password `gw` set in `server/docker-compose.yml`.)

Literal results: `src/lib.rs` `10 passed; 0 failed`; `src/main.rs` `0 passed`; `tests/auth.rs` `10 passed; 0 failed`; `tests/health.rs` `1 passed; 0 failed`; `tests/sync.rs` `16 passed; 0 failed`; doc-tests `0 passed; 0 failed`; `SERVER_EXIT=0`. Total **37 passed, 0 failed** (≥33). SV-2 tests observed `ok`:

```text
push_then_pull_from_zero_includes_row_and_next_matches_snapshot_max ... ok
push_waits_for_inflight_push_lock_and_pull_sees_both_rows ... ok
pull_waits_for_inflight_push_lock_and_delivers_committed_row ... ok
incremental_pulls_with_interleaved_pushes_never_miss_rows ... ok
```

## 4. S3 item-by-item check

Diffstat (working tree vs `0b71c03`): 21 files, +748/−41 — app Kotlin 8 main + 6 test, `core/src/{payroll,schedule}.rs` + `core/tests/fixture.rs`, `server/src/sync/handlers.rs` + `server/tests/sync.rs`, `app/build.gradle` + `PROGRESS.md`; plus `scripts/build_all.sh` (+17/−2), `scripts/test_build_all.sh` (+58/−2), `gradlew` mode.

| item | status | source diff observed | regression test observed passing | notes |
|---|---|---|---|---|
| RD-2 | fixed | `AuthClient.kt` `storeGate.withLock`, epoch-guarded `wipe(started)`, `tokens.clear()` inside gate | `AuthClientTest.wipeRacingLoginNeverLeavesSignedInWithEmptyStore` | +49 lines in AuthClient.kt |
| RD-3 | fixed (Kotlin + Rust) | `MonthRequest.kt` `sortedWith(compareBy(startMin, endMin))`; `core/src/schedule.rs:52` `out.sort_unstable()` | `MonthRequestTest.mergedDaySegmentsAreSortedByStartTime`; `schedule::tests::segment_order_does_not_change_overtime_or_night`; `fixture.rs::out_of_order_segments_keep_overtime_night_the_same` | — |
| RD-4 | fixed | `AdditionsBook.kt` `@Synchronized`; `Repo.kt` `saveSettings … synchronized(lock)` | `AdditionsBookTest.concurrentSavesOfDifferentMonthsAllSurvive` | — |
| RD-5 | already fixed at base `0b71c03` (evidence recorded; no diff in this follow-up) | `git diff 0b71c03 --stat -- docs/engine.md docs/contracts.md` empty; `git diff 6d573b5 0b71c03 --stat` shows the docs were fixed in base (engine.md +54/−15, contracts.md +24/−6); `git show 6d573b5:docs/engine.md:38` still had `nightBase "rate" -> rate`; now matches `core/src/rules.rs:61` `!matches!(night_base, "own" \| "rate")` | n/a (docs) | not-a-bug for this diff, evidence in `review-followup.md` |
| RD-6 | fixed | `AppNav.kt` pure `syncCalendarMonth`, `rememberSaveable` `lastMonth` | `NavPolicyTest.calendarMonthFollowsRolloverButSurvivesRotation` | — |
| RD-7 | fixed | `core/src/payroll.rs:229` `.checked_add`, `:238` `.checked_sub` → `"amount out of range"` | `fixture.rs::netto_and_do_wyplaty_overflow_come_back_as_json_errors` | 101 items → error; 100 boundary still succeeds |
| RW-5 | fixed | same as RD-6 | same as RD-6 | — |
| RW-6 | fixed | `AuthClient.kt` `_state` starts `SignedOut`; init coroutine on `Dispatchers.IO` loads via `storeGate`, publishes `SignedIn` only if `epoch == 0L` | `AuthClientTest.tokenLoadRunsOffCallerThread` | — |
| RW-7 | fixed | `Repository.kt` `saveSettings(): Boolean`; `SettingsStore.kt` `save(): Boolean` (`commit()`); `SyncEngine.kt` `pullDocs` false → `io_error` before `cursor.save` | `SyncEngineTest.failedSettingsWriteKeepsCursor` | — |
| RW-8 | fixed | `SyncEngine.kt` `chunked(PUSH_SHIFTS)`, `PUSH_SHIFTS = 500` (matches server `MAX_SHIFTS = 500`) | `SyncEngineTest.pushIsChunkedAtTheServerLimit` | 501 rows → 2 PUTs ≤500 each, docs once |
| RW-9 | **fixed (verified here)** | `git ls-files -s gradlew` → `100755 1aa94a4269074199e6ed2c37e8db3e0826030965 0 gradlew` (was `100644`, index mode staged `M `); `scripts/build_all.sh` `run_gradle()` selector: `GRADLE` env → wrapper exec → `sh "$ROOT/gradlew"` → fail-fast `ERROR: …/gradlew is missing`; `grep -n 'GRADLE=gradle' scripts/build_all.sh` rc=1 | `bash scripts/test_build_all.sh` → PASS (a)–(h), incl. (e) no system-gradle call, (f) non-exec gradlew via `sh`, (g) missing gradlew fails fast, (h) `GRADLE` override; `bash scripts/test_release.sh` → PASS (a)–(d); `bash -n scripts/*.sh` rc=0 | closes `review-followup.md` RF-1; evidence `repair-rw9.md` |
| RW-11 | fixed | same as RD-4 | same as RD-4 | — |

Review-followup findings: RF-1 (S3, criterion-cited, RW-9) — now closed by `repair-rw9` + this verification; RF-2, RF-3, RF-4 are S3 non-blocking notes. **No open S1/S2 finding.**

## 5. Release artifact checks (re-run)

```text
$ ls -l docs/RELEASE-1.3.2.md dist/godzinywyplaty-1.3.2.apk dist/SHA256SUMS
-rw-r--r-- 1 Admin 197121 16245858 dist/godzinywyplaty-1.3.2.apk
-rw-r--r-- 1 Admin 197121      188 dist/SHA256SUMS
-rw-r--r-- 1 Admin 197121    10897 docs/RELEASE-1.3.2.md

$ sha256sum dist/godzinywyplaty-1.3.2.apk
4d2a00aa4be19bbd3c98156f63b7148ebfdfe4154b543ad2188bc4f22f857be3 *dist/godzinywyplaty-1.3.2.apk

$ cd dist && sha256sum -c SHA256SUMS
godzinywyplaty-1.3.2.apk: OK
libgodziny_core-arm64-1.3.2.so: OK
sha_check_rc=0

$ JAVA_HOME=.../jdk17 build-tools/34.0.0/apksigner.bat verify --print-certs dist/godzinywyplaty-1.3.2.apk
Signer #1 certificate DN: CN=GodzinyWyplaty, OU=personal, O=personal, L=Poznan, C=PL
Signer #1 certificate SHA-256 digest: 492d4c77a4c57ccde63bce355cdd1e4ad0107b7a9273535cbabebe7096e28f63
apksigner_rc=0
# dist/godzinywyplaty-1.3.1.apk prints the identical SHA-256 -> same 1.3.1 keystore

$ build-tools/34.0.0/aapt.exe dump badging dist/godzinywyplaty-1.3.2.apk | grep -E '^package:|^native-code:'
package: name='pl.godzinywyplaty' versionCode='8' versionName='1.3.2' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
native-code: 'arm64-v8a'
```

`docs/RELEASE-1.3.2.md` header confirms `# GodzinyWyplaty 1.3.2` / `versionCode 8` / same signing key as 1.3.1 / production host `https://godziny.nazarii.space`.

APK packages the rebuilt core:

```text
unzip -l dist/godzinywyplaty-1.3.2.apk | grep 'lib/.*\.so'
   454016  1981-01-01 01:01   lib/arm64-v8a/libgodziny_core.so
 11064544  1981-01-01 01:01   lib/arm64-v8a/libmlkit_google_ocr_pipeline.so

unzip -p APK lib/arm64-v8a/libgodziny_core.so > scratch/apklib/libgodziny_core.so
size 454016; sha256 5645d8f04c4cecba5b8242aafe74e9e74d8515f3dcaa82b8c219f79d82cd8c9f

strings/grep counts in packaged lib:
overtimeDayPercent: 2
overtimeNightPercent: 2
amount out of range: 1
bad dow: 1
Java_pl_godzinywyplaty_NativeCalc_add: 1
Java_pl_godzinywyplaty_NativeCalc_summary: 1

llvm-strip --strip-unneeded (NDK 26.3.11579264) of app/src/main/jniLibs/arm64-v8a/libgodziny_core.so
  (4af60eb7…, 454024 B) -> 454016 B, sha256 5645d8f04c4cecba5b8242aafe74e9e74d8515f3dcaa82b8c219f79d82cd8c9f
packaged APK lib sha256       -> 5645d8f04c4cecba5b8242aafe74e9e74d8515f3dcaa82b8c219f79d82cd8c9f   (identical)
```

The 8-byte size delta is AGP's `--strip-unneeded`; the APK carries exactly the rebuilt core binary.

## 6. Risks / open items

- **No criterion is unmet.** `s3-fixed` now holds because RW-9 is fixed + tested; all four criteria verified by re-run evidence above.
- Non-blocking doc staleness: `PROGRESS.md:6` still says `Open: RW-9 (gradlew tracked 100644)` — written by `release-prep` before `repair-rw9` landed. It does not reopen RW-9 (the code/harness fix is present and verified) but should be corrected before the parent commits. By declared write scope this path belongs to `release-prep`; no failing check to attribute.
- Non-blocking S3 review notes accepted: RF-2 (`AuthSession` starts `SignedOut`; Account UI can flash signed-out/pending for a frame on process start), RF-3 (`SettingsStore.save` `commit()` runs on Main via `MainActivity`), RF-4 (test-seam notes: pure `syncCalendarMonth`, timing-based assertions, `Repo`/`SettingsStore` not JVM-tested).
- Pre-fix fail-without-fix was not re-executed by this verify node (no source edits allowed); it rests on producer reports (`fix-sv2.md` 13/3 → 16/0, 15/60 ids missed; `fix-s3-app.md` 75 run/7 failed exactly the new tests; `fix-s3-core.md` 21/1 + 19/2 → 43/0; `repair-rw9.md` case (f) would take the old `GRADLE=gradle` branch) and the review's independent reasoning over the test code.
- Release is prepared but not committed/tagged/pushed; `gradlew` mode change is staged in the shared index (`M  gradlew`), `dist/` and `jniLibs` are git-ignored, and all source/doc edits are uncommitted — parent-owned per task.
- This node wrote only `docs/audit-2026-12-29/verification-followup.md` (overwriting the earlier stale draft) plus the handoff outside the repo; no source edits, no commits, no staging. Scratch artifacts under the harness scratch dir (`server-test.log`, `apklib/`) are outside the repo.
