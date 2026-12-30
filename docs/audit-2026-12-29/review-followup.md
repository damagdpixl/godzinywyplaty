# Follow-up review — SV-2 + S3 fixes (2026-12-30)

- Reviewer: `gw-followup-1230/review` (read-only; no source edits, no commits, no Gradle/cargo/Docker/emulator runs).
- Repo: `D:/Ai/projects/godzinywyplaty`, base `0b71c03` (`fix(audit-2026-12-29): 30 triaged bugs fixed across app/core/server/build-docs; verified`), working tree + untracked files reviewed.
- Inputs: `git diff 0b71c03` (19 modified files, +743/−37), untracked `docs/audit-2026-12-29/fix-{sv2,s3-app,s3-core}.md`; `docs/audit-2026-12-29/{review-deep,review-wide,server}.md`; every changed Kotlin/Rust file and its callers read in full.
- Snapshot note: while this review ran, the parallel release part added `app/build.gradle` (`versionCode 7→8`, `versionName "1.3.1"→"1.3.2"`, lines 15-16), `docs/RELEASE-1.3.2.md` and `dist/godzinywyplaty-1.3.2.apk`. Those are not part of the fix diff and are not judged here.

Severity: **S1** release blocker, **S2** must fix before merge, **S3** non-blocking — except where an S3 item is cited against the run criterion `s3-fixed` (every listed S3 finding fixed with a regression test or recorded with evidence as not-a-bug).

## 1. Findings

### RF-1 — S3 (criterion-cited blocker: `s3-fixed`) — RW-9 is not addressed in this diff; still open

Changed line (`docs/audit-2026-12-29/fix-s3-app.md:38`, new untracked report):

> `the fix. Findings owned by other parts (RD-1/RD-5/RD-7, RW-1..RW-4, RW-9, RW-10, Rust/server/core halves) were not touched.`

Evidence:

- `git ls-files -s gradlew` → `100644 1aa94a4269074199e6ed2c37e8db3e0826030965 0 gradlew` (mode still not executable).
- `scripts/build_all.sh:8` is unchanged from `0b71c03`: `if [ ! -x "$GRADLE" ]; then GRADLE=gradle; fi`; `git diff 0b71c03 --stat -- scripts gradlew` is empty.

Why: on a fresh Linux/macOS clone `$ROOT/gradlew` is not executable, so `build_all.sh` silently switches to a system `gradle` (possibly absent or wrong version) instead of using the committed wrapper; the failure only surfaces after the cargo builds. The follow-up neither fixes RW-9 nor records it as not-a-bug — it only defers it. If another part of this run lands RW-9 (or records it not-a-bug with evidence), this finding clears.

Suggested fix: `git update-index --chmod=+x gradlew` in the commit that ships it, and make `scripts/build_all.sh:8` fail fast with a message (`ERROR: $GRADLE is not executable — chmod +x gradlew or set GRADLE=…`) instead of silently substituting `gradle`.

### RF-2 — S3 — RW-6: `AuthSession` now starts `SignedOut`; a signed-in user can see the signed-out / pending Account UI for a frame

Changed lines (`app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:69`, `:91-94`):

```kotlin
private val _state = MutableStateFlow<AuthState>(AuthState.SignedOut)
...
CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
    ...
    if (epoch == 0L && saved != null) _state.value = AuthState.SignedIn(saved.email)
```

Why: `AccountScreen.kt:79-82` creates the shared session and collects `client.state()`; `AccountScreen.kt:230-232` does `val signed = auth as? AuthState.SignedIn` / `val pending = pendingEmail.takeIf { signed == null }`. On process start the first composition now renders the signed-out form, and a restored `pendingEmail` renders `PendingVerification` — the intent stated at `AccountScreen.kt:231` ("a restored pending flag must never hide an active session") is violated until the Keystore load publishes `SignedIn` (pre-fix the constructor had the state on the first frame). One Keystore read (ms), no data loss. The `init` also creates an unstructured scope that is never cancelled (one-shot coroutine; negligible).

Suggested fix: add `AuthState.Loading` (or `loaded: StateFlow<Boolean>` set when the init load settles on any outcome) and have `AccountScreen` render a neutral state (no pending card, no login form) until then; keep the IO load.

### RF-3 — S3 — RW-7: `commit()` makes the UI settings save a synchronous disk write on the main thread

Changed line (`app/src/main/java/pl/godzinywyplaty/data/SettingsStore.kt:34-35`, with `Repo.kt:72`):

```kotlin
fun save(s: Settings): Boolean =
    prefs.edit().putString(KEY, s.toJson().toString()).putLong(STAMP, s.updatedAt).commit()
```

Why: `MainActivity.kt:82-84` calls `repo.saveSettings(s)` from the Compose `onSaveSettings` callback on Main; pre-fix `apply()` was async. `commit()` is a StrictMode disk write and blocks the UI thread on the prefs fsync (small, once per settings change) while `Repo.lock` is held. This matches the audit's suggested fix and is needed for the Boolean gate — the sync path (`SyncEngine`, `Dispatchers.IO`) is fine — so non-blocking.

Suggested fix (optional): in `MainActivity` call `repo.saveSettings(s)` inside a coroutine on `Dispatchers.IO` (or make `SettingsStore.save` `suspend` + `withContext(Dispatchers.IO)`, like `TokenStore`), keeping the return value for `SyncEngine`.

### RF-4 — S3 — test-seam notes (non-blocking)

Changed lines / tests:

- `app/.../ui/screens/NavPolicyTest.kt:34` exercises only the pure `syncCalendarMonth` (`AppNav.kt:91`); the wiring (`AppNav.kt:115` `var lastMonth by rememberSaveable { mutableStateOf(month.toString()) }`, `:119-121` `LaunchedEffect(month)`) has no JVM test. Consistent with the repo's no-Robolectric rule; the rotation/process-restore behaviour should be on the emulator check list.
- `app/.../auth/AuthClientTest.kt:288` `withTimeoutOrNull(500) { auth.state().first { it == AuthState.SignedOut } }` is a sequencing device, not an assertion: pre-fix detection depends on `resetConfirm` reaching the old `wipe()` state mutation within 500 ms (it did in the reported run; the fixed path is deterministic either way).
- `server/tests/sync.rs:594,649` use `timeout(Duration::from_millis(750), …)` as the "blocked" detector: post-fix they cannot false-fail (the handler blocks until commit), pre-fix they only false-pass if a handler call takes >750 ms.
- `Repo.saveSettings`'s `synchronized(lock)` and `SettingsStore.save`'s `commit()` have no direct JVM test (needs Android `Context`; acknowledged in `fix-s3-app.md:45-47`); the Boolean gate is covered through `FakeRepo` (`SyncEngineTest.kt:89`) + `failedSettingsWriteKeepsCursor`.

Suggested fix: none required; optionally note the rotation and pending-restore checks in the emulator smoke list.

## 2. Per-item verdict table

| item | verdict | changed lines (quoted) | test — would it fail without the fix? |
|---|---|---|---|
| SV-2 | fixed-correctly | `server/src/sync/handlers.rs:131` `lock_sync_user(&mut tx, user).await?;` in `push` before any upsert; `:195` `sqlx::query("set transaction isolation level repeatable read, read only")`; `:198` same lock in `pull`; `:229` `tx.commit().await?;`; `:255` `sqlx::query("select pg_advisory_xact_lock(hashtext($1))")` | `server/tests/sync.rs:559` (pre-fix push b commits → `:594` timeout assert fails), `:620` (pre-fix pull returns → `:649` timeout assert fails), `:686` (reported 15/60 ids missed pre-fix), `:501` baseline. Reasoned correct: `nextval` runs only in these upserts (`:309,:321,:331`); per-user lock makes seq allocation order == commit order; `pull` reads shifts/settings/additions and folds `next` from one RR snapshot, so committed rows form a prefix; a pull whose snapshot predates the commit it waited for returns the old cursor, never a skip (`fix-sv2.md:32`). Wire unchanged. |
| RD-2 | fixed-correctly | `AuthClient.kt:236` `storeGate.withLock {`, `:237` `val stale = synchronized(stateLock) {`, `:248` `if (!stale) withContext(Dispatchers.IO) { tokens.clear() }`; `:200` `wipe(started)`; `:211` `if (res.code == 401) { wipe(started); return false }` | `AuthClientTest.kt:251`. Pre-fix: old wipe publishes `SignedOut` before queuing on `storeGate`; login then publishes `SignedIn`; old wipe clears the store → final `SignedIn` + null → assertions at `:293-294` fail. Lock order `storeGate → stateLock` matches `login` (`:136-145`), `refresh` (`:215-227`), init (`:92-95`) — no deadlock. |
| RD-3 | fixed-correctly (Kotlin + Rust) | `MonthRequest.kt:132` `val sorted = segs.sortedWith(compareBy({ it.getInt("startMin") }, { it.getInt("endMin") }))`; `:138` `.put("segments", JSONArray(sorted))`; `core/src/schedule.rs:52` `out.sort_unstable();` (same `(start,end)` order, before break trim and overtime walk) | `MonthRequestTest.kt:85` (pre-fix 12-07 order `[1020..1260, 360..840, 1320..1440]` → fails); `schedule.rs:262` (pre-fix shuffled `(120, 0)` vs sorted `(120, 60)`); `fixture.rs:500` (FFI: pre-fix `overtime100 "0.00"` vs `"1.00"`). |
| RD-4 | fixed-correctly | `app/.../data/AdditionsBook.kt:25` `@Synchronized`; `Repo.kt:72` `override fun saveSettings(settings: Settings): Boolean = synchronized(lock) {` (same `lock` as `deleteShift` `:66` / `upsert` `:82`) | `AdditionsBookTest.kt:45` — 8 threads; pre-fix unlocked read-modify-write loses months and collides on the fixed `.tmp` name (`ShiftStore.kt:88-96`). |
| RD-5 | already fixed at base `0b71c03` (not in follow-up diff) | `git diff 0b71c03 --stat -- docs/engine.md docs/contracts.md` empty. Current text matches code: `docs/engine.md:30-32` breakMin trimmed off the tail before worked/night/overtime; `:67-69` `nightBase` `"own"` or legacy alias `"rate"` (matches `core/src/rules.rs:61` `!matches!(self.night_base.as_str(), "own" \| "rate")`); `:125-133` validation limits + break; `docs/contracts.md:62-64,72-77` same. Base `6d573b5` still had `nightBase "rate" -> rate` (`git show 6d573b5:docs/engine.md:38`) — the edit landed in `0b71c03`. | n/a (docs; verified against code and `core/src/schedule.rs:31-63`, `rules.rs:61`). |
| RD-6 | fixed-correctly | `AppNav.kt:91` `internal fun syncCalendarMonth(`; `:115` `var lastMonth by rememberSaveable { mutableStateOf(month.toString()) }`; `:120` `val (cal, last) = syncCalendarMonth(calMonthStr, lastMonth, month.toString())` | `NavPolicyTest.kt:34`: pre-fix behaviour (`currentMonth to currentMonth`) fails the rotation case `("2026-11","2026-12","2026-12") → "2026-11"`. Pure seam only (RF-4). |
| RD-7 | fixed-correctly | `core/src/payroll.rs:229` `.checked_add(grosz)`, `:238` `.checked_sub(grosz)` with `.ok_or_else(\|\| "amount out of range".to_string())?` (same error as `:212`); other accumulators are `i128` (`:173,:176`) or bounded percentages (`:212-222`) | `fixture.rs:539`: 101 max-size extras → error; 101 max-size deductions → error; 100-item boundary values exact (`"92233720368547758.00"`, `"-92233720368547758.00"`). Pre-fix debug panic at `payroll.rs:228`/`:235`. |
| RW-5 | fixed-correctly | same change/test as RD-6 | same as RD-6. |
| RW-6 | fixed-correctly | `AuthClient.kt:69` `private val _state = MutableStateFlow<AuthState>(AuthState.SignedOut)`; `:91` `CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {`; `:92` load through `storeGate`; `:94` publish `SignedIn` only if `epoch == 0L` | `AuthClientTest.kt:298` + `TestFakes.kt` `loadThreads`: pre-fix constructor called `tokens.load()` on the caller thread → `:307` fails. RF-2 non-blocking. |
| RW-7 | fixed-correctly | `Repository.kt:30` `fun saveSettings(settings: Settings): Boolean`; `SettingsStore.kt:34-35` `commit()`; `Repo.kt:76` `if (settingsStore.save(next)) {`; `SyncEngine.kt:131` `if (!repo.saveSettings(payload.toSettings().copy(updatedAt = stamp))) return false`; `round()` throws at `:84` before `cursor.save` `:87` | `SyncEngineTest.kt:297` `failedSettingsWriteKeepsCursor`: pre-fix ignored result → sync succeeds and cursor = 9 → `:310-313` fail. RF-3 non-blocking. |
| RW-8 | fixed-correctly | `SyncEngine.kt:64` `val batches = if (local.isEmpty()) listOf(emptyList()) else local.chunked(PUSH_SHIFTS)`; `:66` `pushBody(batch, withDocs = i == 0)`; `:100` `if (!withDocs) return body`; `:149` `const val PUSH_SHIFTS = 500` == `handlers.rs:20` `MAX_SHIFTS: usize = 500` (rejects only `> 500`, `:111-113`) | `SyncEngineTest.kt:321` `pushIsChunkedAtTheServerLimit` (501 rows): pre-fix one 501-shift PUT → stub returns `400 too_many_shifts` → `getOrThrow()` fails. Multi-chunk push is non-atomic on the server but safe: a failed chunk throws before `cursor.save`; the next sync re-pushes and an unchanged row is `applied` (T-15 tie rule `handlers.rs:310-311`). |
| RW-9 | **not addressed** | `gradlew` still `100644`; `scripts/build_all.sh:8` unchanged `if [ ! -x "$GRADLE" ]; then GRADLE=gradle; fi`; deferred in `fix-s3-app.md:38` | no change, no test → RF-1. |
| RW-11 | fixed-correctly | same change/test as RD-4 (`AdditionsBook.kt:25` `@Synchronized`, `Repo.kt:72`) | same as RD-4. |

Coverage: 13 listed items — 12 satisfied (11 fixed in this diff, RD-5 already fixed in `0b71c03`), 1 open (RW-9).

## 3. Compatibility, FFI, scope, hygiene

- **1.3.1 client ↔ new server: PASS (static).** The advisory lock adds latency only. `PushRequest`/`PushResponse`/`PullResponse` fields, routes, status codes, pagination and `next` are unchanged (`server/src/sync/handlers.rs:28-102, 182-238`); `server/migrations/` untouched; `docs/sync-contract.md` untouched.
- **New client ↔ server: PASS.** Bodies with `withDocs=false` carry only `"shifts"`, accepted because `PushRequest.settings`/`additions` are `#[serde(default)]` (`handlers.rs:71-76`); every batch is ≤ 500 shifts.
- **FFI / `.so`: PASS for consistency with `fix-s3-core.md`.** `sha256sum` gives `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` (arm64, 454024 B) and `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` (x86_64, 500472 B) — exactly the "after" values in `fix-s3-core.md:40-43` (the "before" values there equal the shas `review-deep.md:164` recorded at `0b71c03`). Both are ELF64 AArch64 / X86-64, contain `overtimeDayPercent`, `overtimeNightPercent`, `amount out of range`, `bad dow`, and export `Java_pl_godzinywyplaty_NativeCalc_add`/`summary`. FFI JSON schema unchanged (`core/src/rules.rs` untouched). Caveat: not rebuilt here, and the RD-3/RD-7 edits add no new string literal, so binary↔source correspondence rests on the report's build record plus the matching sha.
- **Scope creep: none in the fix set.** Each modified file maps to an item: `AuthClient.kt` (RD-2, RW-6), `SyncEngine.kt` (RW-7, RW-8), `MonthRequest.kt` (RD-3), `AdditionsBook.kt`/`Repo.kt` (RD-4/RW-11, RW-7), `Repository.kt`/`SettingsStore.kt` (RW-7), `AppNav.kt` (RD-6/RW-5), `core/src/payroll.rs` (RD-7), `core/src/schedule.rs` (RD-3), `server/src/sync/handlers.rs` (SV-2), plus their tests and the three fix reports. `app/build.gradle`, `docs/RELEASE-1.3.2.md`, `dist/` are the parallel release part.
- **Leftover debug: none.** Added lines contain no `println|eprintln|TODO|FIXME|dbg!|Log\.|System.out` (grep: 0 hits); `git diff 0b71c03 --check` exit 0 (CRLF warnings only).
- **Test counts from source (cross-check):** app 75 `@Test` in 17 suites (AuthClientTest 11, SyncEngineTest 13, MonthRequestTest 4, AdditionsBookTest 2, NavPolicyTest 3, rest unchanged) = report; core 22 unit + 21 `fixture.rs` = 43 = report; server 10 `#[sqlx::test]` auth + 1 health + 16 sync + 10 unit = 37 = report.

## 4. Merge verdict

**NEEDS-FIX** — one criterion-cited S3 blocker: **RW-9** is not addressed in this diff and not recorded as not-a-bug (RF-1). Everything else in the reviewed diff is **APPROVE**: SV-2, RD-2, RD-3, RD-4, RD-6, RD-7, RW-5, RW-6, RW-7, RW-8, RW-11 are fixed correctly with regression tests that would fail on the pre-fix code; RD-5 was already fixed in base `0b71c03`; no regressions, no wire/FFI breaks, no scope creep, no debug leftovers. If a parallel docs/build part lands RW-9 (or it is recorded not-a-bug with evidence), the fix set is APPROVE. RF-2, RF-3 and RF-4 are non-blocking S3 observations.

## 5. Not checked here

- Android / Rust core / Rust server suites were not re-executed by this node (read-only review); results are quoted from `fix-sv2.md`, `fix-s3-app.md`, `fix-s3-core.md` and test counts were cross-checked from source.
- `release-built` (signed v1.3.2 APK + `SHA256SUMS`): owned by the release node; only observed that `app/build.gradle:15-16` reads `versionCode 8` / `versionName "1.3.2"` and `dist/godzinywyplaty-1.3.2.apk` appeared while this review ran.
- Emulator smoke and a rebuild-from-source of the `.so` were not performed.
