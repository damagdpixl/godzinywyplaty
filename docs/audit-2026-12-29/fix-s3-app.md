# APP-area S3 review fixes (RD-2, RD-3 Kotlin, RD-4/RW-11, RD-6/RW-5, RW-6, RW-7, RW-8) — 2026-12-30

Scope: the app-side findings from `docs/audit-2026-12-29/review-deep.md` and `review-wide.md`
assigned to this part. Minimal code changes + JVM regression tests (JUnit 4 + `org.json`, no new
Gradle dependencies, no new strings or resources touched).

## Verification (real runs)

- `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`
  → **BUILD SUCCESSFUL**, **75 tests, 0 failures, 0 errors, 0 skipped**, 17 suites
  (baseline 68 tests / 17 suites → +7 new regression tests). Counts read from
  `app/build/test-results/testDebugUnitTest/*.xml`:
  AuthClientTest 11, SyncEngineTest 13, MonthRequestTest 4, AdditionsBookTest 2, NavPolicyTest 3,
  and the other 12 suites unchanged (total 75).
- **Fail-without-fix check (real run):** the eight production files were temporarily restored to
  the pre-fix behaviour (old `wipe()`, synchronous constructor load, unlocked `AdditionsBook.save`,
  ignored settings-save result, single unbounded `PUT /sync`, old calendar reset, unsorted
  `days` segments) while keeping the new tests: `testDebugUnitTest` → **75 tests completed, 7
  failed**, and the 7 failures were exactly the 7 new tests below (all 68 baseline tests still
  passed). Fixes were then restored and the suite re-run green (75/0).
- No files outside `app/src/main/java/**`, `app/src/test/**` and this report were modified.

## Fix table

| item | status | files | test | evidence |
|---|---|---|---|---|
| RD-2 | fixed | `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt` | `auth/AuthClientTest.kt` — `wipeRacingLoginNeverLeavesSignedInWithEmptyStore` | `AuthSession.wipe(expected: Long? = null)` now takes `storeGate` around the epoch-guarded state mutation and the `tokens.clear()` (IO) in one critical section; `refresh` passes `wipe(started)` on the missing-token and 401 paths so a wipe whose epoch moved (login/logout won) is dropped instead of clearing the newer session's store. Test blocks the new login inside `tokens.save` (holding `storeGate`), starts `resetConfirm`'s wipe, releases the save: final state is `SignedOut` + empty store. Pre-fix run: final state was `SignedIn(new@b.pl)` + empty store → test failed. |
| RD-4 / RW-11 | fixed | `app/src/main/java/pl/godzinywyplaty/data/AdditionsBook.kt`, `data/Repo.kt` | `data/AdditionsBookTest.kt` — `concurrentSavesOfDifferentMonthsAllSurvive` | `AdditionsBook.save` is `@Synchronized`; the same current→copy→write→publish pattern in `Repo.saveSettings` is now inside `synchronized(lock)` (shared with the shift paths). Test starts 8 threads on a latch, each saving a distinct month: all 8 keys must be in `docs.value` and in `additions.json`. Pre-fix run: assertion failed (lost months / colliding tmp writes). Note: `Repo.saveSettings` itself needs an Android `Context`, so the JVM regression test pins `AdditionsBook`; `Repo` keeps the same lock helper as `upsert`/`deleteShift`. |
| RD-6 / RW-5 | fixed | `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt` | `ui/screens/NavPolicyTest.kt` — `calendarMonthFollowsRolloverButSurvivesRotation` | Extracted pure `syncCalendarMonth(calMonthStr, lastMonth, currentMonth)`: resets `calMonthStr` to `currentMonth` only when `calMonthStr == lastMonth` (untouched calendar, real rollover), and always advances `lastMonth`. `AppNav` keeps `lastMonth` in `rememberSaveable` and the `LaunchedEffect(month)` calls the helper, so rotation/process restore keeps the browsed month. Test covers rotation with a browsed month (kept), untouched rollover (follows), post-rollover rotation, browsing then rotation, second rollover while browsing. Pre-fix (`currentMonth to currentMonth`) failed the first case. |
| RW-6 | fixed | `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt` | `auth/AuthClientTest.kt` — `tokenLoadRunsOffCallerThread` + `RecordingTokens.loadThreads` in `auth/TestFakes.kt` | `AuthSession._state` starts at `SignedOut`; an `init` coroutine on `Dispatchers.IO` loads tokens through `storeGate`, and publishes `SignedIn(saved.email)` under `stateLock` only if `epoch == 0L` (a login/logout/wipe that landed first bumps epoch, so a stale load cannot overwrite newer state). `TokenStore.load`/Keystore decrypt no longer runs in the constructor on the Compose main thread. Test prefills the store and asserts the load ran on a thread other than the caller's and the state becomes `SignedIn`. Pre-fix run (synchronous load) failed the thread assertion. |
| RW-7 | fixed | `app/src/main/java/pl/godzinywyplaty/data/Repository.kt`, `data/Repo.kt`, `data/SettingsStore.kt`, `auth/SyncEngine.kt` | `auth/SyncEngineTest.kt` — `failedSettingsWriteKeepsCursor` (+ `FakeRepo.failSettings`) | `Repository.saveSettings` returns `Boolean`; `SettingsStore.save` now uses `commit()` and returns its result; `Repo.saveSettings` returns `false` without publishing when the write fails; `SyncEngine.pullDocs` returns `false` on a failed settings save, and `round()` throws `io_error` before `cursor.save(since)` — same gate as additions/shifts (AC-11). Test makes a newer server settings doc arrive while `saveSettings` returns false: sync fails `io_error`, cursor stays 5, local settings stay `30.00`/100. Pre-fix run (ignored result) advanced the cursor → test failed. |
| RW-8 | fixed | `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt` | `auth/SyncEngineTest.kt` — `pushIsChunkedAtTheServerLimit` | `round()` splits `repo.allShifts()` (tombstones included) into batches of `PUSH_SHIFTS = 500` (matches `MAX_SHIFTS = 500` in `server/src/sync/handlers.rs:20,111-113`) and aggregates `applied`/`conflicts` across the `PUT /sync` responses; any conflict still replays the pull from `since=0`. `pushBody(shifts, withDocs)` attaches `settings`/`additions` only to the first batch, keeping the once-per-sync semantics; an empty local store still sends one `PUT` so docs push. Test uses 501 rows (some tombstones) against a stub server that returns `400 too_many_shifts` for >500 shifts: asserts 2 PUTs each ≤500 shifts, 501 unique ids pushed, settings and additions present exactly once (first PUT), cursor 9. Pre-fix run sent one 501-shift PUT → `too_many_shifts` → test failed. |
| RD-3 (Kotlin) | fixed | `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt` | `core/MonthRequestTest.kt` — `mergedDaySegmentsAreSortedByStartTime` | `MonthRequest.build` collects each date's segments in a list and emits them sorted by `(startMin, endMin)` — primary key `startMin` as requested, `endMin` tie-break so equal-start segments are ascending like Rust's `out.sort_unstable()` on `(start, end)` in `core/src/schedule.rs:52`. An overnight tail (`[0..180]`) now sorts after a same-day `[0..60]` segment instead of before it. Test uses non-chronological same-date caller input and the overnight-tail + 00:00–01:00 merge: expects `[360..840, 1020..1260, 1320..1440]` on 2026-12-07 and `[0..60, 0..180]` on 2026-12-08, total 1080 min. Pre-fix run had unsorted segments → test failed. The Rust half (`worked_segments` sort + `segment_order_does_not_change_overtime_or_night` test) is already present in `core/src/schedule.rs` and was not touched (out of app scope). |

## Items not fixed / not-a-bug

None for this scope: all seven assigned items are fixed with a regression test that failed before
the fix. Findings owned by other parts (RD-1/RD-5/RD-7, RW-1..RW-4, RW-9, RW-10, Rust/server/core
halves) were not touched.

## Notes / not checked by this node

- `assembleDebug` / release build, emulator smoke, Rust suites: owned by other parts/verify node;
  only `testDebugUnitTest` was run here (it compiles main + unit-test sources).
- `Repo.saveSettings`'s `synchronized(lock)` and `SettingsStore.save`'s `commit()` have no direct
  JVM test because `Repo`/`SettingsStore` need an Android `Context`; their contract is pinned via
  `Repository.saveSettings(): Boolean` + `SyncEngineTest.FakeRepo` and the failing-settings test.
- No string/resource/manifest changes.
