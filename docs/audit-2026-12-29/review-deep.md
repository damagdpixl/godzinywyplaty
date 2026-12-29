# Deep review — uncommitted change set (2026-12-29)

- Reviewer: `gw-bughunt-1229/review-deep` (read-only; no source edits, no commits, no Gradle/cargo/docker/emulator runs).
- Repo: `D:/Ai/projects/godzinywyplaty` (branch `master`, base HEAD `6d573b5`, worktree + 46 modified / 12 new tracked files, reviewed 2026-12-30 00:00–00:20 CET).
- Inputs read in full: `docs/audit-2026-12-29/{triage,fix-app,fix-core,fix-server,fix-build-docs}.md` and the four handoff reports; `git status --porcelain`; `git diff` (every hunk); every new file (`DayClock.kt`, `AdditionsBook.kt`, `PayslipStateCodec.kt`, 7 new JVM tests, 2 shell harnesses); every changed source file read in full (Kotlin main, Rust core, Rust server, scripts, `app/build.gradle`, changed docs).
- `docs/audit-2026-12-29/emulator-smoke.md` did **not exist** at review time (emulator smoke was still running: new screenshots were being written up to 00:02). Emulator criteria are not judged here.

## Findings

Severity: **S1** release blocker, **S2** must fix before merge, **S3** non-blocking observation.

| ID | Sev | Blocks merge | Area | File:line |
|---|---|---|---|---|
| RD-1 | S2 | **yes** | docs / T-24 | `docs/HANDOFF-auth.md:182-186` vs `docs/auth-contract.md:72-80`, `docs/sync-contract.md:30-37`, `docs/plan-auth.md:21,23,26` |
| RD-2 | S3 | no | app auth | `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:217-225` |
| RD-3 | S3 | no | app core + core | `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt:123-126`, `core/src/schedule.rs:89` |
| RD-4 | S3 | no | app data | `app/src/main/java/pl/godzinywyplaty/data/AdditionsBook.kt:24-34`, `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:49` |
| RD-5 | S3 | no | docs | `docs/engine.md:64-66` vs `core/src/rules.rs:61` |
| RD-6 | S3 | no | app nav | `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt:105` |
| RD-7 | S3 | no | core | `core/src/payroll.rs:212` vs `:228`, `:235` |

### RD-1 (S2, blocking) — T-24 is only one-quarter done: three contract docs still describe the pre-1.3.1 wire and pre-audit status

Changed line (`docs/HANDOFF-auth.md:182-184`):
> `**Known gaps (as of 1.3.1, 2026-12-29).** The base-URL mismatch is gone: 1.3.1 releases are built with -PauthBaseUrl=https://godziny.nazarii.space and both the router and the client use root paths (/auth/*, /sync, /health).`

Why wrong: the handoff now asserts the current wire, but the docs it points readers to were not updated (fix-build-docs recorded this as "BLOCKED BY SCOPE"; it is still an unfixed audit item, not a deferred/not-a-bug one):

- `docs/auth-contract.md:72-80` still says `### Sync (phase 4, not v1)` with `GET /sync?since=<iso>` → `{"server_time": "...", "shifts": ...}` and an ISO `updatedAt` in the shift shape; the real wire is `since=<server_seq>` (ms `updatedAt`, `next`, `settings`, `additions`, see `docs/sync-contract.md`). The 60 s refresh grace / reuse-revokes-family rule (T-16) is not documented either. (Also `:64` still shows `{"token": "opaque"}` for reset/confirm, while the server requires `<email>:<code>`.)
- `docs/sync-contract.md:30-37` mentions only `400 invalid_timestamp`; `too_many_shifts` and `too_many_additions` (T-21 landed the latter) are absent.
- `docs/plan-auth.md:21,23,26` still say reset sends a bare code, sync ignores settings/additions, and the base URL is `http://10.0.2.2:8081/api/v1`.

Triage T-24 verify chain still fails (6 greps): `grep 'sync-contract.md' docs/auth-contract.md` → 0; `grep 'since=<iso>'` → 1; `grep '60 s'` → 0; `grep 'too_many_shifts' docs/sync-contract.md` → 0; `grep 'too_many_additions'` → 0; `grep "app.s base URL is the emulator dev host" docs/plan-auth.md` → 1. `fix-build-docs.md` §"T-24 remainder" already lists the exact edits.

Suggested fix: apply the three edits exactly as listed in `fix-build-docs.md` lines 36-38 / `triage.md` T-24 items 1-2 and 4 (auth-contract §Sync pointer + grace rule; sync-contract push error codes; plan-auth rows 21/23/26), then re-run the T-24 grep chain.

### RD-2 (S3) — `wipe()` clears the token store outside the state lock: a concurrent `login()` can be undone

Changed lines (`AuthClient.kt:218-224`):
```kotlin
synchronized(stateLock) { access = null; epoch++; pendingEmail = null; _state.value = AuthState.SignedOut }
storeGate.withLock { withContext(Dispatchers.IO) { tokens.clear() } }
```
Why wrong: the state mutation and the store clear are two separate critical sections. Interleaving: `logout()`/401 `wipe()` runs the `synchronized` block (epoch 0→1, SignedOut), then blocks before `storeGate`; `login()` acquires `storeGate`, saves `r_new`, sets epoch 2 and `SignedIn` inside `stateLock`, releases `storeGate`; `wipe()` then acquires `storeGate` and clears the *new* login's tokens. Result: `_state = SignedIn` + in-memory `access` set, but the Keystore store is empty — next process start is signed out and the first refresh fails with `saved == null` → wipe. Narrow (requires login racing a logout/401 wipe), but it is in the new epoch/storeGate logic added by T-5, and the rest of T-5 was built to close exactly this class of race.

Suggested fix: clear inside the same `storeGate` section and re-check the epoch, e.g.
```kotlin
suspend fun wipe(expected: Long? = null) {
    storeGate.withLock {
        val changed = synchronized(stateLock) {
            if (expected != null && epoch != expected) return
            access = null; epoch++; pendingEmail = null; _state.value = AuthState.SignedOut
            true
        }
        if (changed) withContext(Dispatchers.IO) { tokens.clear() }
    }
}
```
(or at minimum hold `storeGate` around both the state mutation and `tokens.clear()`, so `login()` serializes after the clear).

### RD-3 (S3) — merged `days` segments are not sorted by start time; core overtime takes the "tail" in list order

Changed lines: `MonthRequest.kt:125` `byDay.getOrPut(d) { JSONArray() }.put(seg)` and `core/src/schedule.rs:89` `for &(start, end) in segments.iter().rev() {`.

Why wrong: T-1 merges all shifts of a date into one `days` entry in shift-processing order (`monthShifts` is only `sortedBy { it.date }`; stable, so same-date shifts stay in caller order, and an overnight shift's next-day tail is appended before that next day's own shifts). `schedule::Day::overtime` assumes the segment list is chronological and takes the overtime tail from the end of the list. With an overlapping/adjacent case — e.g. day D shift 22:00–03:00 (tail `[0..180]` on D+1) plus a D+1 shift 00:00–01:00 (`[0..60]`, appended after the tail) and enough other D+1 work to create overtime — the reverse walk takes `[0..60]` before `[0..180]`, so `ot_night` is classified against the wrong minutes. That changes money (50 % vs 100 % `ot_night`) whenever the night window is not the default wrapping 22:00–06:00 (e.g. 02:00–06:00). `worked()` and `night()` are order-independent, so only `overtime` is affected.

Suggested fix: sort each date's segments before emitting: collect `List<Pair<LocalDate, JSONObject>>` per day and emit `segs.sortedBy { it.getInt("startMin") }` (or sort by `startMin`/`endMin` in `MonthRequest` right before building the `days` array; and/or sort `out` in `worked_segments()` in Rust).

### RD-4 (S3) — additions/settings read-modify-write is unsynchronized now that sync writes on `Dispatchers.IO`

Changed lines: `SyncEngine.kt:49` `Result.success(withContext(Dispatchers.IO) { round() })`; `AdditionsBook.kt:27-32` `val next = HashMap(_docs.value) … _docs.value = next`.

Why wrong: T-6 moved `round()` (which calls `repo.saveAdditions` / `repo.saveSettings`) off the main thread, while UI edits call the same methods on main. `AdditionsBook.save` reads `_docs.value`, builds `next` from that snapshot, writes the file, then publishes; two concurrent saves for different months lose one map entry (and the two `writeAtomic` calls can interleave). `Repo.saveSettings` has the same `current → copy → write → publish` pattern. Low likelihood (UI edits and Account-screen sync rarely overlap; `rememberCoroutineScope` cancels on leaving Account), but the change created the concurrency.

Suggested fix: guard `AdditionsBook.save` (and `Repo.saveSettings`) with a `synchronized(lock)` like `Repo.upsert`/`deleteShift` already use; the disk write is already tiny and the `shifts` path does exactly this.

### RD-5 (S3) — `docs/engine.md` is now slightly inaccurate about the rebuilt core

Changed lines (`docs/engine.md:64-66`, written by T-23):
> `` `nightRate` is `rate` only when the wire field `nightBase` is exactly `"rate"` — the value the app sends for the "Własna" (own-rate) setting — and `minRate` for anything else, including `"minimum"`. ``

Why wrong: fix-core changed `core/src/rules.rs:61` to `use_night_min_rate: !matches!(self.night_base.as_str(), "own" | "rate")` and changed `schedule.rs` so `breakMin` is trimmed off the tail before `worked()`, `night()` and `overtime()`; `engine.md:30-31` still shows `day worked = Σ(segment.endMin - startMin) - breakMin` and `night = Σ overlap(segment, …)` on raw segments. The doc still matches what the Android client sends (T-1 sends `"rate"`, Kotlin never sends `breakMin`), so this is drift, not a user-visible error. fix-core already listed these in its handoff "Doc drift" note.

Suggested fix: amend `engine.md:64` to "`\"rate\"` (the app value) or `\"own\"` (legacy alias)" and add one sentence that `breakMin ≥ 0` is trimmed off the tail before worked/night/overtime; optionally note `dow` 1..=7, non-negative amounts, percents 0..=100 in `contracts.md`.

### RD-6 (S3) — `LaunchedEffect(month)` resets the saved calendar month on every activity recreation

Changed line (`AppNav.kt:105`): `LaunchedEffect(month) { calMonthStr = month.toString() }`.

Why wrong: the intent is to reset only when the month actually changes (DayClock refresh across midnight). But `LaunchedEffect(month)` runs on every fresh composition, including rotation/process recreation, so a user who browsed the calendar to another month and rotates the phone is snapped back to the current month — defeating the `rememberSaveable` directly above (`AppNav.kt:102`). Before this change `calMonthStr` survived rotation. Matches triage's prescribed snippet, so it is a side effect of the planned change rather than a deviation.

Suggested fix: remember the last seen current month and only reset when it changed, e.g.
```kotlin
var lastCurrentMonth by rememberSaveable { mutableStateOf(month.toString()) }
LaunchedEffect(month) {
    if (calMonthStr == lastCurrentMonth) calMonthStr = month.toString()
    lastCurrentMonth = month.toString()
}
```

### RD-7 (S3) — CC-8 overflow hardening stops at `brutto`; netto/do-wyplaty accumulation is still unchecked `i64`

Changed line (`core/src/payroll.rs:212`): `let brutto = i64::try_from(brutto_sum).map_err(|_| "amount out of range".to_string())?;`

Why wrong: `netto += grosz` (`:228`) and `do_wyplaty -= grosz` (`:235`) remain unchecked `i64`; `amount()` accepts up to `i64::MAX` 1/10000-zł units (≈9.2e16 grosz) per item, and JSON array length is unbounded, so a crafted FFI request (≈200 max-size deductions, or a max-size in-netto extra) still overflows in debug (panic) / wraps in release — the same class of defect CC-8 claimed to close ("returns error instead of silently paying a wrong amount"). Not reachable from the app (UI caps amounts), so non-blocking.

Suggested fix: accumulate `netto`/`do_wyplaty` in `i128` and `i64::try_from(...)` once, like `brutto_sum`.

## Per-T-id verdicts (all 30 T-ids in `triage.md`)

| T-id | Verdict | Key evidence (changed lines / tests) |
|---|---|---|
| T-1 | fixed-correctly | `MonthRequest.kt:86,105-126,143` (`byDay` month-level, backwards break spill, `own`→`rate`); `MonthRequestTest.kt` 3 tests would all fail pre-fix. S3 note RD-3. |
| T-2 | fixed-correctly | `Settings.kt:30` `withNightPercent`, `:110-111` night field binds `nightPercent`, `:122-128` helper moved to Overtime card; `SettingsMappingTest` pins the pure mapping (see test-quality note). |
| T-3 | fixed-correctly | `PlanMath.kt:64` `plan-$date`, `:77-83` `supersededPlanned`; `Calendar.kt:189-190`; `AppNav.kt:205`; `PlanMathTest` new `overwrite replaces legacy seeded planned rows`. |
| T-4 | fixed-correctly | `AuthClient.kt:34,41,97-109` no bare-code fallback; `AccountScreen.kt:146,170`; `AuthClientTest.verifyAndResetConfirmSendEmailPrefixedToken`. |
| T-5 | fixed-correctly | `AuthClient.kt:79-84,123-132,182-225` epoch/storeGate/save-before-publish; 4 new tests incl. latch races and save-failure. S3 residual RD-2. |
| T-6 | fixed-correctly | `SyncEngine.kt:49,74-81`; `Repo.kt:58-62,80-94` Boolean returns; `Repository.kt:24,27`; `SyncEngineTest` 3 new tests (cursor kept, same page refetched, off-thread). |
| T-7 | fixed-correctly | `Repo.kt:109-137` quarantine + `AdditionsBook.kt`; `MainActivity.kt:52,64` collects flow; `AdditionsStoreTest.corruptAdditionsFileIsQuarantined`, `AdditionsBookTest.saveEmitsNewDocs`. S3 note RD-4. |
| T-8 | fixed-correctly | `PayslipParser.kt:182-184,193-194`; `PayslipParserTest.next line fallback does not steal another field`. |
| T-9 | fixed-correctly | `PayslipStateCodec.kt` (all branches, never throws); `AppNav.kt:109-114` stateSaver; 4 codec tests. |
| T-10 | fixed-correctly | `DayClock.kt`; `MainActivity.kt:53-64` ON_RESUME refresh, `month = YearMonth.from(today)`; `AppNav.kt:201`, `Calendar.kt:50`; `DayClockTest`. S3 side effect RD-6. |
| T-11 | fixed-correctly | `AppNav.kt:73-84` `backTarget`/`showsTabs`, `:153-154` BackHandler, `:228` tabs; `NavPolicyTest` 2 tests (pure mapping). |
| T-12 | fixed-correctly | `AddShift.kt:140-148` switch bound to `planned`, `:168` already saved; no JVM test (triage-approved; emulator E8 pending). `add_planned` present in all 4 locales. |
| T-13 | fixed-correctly | `ScreenKit.kt:258-267` `syncedFieldText`, `:282-290` `LaunchedEffect(initial)`; canonical parsers wired at `:318,332,346,360`; `FieldSyncTest` 4 tests (pure). |
| T-14 | fixed-correctly | `core/tests/fixture.rs::night_base_rate_uses_the_own_rate` (`rate`→50.40/302.40, `minimum`→43.69/295.69, `own`→50.40); `rules.rs:61`; 40 core tests reported passing (Docker + GNU host); rebuilt `.so` hashes verified on disk. Scope note below. |
| T-15 | fixed-correctly | `server/src/sync/handlers.rs:283-284` WHERE tie rule; `tests/sync.rs::unchanged_repush_of_live_shift_is_applied` (old code → `conflicts:["x"]`, test fails). |
| T-16 | fixed-correctly | `server/src/auth/handlers.rs:324-351` revoked-branch before expiry, family revoke; `tests/auth.rs::expired_rotated_refresh_revokes_family`. |
| T-17 | fixed-correctly | `auth/handlers.rs:139-171` reissue for unverified (same 202), `:488` reset_confirm sets `email_verified_at`; 2 new tests; verified account gets no code. |
| T-18 | fixed-correctly | `config.rs:41-57` + 6 unit tests; `main.rs:16-20` exit 1; compose `${JWT_SECRET:?JWT_SECRET is required}`; README `GW_DEV_MODE=1`. |
| T-19 | fixed-correctly | `auth/handlers.rs:206-224` hash compare before idempotent 204, attempts only while unused/under cap; `verify_is_idempotent_only_for_the_same_code`. |
| T-20 | fixed-correctly | `sync/handlers.rs:251-267` live-user check used by push/pull; `auth/handlers.rs:684-695` `for update` + live check; tests `deleted_user_token_is_rejected` and extended delete-replay (401, 1 erasure row). |
| T-21 | fixed-correctly | `sync/handlers.rs:21,114-116`; `error.rs:21,37,53,69`; `more_than_500_additions_is_rejected`. |
| T-22 | fixed-correctly | `server/README.md`: host, `sqlx 0.8`, `GW_DEV_MODE=1`, root base path, counts 33; triage grep rc=0. |
| T-23 | fixed-correctly | `docs/engine.md`, `docs/contracts.md`; T-23 grep chain rc=0; formulas match `payroll.rs:147-168`. S3 doc drift RD-5. |
| T-24 | **partial (blocking)** | In-scope `docs/HANDOFF-auth.md` updated (grep rc=0); `docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md` untouched → 6 triage greps fail. RD-1. |
| T-25 | fixed-correctly | `README.md`, `README.pl.md`, `README.uk.md`, `docs/ROADMAP.md`; T-25 grep chain rc=0; PL/UK translations present and parallel. |
| T-26 | fixed-correctly | `docs/BUILD.md`; T-26 grep chain rc=0. |
| T-27 | fixed-correctly | `scripts/build_all.sh:7-11,30-47`; `scripts/test_build_all.sh` (5 checks, stubs cargo/gradlew, temp root); `bash -n` rc=0; reported 5/5 PASS. |
| T-28 | fixed-correctly | `scripts/release.sh:6-28`; `scripts/test_release.sh` (5 checks, temp git repo + stub gh); `bash -n` rc=0; reported 5/5 PASS. No tag/push created. |
| T-29 | fixed-correctly (static review) | `app/build.gradle:45-62,72-83`: per-buildType `AUTH_BASE_URL`, task-graph gate rejects blank/non-http(s) for any release-containing graph; complicates nothing for debug/test graphs. Gradle dry-runs not executed here — verify node owns them. |
| T-30 | fixed-correctly | `PROGRESS.md` frontmatter; T-30 grep rc=0; log body append-only. |

No T-id is `not-addressed` or `not-a-bug-ok`; the only non-fixed item is T-24 (partial).

## Test quality

- **Would fail without the fix (reasoned from the code, not re-run):** `server/tests/*` new tests (each asserts the new status/body/row count), `core/src/{money,schedule,rules}.rs` new unit tests + 7 new `fixture.rs` integration tests (fix-core reports 12 pass / 7 fail against HEAD), `AuthClientTest` 5 new tests, `SyncEngineTest` 3 new tests, `MonthRequestTest` 3, `AdditionsStoreTest` quarantine, `AdditionsBookTest`, `PayslipStateCodecTest` 4, `PayslipParserTest` new, `PlanMathTest` new, `DayClockTest`, and both shell harnesses (the old scripts had no checks at all). Counts cross-checked against sources: app 68 `@Test`, core 21 unit + 19 integration = 40, server 23 integration + 10 unit = 33.
- **Pure-seam tests only (matches triage, but does not pin Compose wiring):** `SettingsMappingTest`, `FieldSyncTest`, `NavPolicyTest`, `DayClockTest` call the extracted pure functions; they would not fail if `Settings.kt`, `ScreenKit.kt`'s `ValidatedInput`, or `AppNav.kt`'s `BackHandler`/`BottomTabs` call sites regressed. Triage prescribed exactly these seams (no Compose/Robolectric dependency may be added); the call-site wiring is guarded only by the emulator checks E3/E7/E8/E9/E10, which were still pending at review time. No new Gradle dependency was added.
- **T-12** has no JVM test by design (triage); regression is emulator E8.

## Scope deviations / notes

- **fix-core implemented triage-deferred items:** CC-2, CC-3, CC-6, CC-7, CC-8, CC-9 and the Rust half of CC-1 were `DEFER` in `triage.md` §5 because the host cross-build was believed blocked; fix-core found a working GNU host toolchain and shipped them, including rebuilt `libgodziny_core.so` for both ABIs. This is a deliberate deviation from the plan beyond T-14. It is low-risk for the app (every new rejection is for inputs Kotlin cannot send: negative amounts/percents >100, `dow` outside 1..7, negative `breakMin`, i64 overflow), the FFI contract is unchanged, and 40 core tests pass. Artifacts verified here: hashes `70bcccfb…` (arm64) / `aed359a1…` (x86_64) match the fix-core report, both `.so` are git-ignored (`.gitignore:9`), contain `overtimeDayPercent`, `bad dow`, `amount out of range`, and the debug APK built 19:21 (`app-debug.apk`, after the 19:11 `.so` copy) packages rebuilt core (new strings present in both ABIs' packaged `.so`). Residual: RD-7.
- **No locale/string resources changed** (`app/src/main/res/**`, manifest untouched); the 4 reused keys (`add_planned`, `set_night_percent`, `set_ot_night`, `set_ot_helper`) exist in `values`, `values-en`, `values-uk`, `values-ru` with matching translations. No new user-visible English/Polish-only strings were introduced.
- **No leftover debug code:** `git diff --check` clean; the only added `println`/`eprintln` is `main.rs:18` `eprintln!("refusing to start: {e}")` (intended startup refusal). No TODO/FIXME added. `HANDOFF-miniapp-to-apk.md` was annotated on disk but is untracked/git-ignored (`.gitignore:18`), so it is not part of the change set.
- **Emulator smoke:** in progress while this review ran (`docs/screenshots/smoke-2026-12-29-*.png` being rewritten 00:00–00:02); `docs/audit-2026-12-29/emulator-smoke.md` absent. The 19:21 debug APK contains the rebuilt core, so E4/E5/E6 expectations from fix-core apply.

## Evidence run by this review (read-only)

- `git status --porcelain`, `git diff` (all files), full-file reads; `git diff --check` → 0.
- Triage verify greps: T-23 rc=0, T-25 rc=0, T-26 rc=0, T-30 rc=0, T-22/T-18 rc=0; **T-24 rc=1** (6 failing sub-greps listed in RD-1).
- `bash -n scripts/build_all.sh scripts/release.sh scripts/test_build_all.sh scripts/test_release.sh` → rc=0.
- `sha256sum app/src/main/jniLibs/{arm64-v8a,x86_64}/libgodziny_core.so` → `70bcccfbe092c83db71be03d24c111aaaa3285d51e42af802c70ce0f481603ff`, `aed359a1dc2ae05288196a1b2a69dbea411f06d685bc57c276761176aa7c691e`; packaged `.so` in `app-debug.apk` contain `bad dow` / `amount out of range` / `overtimeDayPercent`.
- Test counts from source: app 68, core 40, server 33 (consistent with the fix reports). No Gradle/cargo/docker/emulator execution by this node.

## Merge verdict

**NEEDS-FIX** — one blocking, doc-only item: **RD-1 / T-24 remainder** (`docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md`). Every code T-id (T-1..T-22 except the T-24 doc part, T-23, T-25..T-30) is **fixed-correctly** and covered by regression tests; RD-2..RD-7 are S3 non-blocking follow-ups. Once the three contract docs are updated and the T-24 grep chain exits 0, the change set is mergeable subject to the verify node's Gradle dry-runs (T-29), the full test suites, and the emulator smoke (E1–E9, E11) on the rebuilt APK.
