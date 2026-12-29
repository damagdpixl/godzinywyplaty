# GodzinyWyplaty — Audit triage & prioritized fix plan (2026-12-29)

- Repo: `D:/Ai/projects/godzinywyplaty`, revision `6d573b5ce2f32ae50c453f34fa6e8824c6c96a7f` (branch `master`).
- Inputs read in full: `docs/audit-2026-12-29/{baseline,app-core,app-ui,core,server,build-docs}.md` (including every "checked clean" list).
- Method: every finding was treated as a claim; the cited code/doc was opened in the working tree and the claim confirmed or refuted before classification. Findings that repeat across reports are listed in every report's table and share one T-id. Four extra findings noticed while verifying are recorded as `X-1..X-4` and folded into T-24/T-25.
- No source edits, no commits; only this file and the handoff were written.

## 1. Headline numbers

| Verdict | Count |
|---|---:|
| FIX | 31 |
| FIX-DOC | 14 |
| DEFER | 21 |
| BY-DESIGN | 4 |
| NOT-A-BUG | 1 |
| OWNER-GATED | 1 |
| **Total finding ids (AC 14 + AU 18 + CC 9 + SV 14 + BD 17)** | **72** |

- 72 finding ids = 64 distinct issues (8 cross-report duplicates/overlaps: AC-3=AU-1, AC-4=AU-4, AC-8=AU-5, AC-9=AU-17, AC-10=AU-11, CC-4≈BD-6/BD-11, SV-12≈BD-1/BD-3).
- **30 T-ids**: APP 13 (`T-1..T-13`), CORE 1 (`T-14`, test-only), SERVER 8 (`T-15..T-22`), BUILD-DOCS 8 (`T-23..T-30`).
- Every FIX/FIX-DOC finding maps to a T-id; every DEFER/BY-DESIGN/NOT-A-BUG/OWNER-GATED item is listed with a reason in §4.
- `baseline.md` has no finding ids (it records the pre-fix baseline). Its one open item — core suite NOT RUN on the host — is an environment issue resolved by the Docker route: **25 passed** (13 unit + 12 integration); T-14 makes it 26.

### Environment facts used by the verify commands

- **Android JVM suite**: `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon` — baseline 41 tests, 0 failures.
- **Rust core**: host `cargo test` fails at link (no MSVC `link.exe`, git-bash resolves `link.exe` to GNU `link`) — use Docker: `docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src rust:1.99-bookworm cargo test` — baseline 25 passed.
- **Rust server**: Postgres 16 is running as `server-db-1` on `localhost:5433` (user/db/password `gw`, healthy). Use Docker: `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test` — baseline 20 passed (4 unit + 6 auth + 1 health + 9 sync).
- **Emulator**: `emulator-5554` attached (AVD niagara, API 34, x86_64). adb: `C:/Users/Admin/AppData/Local/Android/Sdk/platform-tools/adb.exe`.
- **Native libs**: `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so` (sha256 `f9985982b618dd18…`, the 1.3.1 core) and `x86_64/libgodziny_core.so` both contain the current wire fields (`overtimeDayPercent`, `overtimeNightPercent`, `nightBase`), verified by string grep.
- **Cross-build of `.so` is blocked on this host** (host build-script link step). Any CORE runtime change needs rebuilt arm64 + x86_64 `.so` and is therefore DEFERRED; the one S1 core defect (CC-1) is fixed Kotlin-side so the shipped `.so` is correct (see §5).
- **Release provenance**: local tag `v1.3.1` = `01612da` with `versionCode 6 / versionName "1.3.0"`; HEAD `6d573b5` has `versionCode 7 / "1.3.1"`; release commit `545de34` is not an ancestor of the tag (verified with `git rev-parse`, `git show v1.3.1:app/build.gradle`, `git merge-base --is-ancestor`).
- Do not add new Gradle dependencies (contracts.md non-negotiable); APP regression tests use JUnit 4 + `org.json` (already test deps).

## 2. Verdict table (every finding id)

### app-core.md (AC)

| ID | Verdict | T-id | One-line reason (verified in code) |
|---|---|---|---|
| AC-1 | FIX | T-4 | `AuthSession.codeToken()` falls back to a bare 6-digit code when `pendingEmail` is null; server `parse_code_token` requires `<email>:<code>` (`AuthClient.kt:91-96`, `handlers.rs:599-605`). |
| AC-2 | FIX | T-1 | `MonthRequest.build` emits one `days` entry per shift per date, each getting the 480-min norm in Rust → same-date 8 h + 4 h = 0 h OT; Saturday count doubled. |
| AC-3 | FIX | T-2 | Settings "Dodatek nocny" edits `overtimeNightPercent`, not `nightPercent` (`Settings.kt:105-109`); `nightPercent` has no editor. |
| AC-4 | FIX | T-3 | `Calendar.kt:277` uses a fresh random seed in `buildShifts` id → re-planning with overwrite adds duplicate planned rows instead of replacing. |
| AC-5 | FIX | T-1 | Unpaid break is clamped to the last segment only (`MonthRequest.kt:102-109`); 22:00–00:10 with 30-min break counts 120 min instead of 100. |
| AC-6 | FIX | T-8 | Next-line fallback (`PayslipParser.kt:181`) takes the next field's amount when that line is itself a label line. |
| AC-7 | FIX | T-5 | `login`/`logout`/`deleteAccount`/`wipe` do not coordinate with `refresh`'s mutex; a late refresh can resurrect tokens after logout or clobber a new login. |
| AC-8 | FIX | T-10 | `month`/`today` are `remember { now() }` (`MainActivity.kt:47`, `AppNav.kt:101`), never refreshed on resume. |
| AC-9 | FIX | T-7 | `Repo.additionsByMonth` is a plain map and `MainActivity.kt:48` keys `remember` only on `(shifts, month)` → pulled additions never reach `Calc` while open. |
| AC-10 | DEFER | — | Missing widget refresh triggers and missing boot re-arm are real, but no host-runnable regression test exists (Android context); widget placement is blocked on the Niagara AVD. |
| AC-11 | FIX | T-6 | `saveShifts`/`saveAdditions` return `Unit`; `Repo` silently drops a failed disk write while `SyncEngine` still advances the cursor. |
| AC-12 | FIX | T-5 | Token load/save/clear (Keystore + `commit()` fsync) run on the caller's (Main) dispatcher, and `access` is published before `tokens.save` succeeds. |
| AC-13 | FIX | T-6 | `syncNow()`/`round()` never switch dispatcher; JSON parse, fsync and cursor commit run on the caller's Main dispatcher. |
| AC-14 | FIX | T-7 | `loadAdditions` silently returns empty on corrupt `additions.json` with no quarantine (unlike `ShiftStore`), and the next save overwrites it. |

### app-ui.md (AU)

| ID | Verdict | T-id | One-line reason (verified in code) |
|---|---|---|---|
| AU-1 | FIX | T-2 | Duplicate of AC-3: night "Dodatek nocny" binds `overtimeNightPercent`; default shows 100 instead of 20. |
| AU-2 | FIX | T-11 | `BackHandler` enabled only for `Route.Account` (`AppNav.kt:128`); system Back exits on Month/Add/Calendar/Payslip. |
| AU-3 | FIX | T-9 | `payslipState` is plain `remember` and OCR uses the composition scope (`AppNav.kt:88-99`); rotation drops the result/draft. |
| AU-4 | FIX | T-3 | Duplicate of AC-4. |
| AU-5 | FIX | T-10 | Duplicate of AC-8. |
| AU-6 | FIX | T-12 | `planned` state is saved (`AddShift.kt:56,158`) but no control binds it; `add_planned` string exists unused. |
| AU-7 | FIX | T-13 | `ValidatedInput` (`ScreenKit.kt:263`) never resyncs when `initial` changes from outside (sync-pulled settings). |
| AU-8 | DEFER | — | Calc-error banner is Home-only; propagating to Month/Payslip/Widget needs UI verification with a forced stale `.so`; Home already covers G-V11. |
| AU-9 | DEFER | — | Hardcoded TalkBack strings (`Paper.kt:452`, `WheelTimePicker.kt:180-229`, `Settings.kt:205`); localization polish, no host-runnable UI test. |
| AU-10 | DEFER | — | Core `lines[].label` Polish-only (`Month.kt:102`); needs kind→resource mapping ×4 locales; localization polish. |
| AU-11 | DEFER | — | Duplicate of AC-10. |
| AU-12 | DEFER | — | Account rotation reset (`AccountScreen.kt:81-97`); needs ViewModel/Saver; S3 UX; no Compose test infra. |
| AU-13 | FIX | T-11 | Tabs shown on Add/Payslip with Home highlighted (`AppNav.kt:200,213`); tapping a tab discards the Add form. |
| AU-14 | DEFER | — | Wrong-code/server-error copy mapping (`AccountScreen.kt:610-619`); copy polish + 2 new strings ×4 locales; S3. |
| AU-15 | DEFER | — | Light `windowBackground` on dark cold start (`themes.xml:4`); needs `values-night/` + visual verification; S3 polish. |
| AU-16 | DEFER | — | `SwipeToAddRow` KDoc promises tap but only `semantics.onClick` exists (`SwipeToAddRow.kt:53,123-137`); S3 discoverability. |
| AU-17 | FIX | T-7 | Duplicate of AC-9. |
| AU-18 | BY-DESIGN | — | `PROGRESS.md:25` records "Nie mam konta?" = `onLater` back (continue without account); copy could be relabelled later, behaviour is deliberate. |

### core.md (CC)

| ID | Verdict | T-id | One-line reason (verified in code) |
|---|---|---|---|
| CC-1 | FIX | T-1, T-14 | `rules.rs:60` accepts only `"rate"` for own-rate night base while Kotlin sends `"own"` (`MonthRequest.kt:42,131`); fixed Kotlin-side (send `"rate"`) so the shipped `.so` pays correctly; Rust accept-`"own"` deferred (needs rebuilt `.so`). |
| CC-2 | DEFER | — | Negative/overflow `breakMin` in `schedule.rs:23,38`; Android trims breaks in Kotlin and sends no `breakMin`; fix needs rebuilt `.so` (cross-build blocked). |
| CC-3 | DEFER | — | `breakMin` ignored by `night()`/`overtime()` (`schedule.rs:59-87`); Android unaffected today; needs rebuilt `.so`. |
| CC-4 | FIX-DOC | T-23 | `docs/engine.md:33-39,98-101` documents the removed 120-min OT split and a non-existent test; `docs/contracts.md:34-35,97` old keys/day count. |
| CC-5 | BY-DESIGN | — | PIT relief subtracted from base (`payroll.rs:217-221`) is documented (`engine.md:50,124-125`) and pinned by `pit_without_under_26_relief`; law/policy change needs owner decision. |
| CC-6 | DEFER | — | Negative rates/percents accepted (`rules.rs:56-71`); reachable only via FFI/sync-fed settings; needs rebuilt `.so`. |
| CC-7 | DEFER | — | `dow` not validated 1..=7 (`schedule.rs:16`); Kotlin always sends 1..7; needs rebuilt `.so`. |
| CC-8 | DEFER | — | `money::parse` fraction add can overflow `i64` and `round_div` casts truncate (`money.rs:32,55`); extreme FFI inputs only; needs rebuilt `.so`. |
| CC-9 | DEFER | — | `parse_percent` double-rounds >4-dp strings (`money.rs:42-44`); app sends scale ≤2; needs rebuilt `.so`. |

### server.md (SV)

| ID | Verdict | T-id | One-line reason (verified in code) |
|---|---|---|---|
| SV-1 | FIX | T-15 | `SHIFT_UPSERT` rejects equal-timestamp live re-push (`sync/handlers.rs:258-259`); client re-sends every shift → conflicts and `since=0` replay on every sync. |
| SV-2 | DEFER | — | Pull cursor can skip rows (nextval before commit + three autocommit reads, `sync/handlers.rs:183-211`); needs advisory lock + REPEATABLE READ tx + deterministic interleaving test; currently masked by SV-1's replay. |
| SV-3 | FIX | T-17 | No resend route; re-register issues no new code (`auth/handlers.rs:117-139`); `reset_confirm` never sets `email_verified_at` (`:448-452`) → permanently stuck unverified account. |
| SV-4 | FIX | T-18 | `JWT_SECRET` silently defaults to a known dev string and accepts empty (`config.rs:16,26`); no startup refusal; homelab compose `${JWT_SECRET}` can be empty. |
| SV-5 | FIX | T-16 | Expiry is checked before revoked (`auth/handlers.rs:287-307`), so an expired rotated token never triggers family revocation; 60 s grace is deliberate and gets documented in T-24. |
| SV-6 | FIX | T-19 | Verify returns 204 for any code once the row is used (`handlers.rs:172-174` before hash compare) → false success + account-existence oracle. |
| SV-7 | DEFER | — | Per-IP limit trusts rightmost `X-Forwarded-For` (`handlers.rs:610-619`); fix is a trust-boundary/deployment change (ConnectInfo/trusted proxy, bind loopback) — owner infra. |
| SV-8 | DEFER | — | Rate-limit count-then-insert race (`ratelimit.rs:27-47`); needs per-key lock/single statement + concurrency test; S3 hardening. |
| SV-9 | FIX | T-21 | `additions` array uncapped (shifts capped at 500) (`sync/handlers.rs:109-111,156-164`); cap at 500 with `too_many_additions` + doc (T-24). |
| SV-10 | FIX | T-20 | Sync never checks the user row (deleted user: 200 empty pull / 500 FK push); `DELETE /account` replay appends duplicate erasure rows (`handlers.rs:643-650`). |
| SV-11 | DEFER | — | Axum rejections are plain-text and `valid_email` is weak (`lib.rs:14-21`, `handlers.rs:590-592`); multi-handler contract change, low impact (client falls back); docs part folded into T-24. |
| SV-12 | FIX-DOC | T-24, T-25 | `auth-contract.md:72-80` describes an old ISO/numeric sync wire; `README.md:91` still says `/api/v1` + no production host. |
| SV-13 | BY-DESIGN | — | `dev_mail` prints codes to stdout (`handlers.rs:622-624`); owner decision mail transport off (`PROGRESS.md:6,35`, G-V3). |
| SV-14 | DEFER | — | sync/health tests silently return pass without `DATABASE_URL` (`tests/sync.rs:44-48`, `tests/health.rs:13-17`); test-harness policy, offline green is documented; not a runtime bug. |

### build-docs.md (BD)

| ID | Verdict | T-id | One-line reason (verified in code/docs/git) |
|---|---|---|---|
| BD-1 | FIX-DOC | T-25 | READMEs claim the app is compiled with `http://10.0.2.2:8081/api/v1` and "no production host"; 1.3.1 uses `https://godziny.nazarii.space`. |
| BD-2 | OWNER-GATED | — | Tag `v1.3.1` points at `01612da` (1.3.0 code); release commit `545de34` not in tag (verified locally); re-tag/re-publish is owner-gated; process fix is T-28. |
| BD-3 | FIX-DOC | T-22 | `server/README.md:5,94-96` stale `/api/v1` strip + "no production host". |
| BD-4 | FIX-DOC | T-22 | `server/README.md:10` says `sqlx` 0.7; `server/Cargo.toml:9` is 0.8. |
| BD-5 | FIX-DOC | T-25 | PL/UK READMEs say sync copies shifts only; code syncs shifts + settings + additions (`SyncEngine.kt:90-131`). |
| BD-6 | FIX-DOC | T-23 | `docs/engine.md` still documents the removed 120-min split and a non-existent test. |
| BD-7 | FIX-DOC | T-26, T-27 | `docs/BUILD.md:35` `gradle assembleRelease` omits required `-PauthBaseUrl`; `AUTH_BASE_URL`/`gradlew` undocumented. |
| BD-8 | FIX | T-29 | Release auth gate keys only on task names containing `release` and accepts empty `-PauthBaseUrl=` (`app/build.gradle:19-26`). |
| BD-9 | FIX-DOC | T-26 | `dist/SHA256SUMS` (git-ignored local artifact) lists only ≤1.3.0, no 1.3.1/.so; document regeneration. |
| BD-10 | DEFER | — | `core/.cargo/config.toml` hardcodes `C:/Users/Admin/.../ndk/...`; portable template needs a host with working NDK cross-build to verify. |
| BD-11 | FIX-DOC | T-23 | `docs/contracts.md:34-35,97,127`: old field names, "one day" fixture wording, `NativeCalc` package. |
| BD-12 | FIX-DOC | T-25 | ROADMAP/README roadmap lines frozen at pre-1.1; accounts/sync shipped; axum 0.8 vs 0.7. |
| BD-13 | NOT-A-BUG | — | `HANDOFF-miniapp-to-apk.md` is untracked and git-ignored (`.gitignore:18`), a 1.1.0-era local handoff; no tracked repo artifact to fix. |
| BD-14 | FIX-DOC | T-28 | `scripts/release.sh` writes minimal notes to `dist/`, ignores `docs/RELEASE-<ver>.md`, no clean-tree/tag check, no `--verify-tag`. |
| BD-15 | FIX-DOC | T-27 | `scripts/build_all.sh` has no keystore preflight, guard checks arm64 only / passes on zero fields, defaults to `gradle`. |
| BD-16 | FIX-DOC | T-30 | `PROGRESS.md:8` pins ancestor `a3da940` as "this commit"; task/status stale. |
| BD-17 | BY-DESIGN | — | Release cleartext to `192.168.0.109` is an owner decision (`PROGRESS.md:34`). |

### Extra findings found while verifying (not in the reports)

| ID | Verdict | T-id | One-line reason |
|---|---|---|---|
| X-1 | FIX-DOC | T-25 | All three READMEs still describe the removed overtime rule "50 % for the first two hours a day and 100 % after" (`README.md:26-27`, `README.pl.md:25-26`, `README.uk.md:25-26`). |
| X-2 | FIX-DOC | T-25 | All three README privacy bullets say the server stores only "the synced shifts" (`README.md:62`, PL:62, UK:62), contradicting lines 70-72 and `SyncEngine` (settings + additions too). |
| X-3 | FIX-DOC | T-24 | `docs/HANDOFF-auth.md:170` says client syncs "shifts only"; `:180-185` lists the `/api/v1` and bare-code gaps already fixed; `docs/plan-auth.md:21,23,26` still says reset/settings+additions/prod host are not done. |
| X-4 | FIX-DOC | T-24 | `docs/sync-contract.md` never documents the `too_many_shifts` error and will need `too_many_additions` after T-21. |

## 3. Fix plan by area

Priorities: **P0** wrong money on a common user path / sync-wide defect; **P1** functional or security defect, or contract docs that would cause a wrong fix; **P2** hardening / edge / secondary docs; **P3** hygiene.

Ordering notes (same area, overlapping files): APP: T-1/T-2 first (P0), then T-3..T-8, then T-9..T-13. T-7 changes `Repository.saveAdditions` to `Boolean`; land T-7 before T-6 (or apply the interface signature change for both `saveShifts` and `saveAdditions` in one edit) and update `SyncEngineTest.FakeRepo` once. T-4 then T-5 both touch `AuthClient.kt`/`AuthClientTest.kt`. SERVER: T-15 first; T-16..T-21 independent; T-22 docs last. BUILD-DOCS: T-23/T-24/T-25 independent; T-27/T-28 scripts independent.

### Area APP (`app/src/main/java/**`, `app/src/main/res/**`, `app/src/main/AndroidManifest.xml`, `app/src/test/**`)

#### T-1 — P0 — MonthRequest: own-rate night base on the wire, one `days` entry per date, unpaid break spill
- **Sources:** CC-1 (APP half), AC-2, AC-5.
- **Files:** `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt`; new `app/src/test/java/pl/godzinywyplaty/core/MonthRequestTest.kt`.
- **Exact change:**
  1. Line 131 (`settingsJson`): `.put("nightBase", if (settings.nightBase == "own") "rate" else settings.nightBase)`. Stored/synced `Settings.nightBase` stays `"minimum"|"own"` (no SettingsStore/sync change). `core/src/rules.rs:60` only treats `"rate"` as own-rate; the shipped arm64/x86_64 `.so` carries the same schema/logic (existing `rules::tests::parses_rates_into_fixed_point` pins `"rate"` → not minimum base).
  2. AC-2: declare `val byDay = linkedMapOf<LocalDate, JSONArray>()` **before** `for (shift in monthShifts)`. Delete the per-shift `byDay` and the per-shift `days.put` loop. Inside the shift loop, after the unpaid-break handling, add each non-empty segment `(d, seg)` into the month-level `byDay.getOrPut(d) { JSONArray() }.put(seg)`. After the loop, emit one `days` entry per date from `byDay` (`date`, `dow = d.dayOfWeek.value`, `holiday = settings.holidays.contains(d)`, `segments`).
  3. AC-5: replace lines 102-109's single last-segment clamp with backwards consumption: `var remaining = shift.breakMin; for (i in segments.indices.reversed()) { if (remaining <= 0) break; val (d, seg) = segments[i]; val s = seg.getInt("startMin"); val e = seg.getInt("endMin"); val cut = minOf(e - s, remaining); remaining -= cut; if (e - s - cut <= 0) segments.removeAt(i) else segments[i] = d to JSONObject().put("startMin", s).put("endMin", e - cut) }`. Removing at `i` while iterating descending is safe.
- **Regression tests (new `MonthRequestTest`, `org.json` is already a test dependency):**
  1. `nightBaseOwnIsSentAsRate`: `build(2026, 12, emptyList(), Settings(nightBase = "own"))` → `settings.nightBase == "rate"`; `"minimum"` → `"minimum"`; `"rate"` → `"rate"`.
  2. `twoShiftsOnOneDateShareOneDayEntry`: two shifts on 2026-12-07 (Monday), `360..840` and `1020..1260` → `days.length() == 1`, `segments.length() == 2`, segment minutes sum `720`, `dow == 1`; add one shift on 2026-12-08 → `days.length() == 2`.
  3. `unpaidBreakSpillsIntoEarlierSegment`: shift 2026-12-07 `startMin=1320, endMin=10, breakMin=30, paidBreak=false` → sum of emitted segment lengths == `100` (only `1320..1420` remains; the 10-min day-2 segment is dropped).
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon` → BUILD SUCCESSFUL, 0 failures (41 existing + 3 new). Emulator: E3 (night own), E4 (two shifts), E5 (break).

#### T-2 — P0 — Settings "Dodatek nocny" edits `nightPercent`, not `overtimeNightPercent`
- **Sources:** AC-3, AU-1.
- **Files:** `app/src/main/java/pl/godzinywyplaty/ui/screens/Settings.kt`; new `app/src/test/java/pl/godzinywyplaty/ui/screens/SettingsMappingTest.kt`.
- **Exact change:**
  1. Add top-level `internal fun Settings.withNightPercent(value: String): Settings = copy(nightPercent = value)` in `Settings.kt`.
  2. Lines 105-109: `initial = settings.nightPercent`, `onCommit = { onChange(settings.withNightPercent(it)) }`.
  3. Move `Text(stringResource(R.string.set_ot_helper), ...)` (line 111) out of the "Noc" card into the "Nadgodziny" card (directly after the `set_ot_night` `PercentField`, lines 121-125). Keep `set_night_percent` as the night field label.
- **Regression test (`SettingsMappingTest`):** `withNightPercentChangesOnlyNightSupplement`: `Settings(nightPercent = "20", overtimeNightPercent = "100").withNightPercent("25")` has `nightPercent == "25"` and `overtimeNightPercent == "100"`; `Settings().withNightPercent("30")` equals `Settings(nightPercent = "30")` (all other fields untouched).
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`; emulator E3 (field shows 20, helper under Overtime, overtime-night still 100). No Compose/Robolectric dependency may be added.

#### T-3 — P1 — Re-planning with "Nadpisz zaplanowane" replaces planned rows (no duplicate ids)
- **Sources:** AC-4, AU-4.
- **Files:** `app/src/main/java/pl/godzinywyplaty/core/PlanMath.kt`; `app/src/main/java/pl/godzinywyplaty/ui/screens/Calendar.kt`; `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt`; `app/src/test/java/pl/godzinywyplaty/PlanMathTest.kt`.
- **Exact change:**
  1. `buildShifts`: drop the `idSeed` parameter (signature `buildShifts(result, request, paidBreak = true)`) and use `id = "plan-$date"`. Update the KDoc to say ids are date-based.
  2. Add `internal fun supersededPlanned(existing: List<Shift>, written: List<Shift>): List<String>` in `PlanMath.kt`: returns ids of `existing` rows where `planned && !deleted && date in written.map { it.date } && id !in written.map { it.id }`.
  3. `CalendarScreen`: add parameter `onDeleteShift: (String) -> Unit`; in the `PlanSheet` `onApply` handler (lines 186-191) compute `val stale = supersededPlanned(shifts, list)`, call `stale.forEach(onDeleteShift)` then `onPlan(list)`; call site line 278 becomes `onApply(buildShifts(result, request))`.
  4. `AppNav`: pass `onDeleteShift = onDeleteShift` into `CalendarScreen(...)` (line 172-180).
  5. Update existing `PlanMathTest` callers (`buildShifts(resolvePlan(...), req, "seed")` → `buildShifts(resolvePlan(...), req)`) and the expected id `plan-2026-11-02`.
- **Regression tests (`PlanMathTest`):** update `ids are unique and the paid break flag is applied` to expect `plan-2026-11-02`; add `overwrite_replaces_legacy_seeded_planned_rows`: `existing = [shift(monday, planned = true, id = "plan-old-2026-11-02"), shift(monday.plusDays(1), planned = false, id = "worked")]`; `result = resolvePlan(request(weekdays = monFri, overwritePlanned = true), existing, longAgo)`; `written = buildShifts(result, req)`; assert `supersededPlanned(existing, written) == listOf("plan-old-2026-11-02")`; simulate apply (remove superseded ids, upsert `written` by id) → exactly one row on Monday, the worked row unchanged, no date has 2 planned rows.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`; emulator E7.

#### T-4 — P1 — Verify / reset-confirm always send `<email>:<code>`
- **Sources:** AC-1.
- **Files:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt`; `app/src/main/java/pl/godzinywyplaty/ui/screens/account/AccountScreen.kt`; `app/src/test/java/pl/godzinywyplaty/auth/AuthClientTest.kt`.
- **Exact change:**
  1. `AuthClient.verify(email: String, code: String)`, `AuthClient.resetConfirm(email: String, code: String, password: String)`; same signatures on `AuthSession`.
  2. `AuthSession.codeToken(email: String?, code: String): String`: take the first non-blank of `email`, `pendingEmail`, `(state().value as? AuthState.SignedIn)?.email`; if none, `throw AuthException("token_invalid", "missing email")` — delete the bare-code fallback.
  3. Clear `pendingEmail` on successful `verify`, `login`, `logout`, `resetConfirm` and in `wipe()`.
  4. `AccountScreen.doVerify` (line 146): `client.verify(pendingEmail ?: (auth as? AuthState.SignedIn)?.email ?: email.trim(), code.trim())`; `doResetConfirm` (line 170): `client.resetConfirm(email.trim(), code.trim(), newPassword)`.
- **Regression test (`AuthClientTest`):** `verifyAndResetConfirmSendEmailPrefixedToken`: fresh client built with a `Wire` that captures request bodies (handler's 3rd arg); `auth.verify("a@b.pl", "123456")` → captured `/auth/verify` body `token == "a@b.pl:123456"`; `auth.resetConfirm("a@b.pl", "654321", "new password")` → `/auth/reset/confirm` body `token == "a@b.pl:654321"` and password present; `auth.verify("   ", "123456")` fails with `AuthException.code == "token_invalid"` and records no HTTP call.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

#### T-5 — P1 — Auth session races and token-store I/O
- **Sources:** AC-7, AC-12.
- **Files:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt`; `app/src/test/java/pl/godzinywyplaty/auth/AuthClientTest.kt` (and `TestFakes.kt` if a recording `TokenStorage` helper is placed there).
- **Exact change:**
  1. Add `private val stateLock = Any()`, `private var epoch = 0L`, `private val storeGate = Mutex()`.
  2. `wipe()` (make `suspend`): under `stateLock` set `access = null; epoch++; _state.value = AuthState.SignedOut`; then `storeGate.withLock { withContext(Dispatchers.IO) { tokens.clear() } }`.
  3. `refresh(stale)`: inside `gate.withLock`, capture `val started = synchronized(stateLock) { epoch }`; load tokens via `storeGate.withLock { withContext(Dispatchers.IO) { tokens.load() } }`; after the HTTP call, if `epoch != started` return `false` without touching state or wiping; the 401 branch only wipes when `epoch == started`; otherwise save rotated tokens inside `storeGate.withLock { withContext(Dispatchers.IO) { tokens.save(...) } }` and only then set `access` (re-check `epoch == started`; if it changed during the save, clear the tokens again and return `false`).
  4. `login()`: parse body first; then `storeGate.withLock { withContext(Dispatchers.IO) { tokens.save(...) }; synchronized(stateLock) { access = body.getString("access"); epoch++; _state.value = AuthState.SignedIn(who, ...) } }` — save before publishing `access`.
  5. `logout()`: load refresh under `storeGate + Dispatchers.IO`; POST `/auth/logout`; `wipe()`. `deleteAccount()`: `call("DELETE", "/account")`; `wipe()`.
- **Regression tests (`AuthClientTest`):** fake `TokenStorage` recording thread names and optionally throwing on `save`.
  1. `logoutDuringRefreshDropsRotatedTokens`: Wire `/auth/login` → `LOGIN_BODY`; `/auth/refresh` counts down `started`, awaits `release`, returns `{"access":"a2","refresh":"r2","expires_in":900}`; `/me` with bearer `a1` → 401; `/auth/logout` → 204. Login; `async(Dispatchers.IO) { runCatching { auth.call("GET", "/me") } }`; await `started`; `auth.logout()`; `release.countDown()`; await; assert `store.value == null` and `auth.state().value == AuthState.SignedOut`.
  2. `loginDuringRefreshKeepsNewLogin`: same blocked refresh; while blocked call `auth.login("new@b.pl", "password1234", "Pixel")` with Wire returning `{"access":"a3","refresh":"r3","expires_in":900,"user":{"id":"u","email":"new@b.pl","verified":true}}`; release; await; assert `store.value?.refresh == "r3"` and `auth.state().value == AuthState.SignedIn("new@b.pl")`.
  3. `tokenSaveRunsOffCallerThread`: recording `TokenStorage`; `runBlocking { auth.login(...) }`; assert recorded save thread name != `Thread.currentThread().name` (save ran on an IO worker) and `auth.state().value` is SignedIn.
  4. `failedTokenSaveDoesNotExposeAccess`: `TokenStorage` whose `save` throws; login returns failure; Wire records bearer values; `runCatching { auth.call("GET", "/me") }`; assert `"a1"` was never sent as a bearer.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

#### T-6 — P1 — Sync: cursor only advances after successful local write; whole round off the caller thread
- **Sources:** AC-11, AC-13.
- **Files:** `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt`; `app/src/main/java/pl/godzinywyplaty/data/Repository.kt`; `app/src/main/java/pl/godzinywyplaty/data/Repo.kt`; `app/src/main/java/pl/godzinywyplaty/MainActivity.kt`; `app/src/test/java/pl/godzinywyplaty/auth/SyncEngineTest.kt`.
- **Exact change:**
  1. `Repository.saveShifts(shifts: List<Shift>): Boolean`, `Repository.saveAdditions(month, additions): Boolean`; `Repo` returns whether the disk write succeeded (`write` / `writeAdditions` result; memory only changes on success).
  2. `SyncEngine.round`: `if (write.isNotEmpty()) { if (!repo.saveShifts(write)) throw AuthException("io_error", "local save failed"); write.forEach { known[it.id] = it } }`; `pullDocs(res): Boolean` returns `false` when `saveAdditions` returns `false`; `if (!pullDocs(res)) throw AuthException("io_error", "local save failed")` **before** `cursor.save(since)`. `syncNow()` wraps `round()` in `withContext(Dispatchers.IO)`.
  3. `MainActivity`: `onAddShifts = { repo.saveShifts(it) }` (explicit lambda; avoids Boolean-vs-Unit callable-reference ambiguity).
- **Regression tests (`SyncEngineTest`):** extend `FakeRepo` with `var failNextShifts = false`, `var failAdditions = false`, and `var lastReadThread: String?` set in `allShifts()`; `saveShifts` returns `!failNextShifts` (reset after use); `saveAdditions` returns `!failAdditions`.
  1. `failedShiftWriteKeepsCursorAndRetriesSamePage`: cursor `MemoryCursor(5)`; `failNextShifts = true`; Wire: PUT → `{"applied":[],"conflicts":[],"serverTime":1}`, GET `since=5` → `{"serverTime":2,"next":7,"shifts":[<row newer than local>]}`; `syncNow()` is failure; `cursor.value == 5`; then `syncNow()` succeeds; assert `wire.calls.count { it == "GET http://test/sync?since=5" } == 2`.
  2. `syncRunsOffCallerThread`: run `syncNow()` inside `runBlocking`; assert `repo.lastReadThread != Thread.currentThread().name`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

#### T-7 — P2 — Additions: quarantine corrupt file + observable store
- **Sources:** AC-9, AU-17, AC-14.
- **Files:** `app/src/main/java/pl/godzinywyplaty/data/Repo.kt`; `app/src/main/java/pl/godzinywyplaty/data/Repository.kt`; `app/src/main/java/pl/godzinywyplaty/MainActivity.kt`; `app/src/test/java/pl/godzinywyplaty/data/AdditionsStoreTest.kt`; new `app/src/test/java/pl/godzinywyplaty/data/AdditionsBookTest.kt`; `app/src/test/java/pl/godzinywyplaty/auth/SyncEngineTest.kt` (FakeRepo).
- **Exact change:**
  1. `loadAdditions(file)`: when `file.exists()` and the read/parse fails, quarantine like `ShiftStore.quarantine()` — `val bad = File(file.parentFile, file.name + ".bad"); bad.delete(); if (!file.renameTo(bad)) file.copyTo(bad, overwrite = true)` — then return empty. A missing file still returns empty without a `.bad`.
  2. Add `internal class AdditionsBook(private val file: File)` (in `Repo.kt` or new `data/AdditionsBook.kt`): `private val _docs = MutableStateFlow(loadAdditions(file))`; `val docs: StateFlow<Map<String, MonthAdditions>>`; `fun forMonth(month: YearMonth)`; `fun all(): Map<YearMonth, MonthAdditions>`; `fun save(month: YearMonth, additions: MonthAdditions): Boolean` applying the existing `docStamp(...)` logic, `writeAdditions`, and publishing `next` only on success.
  3. `Repo`: replace `additionsByMonth` with `private val additions = AdditionsBook(File(app.filesDir, "additions.json"))`; delegate `additionsFor`/`allAdditions`/`saveAdditions`; `override val additions = book.docs`.
  4. `Repository`: add `val additions: StateFlow<Map<String, MonthAdditions>> get() = MutableStateFlow(emptyMap())`.
  5. `MainActivity`: `val additionsMap by repo.additions.collectAsState()`; `val additions = additionsMap[month.toString()] ?: MonthAdditions()` (remove `remember(shifts, month) { repo.additionsFor(month) }`).
  6. `SyncEngineTest.FakeRepo`: override `additions` (a `MutableStateFlow` updated in `saveAdditions`, returning Boolean per T-6).
- **Regression tests:**
  - `AdditionsStoreTest.corruptAdditionsFileIsQuarantined`: temp file with `"{not json"` → `loadAdditions(file)` empty, `!file.exists()`, `File(file.parentFile, file.name + ".bad").readText() == "{not json"`; then `writeAdditions(file, mapOf("2026-12" to MonthAdditions()))` succeeds and the `.bad` file still exists.
  - `AdditionsBookTest.saveEmitsNewDocs`: temp file; `book.docs.value` empty; `book.save(YearMonth.of(2026,12), MonthAdditions(bonuses = listOf(NamedAmount("a","1")), updatedAt = 0))` returns `true`, `book.docs.value["2026-12"]` has the bonus and `updatedAt > 0`, `JSONObject(file.readText())` contains `"2026-12"`; a second save with a newer explicit stamp replaces the flow value.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

#### T-8 — P1 — Payslip parser: next-line fallback must not read another field's line
- **Sources:** AC-6.
- **Files:** `app/src/main/java/pl/godzinywyplaty/payslip/PayslipParser.kt`; `app/src/test/java/pl/godzinywyplaty/payslip/PayslipParserTest.kt`.
- **Exact change:** add `private fun isLabelLine(line: String): Boolean = SPECS.any { spec -> spec.labels.any { it.containsMatchIn(line) } }`; line 181 becomes `if (i + 1 < lines.size && !isLabelLine(lines[i + 1])) pick(lines[i + 1], spec.kind)?.let { return it to 0.55f }`.
- **Regression test (`PayslipParserTest`):** `nextLineFallbackDoesNotStealAnotherField`: `PayslipParser.parse("Składka emerytalna\nSkładka rentowa 83,47")` → `emerytalna == null`, `rentowa == "83.47"`, `rentowa` field confidence `0.9f`; existing `noisy OCR…` test must stay green (its wrapped pure-amount line `543.09` still parses at `< 0.8f`).
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

#### T-9 — P2 — Payslip state survives rotation
- **Sources:** AU-3.
- **Files:** `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt`; new `app/src/main/java/pl/godzinywyplaty/payslip/PayslipStateCodec.kt`; new `app/src/test/java/pl/godzinywyplaty/payslip/PayslipStateCodecTest.kt`.
- **Exact change:**
  1. `internal object PayslipStateCodec` with `encode(state: PayslipUiState): String` / `decode(raw: String): PayslipUiState` using `org.json`: `Editing` → `{"kind":"editing","rawText":...,"fields":[{"name","value","confidence"}]}`; `Failed` → `{"kind":"failed","error":"<OcrError.name>"}`; `Idle` → `{"kind":"idle"}`; `Scanning` encodes as `{"kind":"idle"}` (in-flight OCR cannot resume; rotation mid-scan returns to Idle). `decode` never throws — unknown/garbage → `Idle`.
  2. `AppNav.kt` line 88: `var payslipState by rememberSaveable(stateSaver = Saver(save = { PayslipStateCodec.encode(it) }, restore = { PayslipStateCodec.decode(it) })) { mutableStateOf<PayslipUiState>(PayslipUiState.Idle) }` (import `androidx.compose.runtime.saveable.Saver`).
- **Regression test (`PayslipStateCodecTest`):** round-trip `Editing(ParsedPayslip(fields = …, rawText = "raw"))` preserves all field names/values/confidences and `rawText`; `Idle → Idle`; `Scanning → Idle`; `Failed(OcrError.NOT_A_PAYSLIP) → Failed(NOT_A_PAYSLIP)`; `decode("not json") == Idle`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`; emulator E10.

#### T-10 — P2 — Refresh `today`/`month` on lifecycle resume
- **Sources:** AC-8, AU-5.
- **Files:** new `app/src/main/java/pl/godzinywyplaty/DayClock.kt`; `app/src/main/java/pl/godzinywyplaty/MainActivity.kt`; `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt`; `app/src/main/java/pl/godzinywyplaty/ui/screens/Calendar.kt`; new `app/src/test/java/pl/godzinywyplaty/DayClockTest.kt`.
- **Exact change:**
  1. `class DayClock(clock: () -> LocalDate = { LocalDate.now() }) { private val _today = MutableStateFlow(clock()); val today: StateFlow<LocalDate> = _today; fun refresh() { _today.value = clock() } }`.
  2. `MainActivity.setContent`: `val clock = remember { DayClock() }`; `val today by clock.today.collectAsState()`; observe `LocalLifecycleOwner.current` with `DisposableEffect` + `LifecycleEventObserver` calling `clock.refresh()` on `Lifecycle.Event.ON_RESUME` (remove observer in `onDispose`); `val month = YearMonth.from(today)`; pass `today = today` to `AppNav`.
  3. `AppNav`: new parameter `today: LocalDate`; delete `val today = remember { LocalDate.now() }`; pass `today` to `CalendarScreen`; add `LaunchedEffect(month) { calMonthStr = month.toString() }` so a month rollover resets the calendar month.
  4. `CalendarScreen`: new parameter `today: LocalDate`; delete `val today = remember { LocalDate.now() }`.
- **Regression test (`DayClockTest`):** `refreshAdvancesTodayAndMonth`: `var now = LocalDate.of(2026, 12, 31)`; `val clock = DayClock { now }`; assert `clock.today.value == 2026-12-31`; `now = LocalDate.of(2027, 1, 1)`; `clock.refresh()`; assert `clock.today.value == 2027-01-01` and `YearMonth.from(clock.today.value) == YearMonth.of(2027, 1)`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`; emulator E11 (conditional date change).

#### T-11 — P1 — System Back on sub-screens + hide tabs on Add/Payslip
- **Sources:** AU-2, AU-13.
- **Files:** `app/src/main/java/pl/godzinywyplaty/ui/screens/AppNav.kt`; new `app/src/test/java/pl/godzinywyplaty/ui/screens/NavPolicyTest.kt`.
- **Exact change:**
  1. Change `private enum class Route` to `internal enum class Route`.
  2. Add top-level `internal fun backTarget(route: Route, returnTo: Route): Route?` → `Home, Settings -> null`; `Account -> Settings`; `Month -> Home`; `Add -> returnTo`; `Calendar -> Home`; `Payslip -> Month`. Add `internal fun showsTabs(route: Route): Boolean = route == Route.Home || route == Route.Month || route == Route.Calendar || route == Route.Settings`.
  3. Replace line 128 with `val back = backTarget(route, returnTo); BackHandler(enabled = back != null) { back?.let { route = it } }`.
  4. Line 200: `if (showsTabs(route)) BottomTabs(route) { route = it }`.
- **Regression test (`NavPolicyTest`, same package; internal visible to unit tests):** assert every mapping: `backTarget(Month, Home) == Home`, `backTarget(Add, Calendar) == Calendar`, `backTarget(Calendar, Home) == Home`, `backTarget(Payslip, Month) == Month`, `backTarget(Account, Home) == Settings`, `backTarget(Home, Home) == null`, `backTarget(Settings, Home) == null`; `showsTabs` true for Home/Month/Calendar/Settings and false for Add/Payslip/Account.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`; emulator E9.

#### T-12 — P1 — AddShift: bind a "Zaplanowana" switch to `planned`
- **Sources:** AU-6.
- **Files:** `app/src/main/java/pl/godzinywyplaty/ui/screens/AddShift.kt`.
- **Exact change:** inside the first `SectionCard` (after the break row, before the note `PaperInput`), add:
  ```kotlin
  Spacer(Modifier.height(14.dp))
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(stringResource(R.string.add_planned), style = BodyStyle, color = ink, modifier = Modifier.weight(1f))
      PaperSwitch(checked = planned, onCheckedChange = { planned = it })
  }
  ```
  (`add_planned` exists in all 4 locales; `BodyStyle`, `ink`, `PaperSwitch` are already available/imported; add `fillMaxWidth` import only if missing.)
- **Regression check:** JVM has no Compose/Robolectric harness (no new dependency); the existing `ShiftStoreTest` already pins `planned` round-trip. Regression = emulator E8: edit a planned shift → "Zaplanowana" switch is ON; flip OFF, Save → pill gone, Home hours include the shift; edit again → switch back ON works.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon` and emulator E8.

#### T-13 — P2 — ValidatedInput resyncs when `initial` changes from outside
- **Sources:** AU-7.
- **Files:** `app/src/main/java/pl/godzinywyplaty/ui/screens/ScreenKit.kt`; new `app/src/test/java/pl/godzinywyplaty/ui/screens/FieldSyncTest.kt`.
- **Exact change:**
  1. Add pure `internal fun syncedFieldText(initial: String, lastSynced: String, text: String, canonical: (String) -> String?): String = if (initial == lastSynced) text else if (canonical(text) == initial) text else initial`.
  2. `ValidatedInput`: add `canonical: (String) -> String?` parameter; `var lastSynced by rememberSaveable { mutableStateOf(initial) }`; `LaunchedEffect(initial) { val next = syncedFieldText(initial, lastSynced, text, canonical); if (next != text) { text = next; bad = false }; lastSynced = initial }`.
  3. Pass `canonical`: `MoneyField` → `{ Money.parseInput(it, scale) }`; `PercentField` → `{ v -> Money.parseInput(v, 2)?.takeIf { BigDecimal(it) <= BigDecimal(100) } }`; `MinutesField` → `{ v -> v.trim().toIntOrNull()?.takeIf { it in 0..480 }?.toString() }`; `TimeField` → `{ v -> parseTime(v)?.let { formatTime(it) } }`.
- **Regression test (`FieldSyncTest`):** `unchangedInitialKeepsTypedText`; `externalChangeReplacesStaleText` (`initial="32.00", lastSynced="30.00", text="30.00"` → `"32.00"`); `ownCanonicalisationKeepsTypedText` (`initial="31.50", lastSynced="30.00", text="31,5", canonical={ v -> Money.parseInput(v, 2) }` → `"31,5"`); `externalChangeWithInvalidTextResetsToInitial`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`.

### Area CORE (`core/**`, `app/src/main/jniLibs/**`)

#### T-14 — P1 — Core regression test: `nightBase: "rate"` pays the own-rate night base
- **Sources:** CC-1 (companion proof for the T-1 wire value).
- **Files:** `core/tests/fixture.rs`.
- **Exact change:** add `#[test] fn night_base_rate_uses_the_own_rate()`: parse `FIXTURE` as `Value`; set `days` to `[{ "dow": 1, "segments": [ { "startMin": 1320, "endMin": 1440 } ] }, { "dow": 2, "segments": [ { "startMin": 0, "endMin": 360 } ] }]`, `bonuses`/`extras`/`deductions` to `[]`, `settings.nightBase` to `"rate"`; `run(&v.to_string())` → `hours.night == "8.00"`, `lines == [("Wynagrodzenie zasadnicze","252.00"), ("Wyn. godziny nocne","50.40")]`, `brutto == "302.40"`. Add a second assertion with `nightBase` `"minimum"` → night line `43.69` (already covered by `shift_across_midnight_splits_night_minutes`).
- **`.so` impact:** test-only; no runtime change; **no `libgodziny_core.so` rebuild needed**.
- **Verify:** `docker run --rm -v D:/Ai/projects/godzinywyplaty/core:/src -w /src rust:1.99-bookworm cargo test` → 26 passed (13 unit + 13 integration), 0 failed.

### Area SERVER (`server/**`)

#### T-15 — P0 — LWW tie: accept unchanged live re-push
- **Sources:** SV-1.
- **Files:** `server/src/sync/handlers.rs`; `server/tests/sync.rs`.
- **Exact change:** `SHIFT_UPSERT` WHERE (lines 258-259) →
  `where excluded.updated_at > shifts.updated_at or (excluded.updated_at = shifts.updated_at and (excluded.deleted or not shifts.deleted))`.
- **Regression test (`tests/sync.rs`):** `unchanged_repush_of_live_shift_is_applied`: push `shift("x", now, false)` → `applied == ["x"]`; push the identical row again → 200, `applied == ["x"]`, `conflicts == []`; existing `tie_with_deleted_wins` and `stale_push_conflicts_and_keeps_existing` stay green.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test` → all pass (20 + new).

#### T-16 — P1 — Refresh: revoked check before expiry; expired rotated token revokes its family
- **Sources:** SV-5.
- **Files:** `server/src/auth/handlers.rs`; `server/tests/auth.rs`.
- **Exact change:** in `refresh` (lines 287-307) evaluate `row.revoked_at` first: if `Some(revoked_at)` compute `live_successor` and `fresh`; revoke the family and return `Err(ApiError::TokenInvalid)` when `!live_successor || !fresh || row.expires_at <= Utc::now()`; only a fresh, unexpired reuse with a live successor takes the grace path and mints a rotated pair. For a non-revoked row keep `if row.expires_at <= Utc::now() { return Err(TokenExpired) }`.
- **Regression test (`tests/auth.rs`):** `expired_rotated_refresh_revokes_family`: login → `R1`; refresh `R1` → `R2`; SQL `update refresh_tokens set expires_at = now() - interval '1 hour', revoked_at = now() - interval '2 minutes' where token_hash = $1` for `R1`; replay `R1` → 401 `token_invalid`; refresh `R2` → 401 `token_invalid` (family revoked). Existing `register_verify_login_me_refresh_reuse_logout` still passes.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test`.

#### T-17 — P1 — Re-register reissues a verify code for unverified accounts; reset-confirm verifies the e-mail
- **Sources:** SV-3.
- **Files:** `server/src/auth/handlers.rs`; `server/tests/auth.rs`.
- **Exact change:**
  1. `register`: when `created` is `None`, look up `select id, email_verified_at from users where email = $1 and deleted_at is null`; if found and `email_verified_at` is `None`: `update email_tokens set used_at = clock_timestamp() where user_id = $1 and kind = 'verify' and used_at is null`, insert a fresh `verify` code row (same SQL as the new-user branch), `tx.commit()`, `dev_mail(&email, "verify", &code)`. Existing verified accounts still get no new code; response body stays identical `202 {"status":"pending_verification"}`.
  2. `reset_confirm`: `update users set password_hash = $1, email_verified_at = coalesce(email_verified_at, now()) where id = $2` (possession of the reset code proves mailbox control).
  3. Update the comment in `register_and_reset_do_not_reveal_accounts` (a verified account still gets no new code; an unverified one may).
- **Regression tests (`tests/auth.rs`):**
  1. `re_register_reissues_verify_code_for_unverified_account`: register email; SQL `update email_tokens set expires_at = now() - interval '1 minute' where user_id = $1 and kind = 'verify'`; re-register same email → 202 + same body; assert exactly one unused verify row exists with `expires_at > now()`; set its `code_hash = tokens::code_hash(user_id, CODE)`; verify `<email>:CODE` → 204; login → 200.
  2. `reset_confirm_verifies_email_and_allows_login`: register (never verified); `reset/request`; set reset code hash to `CODE`; `reset/confirm` with `<email>:CODE` and a new password → 204; login with the new password → 200 (old code returned 403 `not_verified`).
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test`.

#### T-18 — P1 — Fail startup on empty/default/weak `JWT_SECRET`
- **Sources:** SV-4.
- **Files:** `server/src/config.rs`; `server/src/main.rs`; `server/deploy/docker-compose.homelab.yml`; `server/README.md`.
- **Exact change:**
  1. `config.rs`: `pub fn check_jwt_secret(secret: &str, dev_mode: bool) -> Result<(), String>` — empty → `Err` always; when `!dev_mode`, reject `"dev-only-insecure-secret-change-me"`, any value containing `"CHANGE_ME"`, and `secret.len() < 32`.
  2. `main.rs`: after `let cfg = Config::from_env();` compute `let dev = std::env::var("GW_DEV_MODE").ok().as_deref() == Some("1");` and `if let Err(e) = gw_server::config::check_jwt_secret(&cfg.jwt_secret, dev) { eprintln!("refusing to start: {e}"); std::process::exit(1); }`.
  3. `deploy/docker-compose.homelab.yml`: `JWT_SECRET: ${JWT_SECRET:?JWT_SECRET is required}`.
  4. `server/README.md`: local dev command `GW_DEV_MODE=1 cargo run`; note `JWT_SECRET` must be ≥32 chars (or set explicitly) outside dev; replace "No env is required." accordingly.
- **Regression tests (`config.rs` unit tests):** `check_jwt_secret("", false)` Err; `check_jwt_secret("", true)` Err; default secret + `false` Err; `"short"` + `false` Err; `"CHANGE_ME_..."` + `false` Err; default + `true` Ok; 32-char string + `false` Ok.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test` (lib unit tests grow from 4 to 11) and `cd D:/Ai/projects/godzinywyplaty && grep -q 'GW_DEV_MODE=1' server/README.md && grep -q 'JWT_SECRET is required' server/deploy/docker-compose.homelab.yml`.

#### T-19 — P1 — Verify: hash-check before the idempotent 204
- **Sources:** SV-6.
- **Files:** `server/src/auth/handlers.rs`; `server/tests/auth.rs`.
- **Exact change:** in `verify` after loading the row: `let code_ok = row.code_hash == tokens::code_hash(user_id, code); if !code_ok { if row.used_at.is_none() && row.attempts < tokens::CODE_MAX_ATTEMPTS { update attempts = attempts + 1; } return Err(ApiError::TokenInvalid); }`; then `if row.used_at.is_some() { return Ok(StatusCode::NO_CONTENT); }`; then the expiry and attempts checks; success path unchanged.
- **Regression test (`tests/auth.rs`):** `verify_is_idempotent_only_for_the_same_code`: `register_and_verify`; `POST /auth/verify {"token": "<email>:000000"}` → 401 `token_invalid`; `POST /auth/verify {"token": "<email>:<CODE>"}` → 204; unknown e-mail with `CODE` → 401 `token_invalid`.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test`.

#### T-20 — P1 — Deleted user: sync returns 401, delete replay returns 401 and writes one erasure row
- **Sources:** SV-10.
- **Files:** `server/src/sync/handlers.rs`; `server/src/auth/handlers.rs`; `server/tests/sync.rs`; `server/tests/auth.rs`.
- **Exact change:**
  1. In `sync::push` and `sync::pull`: after JWT validation, require a live user `select 1 from users where id = $1 and deleted_at is null`; if absent → `Err(ApiError::TokenInvalid)`.
  2. `delete_account`: before inserting, require a live user via the same select; absent → `Err(ApiError::TokenInvalid)`; otherwise insert `erasure_log` + `delete from users where id = $1` as today.
- **Regression tests:**
  - Extend `tests/auth.rs::delete_account_erases_user_and_rows`: second `DELETE /account` with the same access token → 401 `token_invalid`; `erasure_log` count stays 1.
  - New `tests/sync.rs::deleted_user_token_is_rejected`: create a user via SQL, mint a token; `delete from users where id = $1`; `PUT /sync` with one shift → 401 `token_invalid`; `GET /sync?since=0` → 401 `token_invalid`.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test`.

#### T-21 — P2 — Cap `additions` at 500 with `too_many_additions`
- **Sources:** SV-9.
- **Files:** `server/src/sync/handlers.rs`; `server/src/error.rs`; `server/tests/sync.rs`.
- **Exact change:** add `const MAX_ADDITIONS: usize = 500;`; after the shifts count check: `if req.additions.len() > MAX_ADDITIONS { return Err(ApiError::TooManyAdditions); }`. Add `ApiError::TooManyAdditions` → status 400, code `"too_many_additions"`, message `"at most 500 additions per request"` in all three `match` blocks. Document both codes in `docs/sync-contract.md` (T-24).
- **Regression test (`tests/sync.rs`):** `more_than_500_additions_is_rejected`: 501 entries `{"month":"2026-12","payload":{},"updatedAt":now}` → 400, `body["error"] == "too_many_additions"`.
- **Verify:** `docker run --rm --network host -v D:/Ai/projects/godzinywyplaty/server:/src -w /src -e DATABASE_URL=postgres://gw:***@localhost:5433/gw rust:1.99-bookworm cargo test`.

#### T-22 — P1 — `server/README.md`: base path, production host, sqlx version, dev run
- **Sources:** BD-3, BD-4.
- **Files:** `server/README.md`.
- **Exact change:** line 5 replace "no production host" with: published at `https://godziny.nazarii.space` (Cloudflare tunnel → homelab `192.168.0.109:8090`), server process itself has no TLS/mail provider; line 10 `sqlx` 0.8; Run section/env note: local dev `GW_DEV_MODE=1 cargo run` (or set `JWT_SECRET`, ≥32 chars); Base path section (lines 92-96): routes at root; release 1.3.1 built with `AUTH_BASE_URL=https://godziny.nazarii.space` (no `/api/v1`); debug default `http://10.0.2.2:8081`; no reverse-proxy strip needed.
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && ! grep -q '/api/v1' server/README.md && grep -q 'sqlx` 0.8' server/README.md && grep -q 'godziny.nazarii.space' server/README.md && grep -q 'GW_DEV_MODE=1' server/README.md` → exit 0.

### Area BUILD-DOCS (`scripts/**`, `README.md`, `README.pl.md`, `README.uk.md`, `docs/*.md`, `PROGRESS.md`, `app/build.gradle`, `build.gradle`, `gradle.properties`, `settings.gradle`)

#### T-23 — P1 — `docs/engine.md` + `docs/contracts.md`: art. 151¹ formulas, keys, packages
- **Sources:** CC-4, BD-6, BD-11.
- **Files:** `docs/engine.md`; `docs/contracts.md`.
- **Exact change:**
  1. `engine.md` lines 29-42: replace the `overtime50 = min(day overtime, 120)` block with the art. 151¹ model exactly as `core/src/payroll.rs:147-157` implements it: `day overtime = max(0, worked - 480)`; per ordinary/Saturday day `ot_night` = overtime tail inside the night window, `ot50 = ot - ot_night`, `ot100 = ot_night`, `bonus_num += ot50 × p_day + ot_night × p_night`; per Sunday/holiday day `ot100 += ot` with no separate overtime bonus; `overtime bonus = bonus_num × rate / (60 × 10000 × 100)`. Line 38 night note: `nightBase "rate"` = own rate (the value the app sends for "Własna"), anything else = `minRate`.
  2. Line 65-66: replace "first-2h percent" wording with "50 % ordinary-day percent".
  3. Lines 98-101 ("Two readings" bullet 2): replace with: the fixture's 4 overtime hours are 2 h on each of two 10 h days; a single 4 h ordinary-day overtime is 4 h at 50 % = 63.00, covered by `overtime_on_a_working_day_is_paid_at_50_percent`; delete the non-existent `overtime_beyond_two_hours_is_paid_at_100_percent` name.
  4. `contracts.md` lines 34-35 → `overtimeDayPercent` / `overtimeNightPercent`; line 30 comment `// "minimum" | "own" (sent as "rate")`; line 97 `4 h overtime at 50 % (two days, 2 h each)`; package table line 127: `pl.godzinywyplaty` owns `NativeCalc`, `pl.godzinywyplaty.core` owns `Money`, `MonthRequest`, `MonthResult`.
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && ! grep -q 'min(day overtime, 120)' docs/engine.md && ! grep -q 'overtime_beyond_two_hours' docs/engine.md && ! grep -q 'first-2h' docs/engine.md && ! grep -q 'overtimeFirst2hPercent' docs/contracts.md && grep -q 'overtimeDayPercent' docs/contracts.md && grep -q 'overtime_on_a_working_day_is_paid_at_50_percent' docs/engine.md && grep -q 'two days, 2 h each' docs/contracts.md && ! grep -qE 'pl\.godzinywyplaty\.core \| parent \| .*NativeCalc' docs/contracts.md` → exit 0.

#### T-24 — P1 — Contract/handoff docs: auth-contract sync section + refresh grace, sync error codes, stale handoffs
- **Sources:** SV-12, SV-5 (doc), SV-9 (doc), X-3, X-4.
- **Files:** `docs/auth-contract.md`; `docs/sync-contract.md`; `docs/HANDOFF-auth.md`; `docs/plan-auth.md`.
- **Exact change:**
  1. `auth-contract.md`: replace §Sync (lines 72-80) with an accurate pointer to `docs/sync-contract.md` (server_seq cursor, id arrays, ms `updatedAt`, `next`, `settings`, `additions`); document the refresh rule: a rotated token replayed within 60 s while a live successor exists and the token is unexpired returns `200` with a fresh rotated pair; otherwise reuse returns `401 token_invalid` **and** revokes the whole family (matches T-16).
  2. `sync-contract.md`: add to the Push rules the 400 error codes `too_many_shifts` (>500 shifts) and `too_many_additions` (>500 additions), alongside `invalid_timestamp`.
  3. `HANDOFF-auth.md`: table line 170 → client syncs and pulls shifts, settings and additions; Known gap (lines 180-185): note `/api/v1` is gone in 1.3.1 (release uses `https://godziny.nazarii.space`, routes at root) and the bare-code reset gap is fixed by the 2026-12-29 audit (client passes the e-mail from the screen).
  4. `plan-auth.md`: rows 21/23/26 → mark done/fixed as of 1.3.1 / audit 2026-12-29 (reset sends `<email>:<code>`; sync sends+applies settings and additions; public host + TLS via tunnel live).
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && grep -q 'sync-contract.md' docs/auth-contract.md && ! grep -q 'since=<iso>' docs/auth-contract.md && grep -q '60 s' docs/auth-contract.md && grep -q 'too_many_shifts' docs/sync-contract.md && grep -q 'too_many_additions' docs/sync-contract.md && ! grep -q 'shifts only (settings/additions ignored on pull)' docs/HANDOFF-auth.md && ! grep -q 'app.s base URL is the emulator dev host' docs/plan-auth.md` → exit 0.

#### T-25 — P1 — Root READMEs + ROADMAP: current host/sync/overtime/roadmap reality
- **Sources:** BD-1, BD-5, BD-12, X-1, X-2.
- **Files:** `README.md`; `README.pl.md`; `README.uk.md`; `docs/ROADMAP.md`.
- **Exact change:**
  1. Host paragraph (`README.md:89-92`, `README.pl.md:88-91`, `README.uk.md:87-90`): releases are built with `-PauthBaseUrl=https://godziny.nazarii.space` (routes at the root, no `/api/v1`); debug builds default to `http://10.0.2.2:8081`; verification/reset codes print in the server log (dev mailer); still no in-app server setting. Remove "no production host" and `/api/v1`.
  2. Sync scope PL (`README.pl.md:69-71`) / UK (`README.uk.md:69-71`): say this build syncs all three (shifts, settings, month additions) — mirror EN lines 70-72; suggested PL wording "ta wersja synchronizuje wszystkie trzy (zmiany, ustawienia, dodatki)" and UK "ця версія синхронізує всі три (зміни, налаштування, доповнення)".
  3. Overtime bullet in all three (README.md:26-27, PL:25-26, UK:25-26): art. 151¹ — 50 % on an ordinary working day, 100 % at night / Sunday / holiday.
  4. Privacy bullet in all three (line 62): server stores e-mail, Argon2id password hash and the synced shifts, settings and month additions.
  5. Roadmap: `README.md:112-113` (PL/UK same) → 1.0–1.3 shipped; 1.3 = optional accounts + sync against the public host (not "development build"). `docs/ROADMAP.md`: status table 1.1/1.2/1.3 **shipped**; line 36 heading → "2.0 — accounts and sync (implemented in 1.3.0 — reference blueprint)"; line 116 `axum 0.7`.
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && ! grep -q '/api/v1' README.md README.pl.md README.uk.md && ! grep -qi 'first two hours' README.md && ! grep -q 'pierwsze dwie godziny' README.pl.md && ! grep -q 'перші дві години' README.uk.md && grep -q 'shifts, settings, additions' README.md && grep -q 'wszystkie trzy' README.pl.md && grep -q 'всі три' README.uk.md && ! grep -q 'not implemented' docs/ROADMAP.md && grep -q 'axum 0.7' docs/ROADMAP.md && grep -q 'GodzinyWyplaty\|1.3' docs/ROADMAP.md` → exit 0.

#### T-26 — P2 — `docs/BUILD.md`: working release command, AUTH_BASE_URL, checksum step
- **Sources:** BD-7, BD-9.
- **Files:** `docs/BUILD.md`.
- **Exact change:** §2 command → `JAVA_HOME=/path/to/jdk17 ./gradlew assembleRelease -PauthBaseUrl=https://<host>` and debug `./gradlew assembleDebug` (committed wrapper, Gradle 8.7); §4 note `scripts/build_all.sh` requires `JAVA_HOME` + `AUTH_BASE_URL` (example `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=/path/to/jdk17 ./scripts/build_all.sh`); note the host linker limitation (MSVC `link.exe` missing on this PC; Docker/GNU toolchain route) and that the script rewrites `dist/SHA256SUMS`; add a note that the local `dist/SHA256SUMS` was stale for 1.3.1 and how to regenerate (`cd dist && cp ../app/src/main/jniLibs/arm64-v8a/libgodziny_core.so libgodziny_core-arm64-1.3.1.so && sha256sum godzinywyplaty-1.3.1.apk libgodziny_core-arm64-1.3.1.so > SHA256SUMS`; `dist/` is git-ignored).
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && grep -q './gradlew assembleRelease -PauthBaseUrl=' docs/BUILD.md && ! grep -q '^JAVA_HOME=/path/to/jdk17 gradle assembleRelease$' docs/BUILD.md && grep -q 'AUTH_BASE_URL' docs/BUILD.md && grep -q 'SHA256SUMS' docs/BUILD.md && grep -q './gradlew assembleDebug' docs/BUILD.md` → exit 0.

#### T-27 — P2 — `scripts/build_all.sh`: keystore preflight, both-ABI schema guard, gradlew default (+ shell harness)
- **Sources:** BD-15, BD-7 (script part).
- **Files:** `scripts/build_all.sh`; new `scripts/test_build_all.sh`.
- **Exact change:**
  1. `GRADLE="${GRADLE:-$ROOT/gradlew}"` (fallback to `gradle` only if `$ROOT/gradlew` is not executable).
  2. Before any build: `[ -f "$ROOT/keystore.properties" ] || { echo "ERROR: keystore.properties missing (see docs/BUILD.md §3)" >&2; exit 1; }`.
  3. Replace the arm64-only guard with a loop over `arm64-v8a` and `x86_64`: each `SO` must exist; extract the field list once and fail if empty; fail when any field is missing from either `.so`.
  4. `scripts/test_build_all.sh` (regression test): builds a temp root (copy script; minimal `app/build.gradle` with `versionName "1.3.1"`; `core/src/rules.rs` with the two `rename = "..."` fields; `keystore.properties`; jniLibs `.so` fixtures; stub `cargo`/`gradle` on `PATH` that create the expected target outputs/APK and log args) and asserts: (a) missing `keystore.properties` → non-zero exit + message; (b) arm64 `.so` lacking a field → non-zero; (c) only x86_64 `.so` stale → non-zero (new both-ABI behaviour); (d) happy path → exit 0, `dist/godzinywyplaty-1.3.1.apk` + `dist/SHA256SUMS` created, gradle stub invoked as `$ROOT/gradlew` with `-PauthBaseUrl=...`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && bash -n scripts/build_all.sh scripts/test_build_all.sh && bash scripts/test_build_all.sh` → exits 0 with PASS lines.
- **Note:** a real end-to-end `build_all.sh` still cannot run on this PC (core cross-build link step); the harness is the host-runnable regression test.

#### T-28 — P2 — `scripts/release.sh`: curated notes, clean-tree + tag-on-HEAD preconditions, `--verify-tag` (+ shell harness)
- **Sources:** BD-14, BD-2 (process part only; re-tag/publish stays owner-gated).
- **Files:** `scripts/release.sh`; new `scripts/test_release.sh`.
- **Exact change:**
  1. Preflight before anything else: `[ -z "$(git -C "$ROOT" status --porcelain)" ] || { echo "ERROR: worktree is dirty" >&2; exit 1; }`; require tag `v$VERSION` to exist and point at HEAD: `[ "$(git -C "$ROOT" rev-parse -q --verify "refs/tags/$TAG^{commit}" 2>/dev/null)" = "$(git -C "$ROOT" rev-parse HEAD)" ] || { echo "ERROR: tag $TAG must exist on HEAD (push it first)" >&2; exit 1; }`.
  2. Notes: `NOTES="$ROOT/docs/RELEASE-$VERSION.md"`; if missing, fail with "missing curated release notes docs/RELEASE-$VERSION.md"; delete the `dist/RELEASE-$TAG.md` auto-generation block.
  3. Optional signing check when `apksigner` is on PATH: `apksigner verify "$APK" || fail`.
  4. `gh release create "$TAG" "$APK" --title "GodzinyWyplaty $VERSION" --notes-file "$NOTES" --generate-notes --verify-tag`.
  5. `scripts/test_release.sh`: temp git repo + fake `gh` recording args; asserts (a) missing `docs/RELEASE-1.3.1.md` → non-zero; (b) dirty tree → non-zero; (c) tag not on HEAD → non-zero; (d) happy path → exit 0 with stub gh receiving `--verify-tag`, `--notes-file <root>/docs/RELEASE-1.3.1.md`, title `GodzinyWyplaty 1.3.1`.
- **Verify:** `cd D:/Ai/projects/godzinywyplaty && bash -n scripts/release.sh scripts/test_release.sh && bash scripts/test_release.sh` → exit 0.
- **Note:** do **not** create/push tags or publish releases; BD-2 is owner-gated.

#### T-29 — P2 — `app/build.gradle`: release URL gate independent of task names, rejects blank/bad URLs
- **Sources:** BD-8.
- **Files:** `app/build.gradle`.
- **Exact change:**
  1. Remove the `authBaseUrl` block and `buildConfigField` from `defaultConfig` (lines 17-27).
  2. `buildTypes.debug`: `buildConfigField "String", "AUTH_BASE_URL", "\"http://10.0.2.2:8081\""`.
  3. `buildTypes.release`: `def releaseUrl = project.findProperty('authBaseUrl')?.toString()?.trim(); buildConfigField "String", "AUTH_BASE_URL", "\"${releaseUrl ?: ''}\""` (plus existing minify/signing logic).
  4. Top-level after `android { ... }`: `gradle.taskGraph.whenReady { graph -> def touchesRelease = graph.allTasks.any { it.name.toLowerCase().contains('release') }; if (touchesRelease) { def url = project.findProperty('authBaseUrl')?.toString()?.trim(); if (!url) throw new GradleException('Release builds require -PauthBaseUrl=<server base URL> — no production default (emulator 10.0.2.2 is debug-only)'); if (!(url.startsWith('https://') || url.startsWith('http://'))) throw new GradleException("Release -PauthBaseUrl must be an http(s) URL, got: $url") } }`.
- **Regression test (dry-run task-graph checks + suite):** `./gradlew :app:build --dry-run --no-daemon` without property → must fail with the message (task graph includes release tasks); `./gradlew :app:assembleRelease --dry-run --no-daemon -PauthBaseUrl=` → must fail; `./gradlew :app:assembleRelease --dry-run --no-daemon -PauthBaseUrl=not-a-url` → must fail with scheme message; `./gradlew :app:assembleDebug --dry-run --no-daemon` (no property) → must succeed; `./gradlew testDebugUnitTest --no-daemon` → green.
- **Verify:**
  ```bash
  cd D:/Ai/projects/godzinywyplaty && export JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17
  ./gradlew :app:build --dry-run --no-daemon > .tmp/gate-build.log 2>&1; test $? -ne 0 && grep -q "Release builds require -PauthBaseUrl" .tmp/gate-build.log \
  && ./gradlew :app:assembleRelease --dry-run --no-daemon -PauthBaseUrl= > .tmp/gate-empty.log 2>&1; test $? -ne 0 && grep -q "Release builds require -PauthBaseUrl" .tmp/gate-empty.log \
  && ./gradlew :app:assembleRelease --dry-run --no-daemon -PauthBaseUrl=not-a-url > .tmp/gate-scheme.log 2>&1; test $? -ne 0 && grep -q "must be an http(s) URL" .tmp/gate-scheme.log \
  && ./gradlew :app:assembleDebug --dry-run --no-daemon \
  && ./gradlew testDebugUnitTest --no-daemon
  ```
  (Each step must print PASS/exit 0; `.tmp/` is git-ignored.)

#### T-30 — P3 — `PROGRESS.md` frontmatter: stop pinning an ancestor commit
- **Sources:** BD-16.
- **Files:** `PROGRESS.md`.
- **Exact change:** frontmatter: `commit: "unpinned — see git log (frontmatter is session state, not a commit pointer)"`; `task: 2026-12-29 bug audit triage + fixes`; `updated: 2026-12-29`; keep `status: active`. Do not rewrite the append-only log body.
- **Regression check / verify:** `cd D:/Ai/projects/godzinywyplaty && ! awk 'NR<=12' PROGRESS.md | grep -q 'a3da940' && grep -q '^task: 2026-12-29' PROGRESS.md` → exit 0.

## 4. Owner-gated, by-design, not-a-bug, deferred

### OWNER-GATED (1)
| ID | Item | Why gated / what the owner must decide |
|---|---|---|
| BD-2 | GitHub tag `v1.3.1` points at `01612da` (versionCode 6 / 1.3.0), release commit `545de34` not in tag (local git verified). Published asset sha `bacc2cbe…` matches `dist/godzinywyplaty-1.3.1.apk`. | Re-pointing/re-tagging a published release or publishing a new version is a publishing action with GitHub write + public-url impact → owner decision only. This run does not create/push tags or releases. Process fix is T-28 (release.sh: tag-on-HEAD + `--verify-tag` + curated notes). |

### BY-DESIGN (4)
| ID | Item | Recorded evidence |
|---|---|---|
| CC-5 | PIT relief subtracted from the base before 12 % (`payroll.rs:217-221`). | Documented simplification (`engine.md:50,124-125`) and pinned by `pit_without_under_26_relief`; changing the law model alters every non-under-26 payslip → owner/product decision required. |
| SV-13 | Verify/reset codes only printed to server stdout (`dev_mail`, `handlers.rs:622-624`). | Owner decision "mail transport NOT enabled" (`PROGRESS.md:6,35`, G-V3). |
| AU-18 | "Nie mam konta?" link calls `onBack` (`AccountScreen.kt:416,303`). | Recorded by design in `PROGRESS.md:25` ("onLater back"); only the copy could be relabelled later. |
| BD-17 | Release network-security config allows cleartext to `192.168.0.109`. | Owner decision (`PROGRESS.md:34`) for the homelab LAN URL; shipped 1.3.1 host is HTTPS. |

### NOT-A-BUG (1)
| ID | Item | Evidence |
|---|---|---|
| BD-13 | `HANDOFF-miniapp-to-apk.md` claims accounts/server "not built", HEAD `c05753e`, v1.1.0, 24/7 tests. | Untracked and git-ignored (`.gitignore:18 HANDOFF-*.md`, `git ls-files --error-unmatch` fails). It is a local 1.1.0-era scratch handoff, not part of the repo history or a shipped artifact; nothing tracked to fix. |

### DEFERRED (21)
| ID | Why deferred (real, but not fixed now) | Follow-up |
|---|---|---|
| AC-10 / AU-11 | Widget refresh triggers + boot re-arm missing. No host-runnable regression test without adding Android-context test deps (Robolectric/instrumentation; new Gradle deps forbidden); widget placement blocked on the Niagara AVD. | Add `MonthWidget.refresh(context)` + call from `Repo` writes/`AppLocale`, re-arm in `BootReceiver`; verify on a launcher that allows placement. |
| AU-8 | Calc-error banner only on Home; propagating to Month/Payslip/Widget needs UI changes + verification with a forced stale `.so` on the emulator. Home already surfaces G-V11. | Pass `calcError` to Month/Payslip (reuse `home_calc_error`), show "—" in widget on error. |
| AU-9 | Hardcoded TalkBack/UI strings (`Paper.kt:452`, `WheelTimePicker.kt`, `Settings.kt:205`); localization polish; no host-runnable UI test; needs new/changed string resources. | Add `set_switch_on/off`, use existing `time_hours`/`time_minutes`, `set_lang_auto`. |
| AU-10 | Core `lines[].label` Polish-only in EN/UK/RU; needs kind→resource mapping ×4 locales; localization polish. | Map `Line.kind` to new `month_line_*` resources, fallback to `label` for `bonus`. |
| AU-12 | Account screen rotation resets non-secret state / cancels requests; S3 UX; ViewModel/Saver refactor without Compose test infra. | Hoist state to a ViewModel or Saver; keep passwords memory-only. |
| AU-14 | Wrong-code copy says "link expired"; `server_error`/`http_404` → "no internet"; S3 copy polish + 2 new string keys ×4 locales. | Add `acct_err_code`/`acct_err_server`, extend `AccountAuthUiTest.wireCodesMapToCopy`. |
| AU-15 | Dark cold start uses light `windowBackground`; S3 visual polish; needs `values-night/` + screenshot check. | Add `values-night/themes.xml` or set window background from themeMode before `super.onCreate`. |
| AU-16 | `SwipeToAddRow` tap does nothing though KDoc says it does; S3 discoverability; needs UI verification. | Add `.clickable` (or fix KDoc). |
| CC-2, CC-3, CC-6, CC-7, CC-8, CC-9 | Rust core runtime defects confirmed in source, but fixing them requires rebuilding `libgodziny_core.so` for arm64 + x86_64; host cross-build is blocked at the build-script link step (MSVC `link.exe` missing / GNU `link` shadow). CC-2/CC-3 are unreachable from the Android app (Kotlin trims breaks and sends no `breakMin`); CC-6..CC-9 are reachable only through raw FFI/sync-fed settings. | Rebuild `.so` on a host/CI with working NDK cross toolchain (aarch64-linux-android + x86_64-linux-android, NDK 26.3, 16 KB page flag from `core/.cargo/config.toml`), then fix+test via Docker core suite and re-run emulator night/break scenarios. |
| BD-10 | `core/.cargo/config.toml` hardcodes `C:/Users/Admin/.../ndk/...`; portability/username leak. Fix needs a portable linker template + verification on a host where the NDK cross-build actually runs (blocked here). | Ship `config.toml.example` with placeholder paths, untrack/gitignore the machine-specific file, document copy step in `docs/BUILD.md`. |
| SV-2 | Pull cursor can skip committed rows (nextval before commit; three autocommit reads; `next` folds doc seqs). Needs per-user advisory lock around push + single REPEATABLE READ pull transaction; deterministic interleaving test needs fault-injection hooks that do not exist; currently masked by SV-1's conflict-driven full replay. | After T-15: wrap push with `pg_advisory_xact_lock(hashtextextended(user::text,0))`, wrap pull in one REPEATABLE READ read-only tx and compute `next` from that snapshot; add concurrency tests (concurrent pushes + pull during push). |
| SV-7 | Per-IP limit trusts rightmost `X-Forwarded-For`; `reset/request` has no IP rule; `auth_attempts` never pruned. Fix is a deployment trust-boundary change (ConnectInfo/trusted-proxy allowlist, bind homelab port to loopback/Caddy). | Owner infrastructure change in `server/deploy/*` + axum `into_make_service_with_connect_info`; add per-IP reset rule and pruning. |
| SV-8 | Rate-limit check-then-insert race (bounded overshoot); S3 hardening; deterministic concurrency test hard. | Atomic insert-select per key with advisory lock/transaction; test with N concurrent `allow()`. |
| SV-11 | Axum `Json`/`Query` rejections are plain-text; `valid_email` weak; `weak_password` used for bad e-mail. Multi-handler contract-level change; low impact (client falls back to `http_4xx`); doc part of `too_many_shifts` handled in T-24. | Add rejection mapper to `ApiError`/`{"error","message"}`, tighten `valid_email`, add `invalid_email` code or keep documented. |
| SV-14 | sync/health tests silently pass without `DATABASE_URL`; test-harness policy (offline `cargo test` is documented as green; not a runtime bug). | Align on `#[ignore]` or panic when `DATABASE_URL` is unset; do together with CI setup. |

Also noted, not separately counted: the CORE half of CC-1 (accept `"own"` in `rules.rs`) is deferred for the same `.so`-rebuild reason; the APP half in T-1 fixes the user-facing behaviour with the shipped binary.

## 5. CORE / native library impact

- **No `libgodziny_core.so` rebuild is required for any item in this plan.**
  - CC-1 is fixed on the Kotlin wire side (T-1: send `"rate"` for the stored `"own"` setting). The existing `core/src/rules.rs:60` (`use_night_min_rate: self.night_base != "rate"`) and `rules::tests::parses_rates_into_fixed_point` pin that `"rate"` selects the own rate. Both packaged `.so` files (arm64 sha `f9985982b618dd18…`, x86_64 sha `b347440f5658be79…`) contain `nightBase`/`overtimeDayPercent`/`overtimeNightPercent`, so the shipped binaries accept the mapped wire value. T-14 adds a source-level core test proving `"rate"` pays 50.40 on the 8 h night fixture (26 tests total via Docker).
  - T-14 is **test-only** (`core/tests/fixture.rs`); it changes no runtime code and no `.so`.
- **Deferred CORE runtime fixes (CC-2, CC-3, CC-6, CC-7, CC-8, CC-9; plus accepting `"own"` in Rust)**: each changes `core/src/*.rs`, so it **needs rebuilt `libgodziny_core.so` for both `aarch64-linux-android` and `x86_64-linux-android`** (NDK 26.3.11579264 clang, `-Wl,-z,max-page-size=16384` from `core/.cargo/config.toml`), copied to `app/src/main/jniLibs/{arm64-v8a,x86_64}/`, then APK rebuilt. Verification would be Docker core tests (host `cargo test` still fails at link) + `scripts/build_all.sh` guard + emulator night/break scenarios. Not shippable on this host (cross-build blocked), hence DEFER.
- If a future host rebuilds `.so`: re-run the Android suite (T-14 + T-1's wire test are the cross-checks) and the emulator checks E3/E4/E5.

## 6. Emulator check list (post-fix smoke)

Setup (host, git-bash):
1. `cd D:/Ai/projects/godzinywyplaty && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew assembleDebug --no-daemon` → BUILD SUCCESSFUL.
2. `ADB="C:/Users/Admin/AppData/Local/Android/Sdk/platform-tools/adb.exe"; "$ADB" -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk`
3. `"$ADB" -s emulator-5554 logcat -c`; `"$ADB" -s emulator-5554 shell am start -W -n pl.godzinywyplaty/.MainActivity`
4. Record `PID=$("$ADB" -s emulator-5554 shell pidof pl.godzinywyplaty)`; at the end re-check the PID is alive and `"$ADB" -s emulator-5554 logcat -d -s AndroidRuntime:E | grep -i FATAL` returns nothing.

Steps (tap coordinates via `uiautomator dump` text/bounds or recorded tap coordinates; screenshots recommended):
- **E1 — cold start / core smoke:** Home renders current month with no error banner; totals plausible. Swipe "Dziś" row right → AddShift; preset `14–22` → Save → Home shows the shift and updated totals; Month tab lists it; tap it → edit end time → Save → totals follow; delete it → totals revert. (Same flow as `docs/test-report-emulator.md`.)
- **E2 — Back navigation & tabs (T-11):** from Home open Month → `adb shell input keyevent 4` → Home, PID unchanged; Home → Calendar → Back → Home; Calendar → day → "Dodaj zmianę" (Add) → Back → returns to Calendar (not launcher); Month → "Sprawdź pasek" → Payslip → Back → Month. On AddShift and Payslip the bottom tab bar is absent (`uiautomator dump` has no `nav_month`/`nav_settings` text); on Home/Month/Calendar/Settings it is present. Settings → Account → Back → Settings.
- **E3 — night supplement binding (T-2):** Settings → "Noc": "Dodatek nocny" shows `20` (was `100`); "Nadgodziny — noc, niedziela, święto" (Overtime card) shows `100`; the art. 151¹ helper text sits in the Overtime card. Change "Dodatek nocny" to `25`; leave and re-enter Settings → shows `25`, overtime-night still `100`. Add a 22:00–06:00 shift → Month "Wyn. godziny nocne" reflects 25 % (not unchanged 20 %), and overtime night bonus is unchanged.
- **E4 — night base own-rate (T-1 / CC-1):** Settings: rate `31,50`, minimum `27,3073`, "Podstawa dodatku" = "Własna"; clear/use a fresh month; add 22:00–06:00 shift → Month components: "Wyn. godziny nocne" = `50,40` (8 h × 31,50 × 20 %), not `43,69`. Switch base to "Minimalna" → recalculated night line `43,69`.
- **E5 — two shifts same date (T-1 / AC-2):** on one bookable date add `08:00–16:00` and `17:00–21:00`; Month shows worked `12,00 h` and overtime `4,00 h` (Home/Month overtime stat non-zero; before fix it was `0,00`).
- **E6 — unpaid break spill (T-1 / AC-5):** add `22:00–00:10`, break `30`, break-paid switch OFF; Month shows worked `1,67 h` (100 min), not `2,00 h`; night hours `1,67 h`.
- **E7 — plan overwrite (T-3):** Calendar → drag a multi-day range → PlanSheet → Apply; then repeat the same range with "Nadpisz zaplanowane" ON → Apply; calendar day detail for each date shows exactly one "planowana" row (no duplicates), Home "Następna zmiana" lists it once.
- **E8 — planned → worked (T-12, AU-6):** Calendar → tap a planned day → tap the planned row → Edit shift shows a "Zaplanowana" switch ON; flip OFF → Save → pill gone, Home hours include the shift; re-edit → switch ON → Save → pill returns, shift excluded from pay again.
- **E9 — payslip state on rotation (T-9):** Month → "Sprawdź pasek" → "Wpisz ręcznie" → type brutto `5564,43`, netto `4394,40`; rotate: `adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1` → form still shows the typed values and comparison card (not Idle); set `user_rotation 0` → values still there. If OCR is exercised, rotating after the result keeps the parsed values; rotating mid-scan returns to Idle without crash.
- **E10 — date/month rollover (T-10, conditional):** note Home month label; press Home (background app); if the AVD allows root date change (`adb root`, `adb shell su 0 date -s "2027-01-01 00:05:00"` or `adb shell date`), change the system date to the first day of the next month, resume the app → Home month/title/"next shift" recompute to the new month without restarting the activity; Calendar opens on the new month. If the image refuses date changes, mark "not executable on AVD; covered by DayClockTest" (non-blocking).
- **E11 — smoke hygiene:** Account screen opens (signed-out form renders, no crash); theme Auto→Dark and language PL→EN→PL still work; `pidof pl.godzinywyplaty` still returns the PID; logcat has no `FATAL EXCEPTION` and no `AndroidRuntime` crash.
- **E12 — known unverifiable on this AVD:** widget placement/refresh (Niagara launcher blocks adb widget flow — recorded in `docs/test-report-emulator.md:46,64`); server-dependent flows (sync/additions observable, verify/reset email token, account error copy) are covered by JVM/Rust tests, not the emulator smoke.

Acceptance for the smoke run: E1–E9, E11 pass; E10 passes or is recorded as not executable; zero FATAL logcat entries; app process alive.

## 7. Plan-changing facts, notes, open items

- **CC-1 is fixed APP-only**; the CORE area therefore has only one test-only item (T-14). All other CORE runtime findings are DEFERRED because the host cannot cross-build `libgodziny_core.so` (see §5).
- **BD-2 is OWNER-GATED**; only the release-script process fix (T-28) is planned, with a temp-repo shell harness; no tag/push/publish commands are in the plan.
- **`server/README.md` belongs to the SERVER area** (BD-3/BD-4 → T-22), not BUILD-DOCS; `docs/*.md`, root READMEs, `PROGRESS.md`, `app/build.gradle` belong to BUILD-DOCS.
- **Test DB:** `DATABASE_URL=postgres://gw:***@localhost:5433/gw` (compose user/db/password all `gw`); `server-db-1` is healthy.
- **Existing tests stay green:** T-1/T-2/T-3/T-5/T-6/T-7/T-8/T-9/T-10/T-11/T-13 add JVM tests only (no new Gradle deps); T-14 adds one Rust core test; T-15..T-21 add Rust server tests; T-27/T-28 add shell harnesses. No test file listed in the baseline may be deleted.
- **Doc cross-references:** T-16/T-24 must land together (refresh grace + reuse rule documented), T-21/T-24 together (`too_many_additions` documented), T-7/T-6 share `Repository.saveAdditions/saveShifts` signatures, T-4/T-5 share `AuthClient.kt`, T-3/T-11 share `AppNav.kt`.
- **Extra findings X-1..X-4** were not in any report; they are stale-doc issues confirmed during verification and are folded into T-24/T-25.
- **No background jobs or temp files were created** by this triage; only `docs/audit-2026-12-29/triage.md` and the handoff file were written; no git index changes.
