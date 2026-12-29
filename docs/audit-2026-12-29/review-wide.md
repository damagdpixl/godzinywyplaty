# Wide review — neighbours, contracts, compatibility (2026-12-29)

- **Repo:** `D:/Ai/projects/godzinywyplaty`, base HEAD `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f` (`master`) + uncommitted change set from `fix-app`, `fix-core`, `fix-server`, `fix-build-docs`.
- **Method:** read-only. `git status --porcelain` + `git diff` for the change list; then every changed file and its neighbours/contracts read in full (triage, the four fix handoffs, all five contract/engine docs, three READMEs, `server/README.md`, `docs/ROADMAP.md`, `docs/HANDOFF-auth.md`, `docs/plan-auth.md`, `docs/BUILD.md`, `PROGRESS.md`; all changed Kotlin/Rust/SQL/script/build files; ELF headers + string tables of both packaged `.so`). No source edits, no commits, no Gradle/cargo/Docker/emulator runs (per brief). Test results quoted below come from the fix handoffs and were not re-executed by this node.
- **Severity:** S1 = wrong money / data loss / security on a common path; S2 = functional defect, or a contract/doc that misleads or breaks a documented flow; S3 = minor, pre-existing, hardening or stale-doc drift.

## 1. Change-set inventory

| kind | count | notes |
|---|---:|---|
| modified tracked files | 46 | app 21, core 5, server 9 (`src` 5 + `tests` 2 + `README.md` + `deploy/docker-compose.homelab.yml`), docs 8 (`README*.md` ×3 + `docs/{BUILD,HANDOFF-auth,ROADMAP,contracts,engine}.md`), scripts 2, `PROGRESS.md` 1 |
| untracked new files | 49 entries | 3 new main Kotlin (`DayClock.kt`, `data/AdditionsBook.kt`, `payslip/PayslipStateCodec.kt`), 7 new test Kotlin, `docs/audit-2026-12-29/` (6 audit reports + 4 fix reports + `triage.md`), `scripts/test_build_all.sh`, `scripts/test_release.sh`, 36 `docs/screenshots/smoke-2026-12-29-*.png` |
| deleted files | 0 | no test file from the baseline was removed |
| staged / committed | none | index untouched, as required by the shared-worktree rule |

Note: the 36 `docs/screenshots/smoke-2026-12-29-*.png` files are not listed in any of the four fix handoffs (an emulator smoke pass produced them in parallel). They are untracked, not git-ignored, and include `...-dbg-after-anr.png` — the parent must decide whether to commit or discard them (not a code defect).

## 2. Findings

### RW-1 — S2 — T-24 contract-doc update is only half done: `auth-contract.md`, `sync-contract.md`, `plan-auth.md` still describe the old wire

- **Where / what:**
  - `docs/auth-contract.md:72-74`: `### Sync (phase 4, not v1)` / ``GET /sync?since=<iso>`` → `{"server_time": "...", "shifts": [<Shift>…]}`; / ``PUT /sync {"shifts": [<Shift>…]}`` → `{"applied": n, "conflicts": n}`. The shipped server is `GET /sync?since=<server_seq i64>` returning `{shifts, settings, additions, next, serverTime}` and a push returning id arrays (`server/src/sync/handlers.rs:88-102, 179-225, 269-314`; `docs/sync-contract.md:8-49`). The file's own header says "Wire format … changing it means changing both sides in the same commit" (`docs/auth-contract.md:3-4`).
  - `docs/auth-contract.md:26-30`: `{"token": "opaque"}` → `204`. Idempotent. The server requires `<email>:<6 digits>` (`server/src/auth/handlers.rs:641-647`, `parse_code_token`) and after T-19 returns `401 token_invalid` for a wrong code even on an already-verified row (`server/src/auth/handlers.rs:204-215`).
  - `docs/auth-contract.md:48`: "Reuse of an already-rotated token → `401 token_invalid` **and** the whole token family is revoked." — omits the 60 s grace that T-16 kept (`server/src/auth/handlers.rs:324-342`, `server/src/auth/tokens.rs:15` `REFRESH_GRACE_SECS = 60`), so a reader cannot tell when reuse returns 200 vs 401.
  - `docs/sync-contract.md:29-37` Push rules list only `invalid_timestamp`; neither `400 too_many_shifts` nor `400 too_many_additions` (`server/src/error.rs:52-53`, `server/src/sync/handlers.rs:111-116`) is documented.
  - `docs/plan-auth.md:21` ("reset … sends a bare code"), `:23` ("settings and month additions | not done"), `:26` ("base URL is the emulator dev host `http://10.0.2.2:8081/api/v1`") are all contradicted by the fixed client (`app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:97-109`, `auth/SyncEngine.kt:92-115`, `app/build.gradle:49`).
- **Why:** triage `T-24` (FIX, P1) names these three files; `fix-build-docs` wrote only the in-scope half (`docs/HANDOFF-auth.md`) and recorded the rest as blocked by SCOPE. Triage's own T-24 verify chain fails on 5 of its 7 greps (`sync-contract.md`/`60 s`/`! since=<iso>` in auth-contract, `too_many_shifts`/`too_many_additions` in sync-contract). A client or reviewer written against `auth-contract.md` would send the wrong sync shape and the wrong verify token.
- **Fix:** apply the exact edits listed for T-24 in `triage.md:399-404` plus the verify/token sentence (replace the §Sync block with a pointer to `docs/sync-contract.md`; add the 60 s grace sentence; state the verify/reset token is `<email>:<6 digits>` and verify is idempotent only for the same code; add `too_many_shifts`/`too_many_additions` to `sync-contract.md`; update `plan-auth.md` rows 21/23/26, and note reset-confirm now marks the e-mail verified).

### RW-2 — S2 — README quickstart `cargo run` no longer starts after T-18 (`JWT_SECRET` refusal)

- **Where:** `README.md:80-88` ("Five commands:" … `cargo run` at `README.md:86`), `README.pl.md:86`, `README.uk.md:85`. Behaviour: `server/src/main.rs:16-20` (`if let Err(e) = gw_server::config::check_jwt_secret(&cfg.jwt_secret, dev) { … exit(1) }`) with `dev` only true for `GW_DEV_MODE=1`, and `server/src/config.rs:45-48` rejecting the default secret `"dev-only-insecure-secret-change-me"`. `docker compose up -d` starts only `db` + `mailpit` (`server/docker-compose.yml`), so the host shell has no `JWT_SECRET`; there is no `server/.env`.
- **Why:** T-18 changed runtime behaviour; `server/README.md:23,29-31` was updated to `GW_DEV_MODE=1 cargo run` but the three root READMEs were not. Copy-pasting the documented five commands now prints `refusing to start: JWT_SECRET must not be the development default` and exits 1. This is the first command a new contributor runs.
- **Fix:** change the `cargo run` line in `README.md`, `README.pl.md`, `README.uk.md` to `GW_DEV_MODE=1 cargo run` (matching `server/README.md:23`), or note "set `JWT_SECRET` (≥32 chars) or `GW_DEV_MODE=1`".

### RW-3 — S3 — `docs/engine.md` / `docs/contracts.md` drift from the rebuilt core (`own` alias, break trimming, new rejections)

- **Where:**
  - `docs/engine.md:64-65`: "`nightRate` is `rate` only when the wire field `nightBase` is exactly `"rate"` … and `minRate` for anything else" and `docs/contracts.md:62-64`: "the engine uses the own `rate` only when the value is exactly `"rate"`". The rebuilt core accepts both: `core/src/rules.rs:61` `use_night_min_rate: !matches!(self.night_base.as_str(), "own" | "rate")`.
  - `docs/engine.md:31`: `night = Σ overlap(segment, [nightFrom,1440) ∪ [0,nightTo))` and `:33-41` (overtime tail) are computed on raw segments; `docs/engine.md:121-123` says "Kotlin trims the last segment when the break is unpaid … A day may carry an optional `breakMin` … subtracted once from that day". The rebuilt core trims `breakMin` off the **tail of the last segment, spilling backwards**, and computes worked/night/overtime from that normalised view (`core/src/schedule.rs:27-60`, `worked()`, `night()`, `overtime()`); `docs/engine.md:30`'s `Σsegment − breakMin` holds for worked but not for night/overtime when the tail is in the night window or the day is over 8 h.
  - New request rejections are not recorded in `docs/contracts.md:60-74`: `dow` must be 1..=7 and `breakMin ≥ 0` (`core/src/schedule.rs:32-37`), money fields/amounts must be non-negative and percents 0..=100 (`core/src/rules.rs:77-95`, `core/src/payroll.rs:282-288`).
- **Why:** fix-core implemented the deferred CC-2/3/6/7/8/9 fixes and rebuilt the `.so`; triage §5 ("no `.so` rebuild required") and the T-23 docs describe the previous code. `fix-core.md` itself flags `engine.md:64` and `engine.md:30-31` as doc drift.
- **Fix:** say `"rate"` or `"own"` in `engine.md:64-65` and `contracts.md:62-64`; state in `engine.md:31`/`:121-123` that a day's `breakMin` is trimmed from the tail (spilling backwards) before night/overtime; add the validation limits to `contracts.md` rules.

### RW-4 — S3 — (pre-existing) all three READMEs advertise PPK, which the engine never deducts

- **Where:** `README.md:28-29` ("PIT — including the under-26 relief, PPK and deductions such as MultiSport"), `README.pl.md:27-28` ("PIT — także ulga dla osób do 26 lat, PPK …"), `README.uk.md:27-28` ("PIT — зокрема пільга до 26 років, PPK і …"). Code: `core/src/payroll.rs:259` `ppk: "0.00".to_string(), // PPK is not deducted in v1`; `docs/engine.md:137` "No PPK: neither the employee part (2 %) nor the employer part (1.5 %) is computed or deducted."
- **Why:** the T-25 edit rewrote these bullets (overtime wording) and kept the PPK claim. Not a confirmed triage finding, but it is a README-vs-code mismatch in lines the change set touched.
- **Fix:** drop "PPK" from the three bullets or change to "PPK (shown as 0.00 — not deducted in v1)".

### RW-5 — S3 — `LaunchedEffect(month)` resets a browsed/restored Calendar month on rotation or process restore

- **Where:** `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt:102` `var calMonthStr by rememberSaveable { mutableStateOf(month.toString()) }` and `:105` `LaunchedEffect(month) { calMonthStr = month.toString() }`.
- **Why:** new in T-10. `LaunchedEffect(month)` re-runs on every new composition with the same key — including activity recreation on rotation, where `rememberSaveable` restores `calMonthStr` and the effect immediately overwrites it with today's month. A user looking at another month in Calendar loses that view on rotate (also after process death restore). The rollover intent only needs to fire when `month` actually changed.
- **Fix:** remember the last seen month (`var lastMonth by rememberSaveable { mutableStateOf(month.toString()) }`) and in the effect only assign when `month.toString() != lastMonth`, then update `lastMonth`; or compare `calMonthStr` against the previous `month` value.

### RW-6 — S3 — token I/O still runs on the Main thread at first `AuthSession` construction (residual AC-12)

- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:65-67` `private val _state = MutableStateFlow<AuthState>(tokens.load()?.let { … })`; constructed from composition: `ui/screens/account/AccountScreen.kt:79` `val client = remember { AuthClient(context) }`; `TokenStore.load()` does the AndroidKeyStore decryption and on failure `clear()` + `commit()` (`auth/TokenStore.kt:41-43,55-57`).
- **Why:** T-5/AC-12 moved `load/save/clear` off the caller thread in `refresh`/`login`/`logout`/`wipe` (`AuthClient.kt:123-125,153,185,202-206,224`) but the constructor's initial load is still synchronous on whichever thread first touches `AuthClient(context)` — the Compose main thread when Account is opened. One Keystore decrypt + possible fsync on Main (StrictMode disk-read violation), not an ANR in practice, but the same bug class the audit asked to remove.
- **Fix:** load lazily/off-main (e.g. start in `SignedOut`/`Loading` and refresh state from `Dispatchers.IO` in an init coroutine, or keep the shared session initialised in `Repo`/`Application` on IO).

### RW-7 — S3 — same bug class unfixed in the neighbour: settings pull has no disk-write failure gate, cursor still advances

- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:119-125` `pullDocs` calls `repo.saveSettings(payload.toSettings().copy(updatedAt = stamp))` and ignores any result; `data/Repo.kt:72-78` `saveSettings` returns `Unit`; `data/SettingsStore.kt:33-35` `save` uses `prefs.edit()…apply()` (async, no boolean); `SyncEngine.kt:81` `cursor.save(since)` then commits.
- **Why:** AC-11/T-6 fixed the "cursor advances after a failed local write" bug for shifts and additions only (`Repository.kt:24-27` Booleans). A failed settings persist (disk full / process kill before `apply()` flushes) leaves the server document older than the advanced cursor, so the pulled settings are never re-fetched; `_settings.value` shows the new value in memory until restart, then the old one returns.
- **Fix:** make `Repository.saveSettings` return Boolean (use `commit()` in `SettingsStore.save`), have `pullDocs` return `false` like `saveAdditions`, and run it before `cursor.save`.

### RW-8 — S3 — (pre-existing, latent) sync push is unbounded while the server caps the request at 500 shifts

- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:57` `val local = repo.allShifts()` (includes tombstones) and `:92-93` `pushBody` puts every row into one `PUT /sync`; `server/src/sync/handlers.rs:111-113` `if req.shifts.len() > MAX_SHIFTS { return Err(ApiError::TooManyShifts) }` (pre-existing), and T-21 added the analogous `:114-116` additions cap.
- **Why:** not introduced here and not an audit id, but the new additions cap highlights the same client-side gap: an install with >500 shift rows (a year of two shifts/day, or tombstones accumulating) gets `400 too_many_shifts`, `AuthClient.call` throws, and sync fails permanently with no batching or dirty-only filter. The additions side is practically unreachable (one document per month).
- **Fix:** push only dirty rows and/or chunk `shifts` at ≤500 per request in `SyncEngine.round()`.

### RW-9 — S3 — `gradlew` is tracked as `100644`; `build_all.sh` silently falls back to `gradle` on a non-Windows checkout

- **Where:** `git ls-files -s gradlew` → `100644 1aa94a42… 0 gradlew`; `scripts/build_all.sh:7-8` `GRADLE="${GRADLE:-$ROOT/gradlew}"; if [ ! -x "$GRADLE" ]; then GRADLE=gradle; fi`; `docs/BUILD.md:40,74` promise "uses the committed wrapper (`./gradlew`) by default".
- **Why:** the executable bit is pre-existing, but on a fresh Linux/macOS clone `$ROOT/gradlew` is not executable, so the new script quietly switches to a system `gradle` (possibly absent, wrong version) instead of using the committed wrapper; the failure would surface only after the cargo builds finish.
- **Fix:** set the mode in git (`git update-index --chmod=+x gradlew`, owner commit) and/or make the fallback explicit/fail-fast with a message instead of silent substitution.

### RW-10 — S3 — (pre-existing) `docs/HANDOFF-auth.md` §3 still shows the blueprint sync wire (`since=<iso>`, `applied: n`)

- **Where:** `docs/HANDOFF-auth.md:95-96` `| GET | /sync?since=<iso> | …` and `| PUT | /sync | {shifts:[…]} → merge by (user_id, id, updated_at) |`, plus `:78` `updated_at timestamptz`; the real, correct mapping is in §9 at `:167-168`.
- **Why:** T-24's X-3 fixed §9/known-gaps only. §3 is labelled as the original design sheet, but the stale rows sit in an unmarked "Endpoints" table and a reader can land there first (the file header even calls §9 the map). Not a blocker.
- **Fix:** add a one-line banner on §3–§8 ("original design record — shipped wire is §9 and `docs/sync-contract.md`") or change the two rows to the real shape.

### RW-11 — S3 — new `AdditionsBook.save` is an unlocked read-modify-write shared between the IO (sync) and Main (UI) threads

- **Where:** `app/src/main/java/pl/godzinywyplaty/data/AdditionsBook.kt:24-34` (reads `_docs.value`, builds `next`, `writeAdditions`, then `_docs.value = next`); callers: `SyncEngine.kt:49` (`withContext(Dispatchers.IO)` → `pullDocs` → `saveAdditions` at `:134`) and the UI thread (`Repo.saveAdditions`, `Repo.kt:47-48`). Contrast `Repo.upsert` which is `synchronized(lock)` (`Repo.kt:80`).
- **Why:** T-7 moved the map into a `StateFlow` (improvement: no in-place mutation) but kept the same unsynchronised pattern the old `Repo.additionsByMonth` had. Two concurrent saves of different months can lose one update in memory and on disk (last `_docs.value = next` wins). Low probability, same bug class as the original.
- **Fix:** mark `AdditionsBook.save` `@Synchronized` (or guard with a `Mutex`/lock like `Repo`).

## 3. Compatibility checklist (explicit PASS/FAIL)

| # | item | result | evidence |
|---|---|---|---|
| 1 | `git status --porcelain` + `git diff` change list captured and accounted for | **PASS** | 46 modified tracked + 49 untracked entries; 0 deletions; nothing staged (§1) |
| 2 | Server routes / base path vs shipped 1.3.1 Android client | **PASS** | routes at root unchanged (`server/src/auth/mod.rs:16-27`, `server/src/sync/mod.rs:10`, `server/src/lib.rs:14-21`); client builds `base + path` (`auth/AuthApi.kt:54-60`, `app/build.gradle:49` debug `http://10.0.2.2:8081`, release `-PauthBaseUrl`); no `/api/v1` anywhere in code |
| 3 | Server payload field names / status codes vs shipped 1.3.1 client | **PASS** | `Shift`/`SettingsDoc`/`Addition`/`PushRequest`/`PushResponse`/`PullResponse` structs unchanged except additive `ApiError::TooManyAdditions` (`sync/handlers.rs:28-102`; `error.rs:52-53`); client `toWire()`/`toShift()` keys match (`SyncEngine.kt:150-175`); only intended stricter responses changed (deleted user → 401, >500 additions → 400, expired rotated refresh → 401 `token_invalid` instead of 401 `token_expired` — both 401, client wipes on any 401 at `AuthClient.kt:198`) |
| 4 | New Android client vs deployed 1.3.1 server | **PASS** | client wire diff is only the verify/reset token value (`AuthClient.kt:97-109,140-149`); `<email>:<code>` was already required by the shipped server (`git show HEAD:server/src/auth/handlers.rs:599-600`); `/sync` requests unchanged; `docs/contracts.md`-style settings payload stored opaquely |
| 5 | Sync payload shapes (client ↔ server ↔ `docs/sync-contract.md`) | **PASS** (docs gap in RW-1) | push/pull structs match `docs/sync-contract.md:14-49`; LWW tie rule now matches `:32-33` (`SHIFT_UPSERT`, `sync/handlers.rs:283-284`); the missing `too_many_*` docs are RW-1 |
| 6 | Core JSON request schema ↔ Kotlin `MonthRequest.build` | **PASS** | Kotlin emits all required `Settings` fields incl. `overtimeDayPercent`/`overtimeNightPercent` (`MonthRequest.kt:139-157`) matching `core/src/rules.rs:17-37`; `breakMinutes`/`breakPaid`/`ppkPercent`/`date` are unknown fields and tolerated (no `deny_unknown_fields`); days `{date,dow,holiday,segments}`, bonuses/extras/deductions shapes match `core/src/schedule.rs:7-24`, `core/src/payroll.rs:24-52` |
| 7 | Core JSON response schema ↔ Kotlin `MonthResult.parse` | **PASS** | `core/src/payroll.rs:54-112` keys == `Models.kt:42-72` (`hours.*`, `lines[].label/kind/amount`, `zus.*`, `doWyplaty`, `warnings`); error object still `{"error": ...}` (`MonthResult.parse` throws on it, `Models.kt:47`) |
| 8 | Rebuilt `jniLibs/*.so` match current `core/src` + `scripts/build_all.sh` `rename = "..."` guard | **PASS** | `rename` fields in `core/src/rules.rs` = `overtimeDayPercent`, `overtimeNightPercent`; both present in **both** `.so` (arm64 sha `70bcccfb…`, x86_64 sha `aed359a1…`, matching `fix-core.md`); new error strings (`bad dow`, `bad breakMin`, `above 100 %`, `amount out of range`, `negative amount for`) present in both; ELF `e_machine` 183/62; all PT_LOAD aligns `0x4000`; both export `Java_pl_godzinywyplaty_NativeCalc_{add,summary}`; `.so` are git-ignored (`.gitignore:9`), so they do not show in `git diff` |
| 9 | `.so` behaviour vs shipped client (no new rejections on valid app input) | **PASS** | client sends `dow` 1..7, never sends `day.breakMin`, PercentField caps 0..100 and MoneyField/Money.parseInput reject negatives (`ScreenKit.kt:310-349`, `Models.kt:111-117`), so the new core validations cannot trigger from the app's own inputs |
| 10 | Migration compatibility | **PASS** | `server/migrations/0001_auth.sql`, `0002_sync.sql` untouched; every column used by the new SQL exists in them (`users.email_verified_at`, `refresh_tokens.issued_at/revoked_at/family`, `email_tokens.used_at/attempts`, `erasure_log`, `month_additions`) |
| 11 | Authz / ownership checks in server changes | **PASS** | sync push/pull bind the JWT subject and require a live user (`sync/handlers.rs:104-110, 184, 249-267`); all upserts/pulls filter `user_id = $1`; `delete_account` locks the live row `for update` (`auth/handlers.rs:684-704`); `refresh` joins `users … deleted_at is null` and locks the token row (`:310-319`); `verify`/`reset_confirm` look the user up by the e-mail inside the token and hash with `user_id` (`:183-191, 446-483`); no cross-user id path |
| 12 | 4-locale completeness | **PASS** | parsed all `res/values*/strings*.xml`: `values` 243 entries, `values-en`/`-uk`/`-ru` 237 identical entries each; the only default-only entries are non-translatable (`app_name`, 4 colours, `Theme.App`); every key touched/used by the change set (`add_planned`, `set_night_percent`, `set_ot_night`, `set_ot_helper`) exists in all four locales; no new user-visible strings were added (reused existing keys) |
| 13 | Build scripts after changes | **PASS** (inspection only) | `bash -n` on `scripts/{build_all,release,test_build_all,test_release}.sh` → exit 0; `build_all.sh` guard logic traced against the real `rules.rs` + both `.so` (passes); `release.sh` preconditions match `triage.md` T-28; harnesses not executed here (fix-build-docs reports PASS a–e / a–d) |
| 14 | `app/build.gradle` release URL gate (T-29) | **PASS** (inspection only; dry-runs not run here) | `app/build.gradle:70-83`: task-graph gate rejects missing/blank/non-http(s) `-PauthBaseUrl` independent of task names; debug default at `:49`; release value from property at `:52-53`. Verify node must run the four `--dry-run` commands from `triage.md:457-462` |
| 15 | Doc statements vs code | **FAIL** | RW-1 (T-24 remainder), RW-2 (`cargo run`), RW-3 (`engine.md`/`contracts.md` drift), RW-4 (PPK), RW-10 (`HANDOFF-auth.md:95-96`). `T-22`, `T-23`, `T-25`, `T-26`, `T-30` grep chains pass (checked in Python) |
| 16 | Every confirmed audit finding in `triage.md` fixed or explicitly justified | **FAIL** (only T-24) | see §4: T-1…T-23 and T-25…T-30 verified fixed in code/docs; T-24 only partially (HANDOFF-auth in-scope half); DEFER/BY-DESIGN/NOT-A-BUG/OWNER-GATED items are still recorded in triage §4 |
| 17 | Neighbour code with the same bug class left unfixed | **FAIL** (S3, non-blocking) | RW-7 (settings write not gated), RW-11 (additions save race), RW-6 (main-thread token load at construction), RW-8 (>500 shifts push, pre-existing) |

## 4. Audit coverage (T-1…T-30)

| T-id | verified in | result |
|---|---|---|
| T-1…T-13 (APP) | `MonthRequest.kt:85-137,143`, `Settings.kt:29-30,108-112,115-128`, `PlanMath.kt:57-83`, `Calendar.kt:188-194`, `AuthClient.kt:79-109,122-132,152-225`, `SyncEngine.kt:48-85,119-138`, `Repo.kt:47-94,109-137`, `AdditionsBook.kt`, `MainActivity.kt:49-87`, `DayClock.kt`, `AppNav.kt:73-84,104-105,109-114,153-154,228`, `AddShift.kt:140-148`, `ScreenKit.kt:258-307`, `PayslipParser.kt:181-183,199-201`, `AccountScreen.kt:146,170`; tests count 68 across 17 classes (summed from `@Test` names) | **DONE** |
| T-14 (CORE) | `core/tests/fixture.rs:339-373` (+ 6 extra CC tests), both `.so` rebuilt and carrying the new code | **DONE** (+ deferred CC-2/3/6/7/8/9 also implemented; doc drift RW-3) |
| T-15…T-22 (SERVER) | `sync/handlers.rs:111-116,249-286`, `auth/handlers.rs:139-171,193-237,324-351,446-508,684-705`, `config.rs:41-57`, `main.rs:15-20`, `error.rs:20-21,37,52-53`, `deploy/docker-compose.homelab.yml:27`, `server/README.md`; tests present (`tests/auth.rs` 10, `tests/sync.rs` 12, `tests/health.rs` 1 + 10 unit = 33) | **DONE** (T-21 doc half is T-24 → RW-1; T-18 doc side effect → RW-2) |
| T-23 | grep chain passes | **DONE** (new drift → RW-3) |
| T-24 | 5 of 7 grep checks fail; only `docs/HANDOFF-auth.md` updated | **PARTIAL — RW-1** |
| T-25 | grep chain passes; all three READMEs + `ROADMAP.md` updated | **DONE** (leftovers → RW-2, RW-4) |
| T-26 | grep chain passes; `docs/BUILD.md` updated | **DONE** |
| T-27 / T-28 | code + harnesses read; `bash -n` OK; harnesses not run here | **DONE by inspection** |
| T-29 | `app/build.gradle:70-83` read | **DONE by inspection; dry-runs pending in verify node** |
| T-30 | frontmatter checked (`task: 2026-12-29…`, no `a3da940`, `commit: "unpinned…"`) | **DONE** |

## 5. What this node ran / did not run

- Ran (read-only): `git status --porcelain`, `git diff`/`--stat`/`--numstat`, `git show HEAD:<file>`, `git ls-files -s`, `git check-ignore -v`, `bash -n` on the four scripts, Python checks of the T-22/T-23/T-25/T-26/T-30 grep chains, XML key-set comparison for the four locales, ELF header/symbol/string inspection of both `.so`.
- Did **not** run (per brief / owned by the parent verify node): `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, `./gradlew :app:… --dry-run` gate checks, `cargo test` (core via Docker, server via Docker + Postgres), `scripts/test_build_all.sh` / `scripts/test_release.sh` harnesses, emulator smoke. Test counts quoted are from the fix handoffs and are consistent with the test sources I read.

## 6. Verdict

**NEEDS-FIX** — no S1 code defect was found in the change set; the Rust core, server and client fixes are internally consistent and wire-compatible with the shipped 1.3.1 client and the existing migrations, and the rebuilt `.so` pass the schema guard. The verdict is driven by the unfixed T-24 contract-doc remainder (RW-1, S2) and the broken README quickstart introduced by T-18 (RW-2, S2), both documentation-only; all remaining findings are S3 (RW-3…RW-11).

**Residual risks / not checked here**

- Test suites and the emulator smoke were not re-executed by this node; they are the verify node's criteria. The debug APK must be rebuilt so the new `libgodziny_core.so` (both ABIs) reaches the device/emulator — `jniLibs` are git-ignored and the rebuilt binaries differ from the 1.3.1 shas.
- T-29 Gradle gate (`build`/`assembleRelease --dry-run` with missing/blank/bad `-PauthBaseUrl`, `assembleDebug --dry-run`, `testDebugUnitTest`) not executed here.
- `scripts/release.sh:28` passes both `--notes-file` and `--generate-notes` to `gh release create`; `gh`'s manual says additional notes can be prepended to generated notes, but the combination was only exercised against the stub `gh`, not a real `gh`. Not verified.
- The homelab `JWT_SECRET` length in the deployed `.env` could not be checked from here; if it is <32 chars, the upgraded server (T-18) will refuse to boot until a longer secret is set.
- `docs/RELEASE-1.3.1.md` does not exist, so `scripts/release.sh` will refuse to publish 1.3.1 by design (recorded by fix-build-docs; not a defect).
- 36 untracked `docs/screenshots/smoke-2026-12-29-*.png` (incl. `…-dbg-after-anr.png`) sit in the worktree from an emulator pass; parent to decide commit vs discard.
- Deferred triage §4 items (AC-10/AU-11 widget, AU-8/9/10/12/14/15/16, SV-2/7/8/11/14, BD-2/BD-10) remain open by design, not re-judged here.
