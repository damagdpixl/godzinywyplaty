# App-core (Kotlin) bug audit — 2026-12-29

Read-only audit of the Kotlin app logic layer: `auth/*`, `data/*`, `core/*`, `NativeCalc.kt`,
`payslip/PayslipParser.kt`, `payslip/Reconcile.kt`, `notify/Reminder.kt`, `widget/MonthWidget.kt`,
`AppLocale.kt`, `MainActivity.kt`, plus every file under `app/src/test/**` and the UI/screens that
bind to those components (`AppNav`, `AccountScreen`, `Settings`, `Calendar`, `Month`, `Home`,
`AddShift`, `ScreenKit`). No source was edited.

Evidence run: `JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 ./gradlew testDebugUnitTest --no-daemon`
→ 10 suites, **41 tests, 0 failures, 0 errors**.

## Summary

| id | severity | file:line | one-line bug | confidence |
|---|---|---|---|---|
| AC-1 | S2 | `auth/AuthClient.kt:91-96` | Verify/reset code sends a bare 6-digit code when `pendingEmail` is lost (process death) → server `invalid_token` | VERIFIED |
| AC-2 | S2 | `core/MonthRequest.kt:112-125` | Two shifts on one date become two `days` entries, each with its own 8 h norm → overtime under-counted (and Saturday count doubled) | VERIFIED |
| AC-3 | S2 | `ui/screens/Settings.kt:105-109` | "Dodatek nocny" field writes `overtimeNightPercent` instead of `nightPercent` (`nightPercent` is uneditable) | VERIFIED |
| AC-4 | S3 | `ui/screens/Calendar.kt:277-278` + `core/PlanMath.kt:57-71` | "Overwrite planned" adds a new random-seeded id instead of replacing → duplicate planned shifts | VERIFIED |
| AC-5 | S3 | `core/MonthRequest.kt:102-109` | Unpaid break clamped to the last segment; overnight shift with post-midnight < break overstates worked time | VERIFIED |
| AC-6 | S3 | `payslip/PayslipParser.kt:181` | Next-line value fallback steals the amount of the following field's line | VERIFIED |
| AC-7 | S3 | `auth/AuthClient.kt:124-136,154-170` | `logout`/`deleteAccount`/`login` not serialized with `refresh`'s mutex → rotated tokens resurrect after wipe / clobber a new login | VERIFIED |
| AC-8 | S3 | `MainActivity.kt:47` (+ `ui/screens/AppNav.kt:101`) | `month` and `today` are `remember { now() }`; stale after resume across a date/month boundary | VERIFIED |
| AC-9 | S3 | `MainActivity.kt:48` + `data/Repo.kt:44-45,47-58` | Additions are not observable; synced bonuses/extras/deductions never reach `Calc` while the app is open | VERIFIED |
| AC-10 | S3 | `widget/MonthWidget.kt:25-28,72-78` | Widget never refreshed from app writes; midnight alarm not re-armed after reboot | VERIFIED* |
| AC-11 | S3 | `auth/SyncEngine.kt:71-79` + `data/Repo.kt:100-106` | Sync cursor advances even when `Repo` silently dropped the disk write | VERIFIED |
| AC-12 | S3 | `auth/AuthClient.kt:107-108,166-168` + `auth/TokenStore.kt:47-53` | Token save/load (Keystore + `commit()` fsync) runs on the Main dispatcher; `access` set before `tokens.save` | VERIFIED |
| AC-13 | S3 | `auth/SyncEngine.kt:46-54` | Whole sync round (JSON parse, file fsync, cursor commit) runs on the caller's Main dispatcher | VERIFIED |
| AC-14 | S3 | `data/Repo.kt:121-136` | Corrupt `additions.json` silently becomes empty (no quarantine) and is overwritten on the next save | VERIFIED |

\* AC-10: missing refresh triggers and missing boot re-arm are code facts (VERIFIED); the visible
"stale month after reboot" consequence depends on the launcher rebinding the widget (SUSPECTED).

---

## Findings

### AC-1 — Verify / reset-confirm cannot succeed after process death (bare code, no email)
- **Severity / confidence:** S2 / VERIFIED (code path read + server contract read)
- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:91-96` (`codeToken`),
  related `app/src/main/java/pl/godzinywyplaty/ui/screens/account/AccountScreen.kt:89-92`,
  server `server/src/auth/handlers.rs:599-605`.
- **What is wrong:** the server's `/auth/verify` and `/auth/reset/confirm` require
  `token = "<email>:<code>"` (`parse_code_token` does `rsplit_once(':')` and returns
  `TokenInvalid` if there is no `:`). `AuthSession.codeToken()` builds that from the in-memory
  `pendingEmail`, which is only set by `register()`/`resetRequest()` in the same process. When
  `pendingEmail` is null and state is `SignedOut`, it falls back to `code.trim()` — a bare
  6-digit code the server always rejects. `AccountScreen` persists `pendingEmail` and
  `resetStep` with `rememberSaveable`, so the "enter code" screens themselves survive process
  death, but the session-level `pendingEmail` does not.
- **Trigger → consequence:** register (or request a password reset), let Android kill the
  process while the code screen is open (or "Don't keep activities", low-memory kill), reopen
  the app from recents: the pending-verification / reset-code screen is restored, the user types
  the 6 digits, `verify()` / `resetConfirm()` sends `{"token":"123456"}` → `invalid_token`
  ("link is invalid" copy). The user cannot verify or finish the reset without re-registering /
  re-requesting a code. Also affects any flow that calls `verify`/`resetConfirm` on a fresh
  process (`AuthSession` constructor does not restore `pendingEmail`).
- **Suggested fix:** pass the email the user typed into `verify(email, code)` /
  `resetConfirm(email, code, password)` (the screen already holds it), or persist the pending
  email (non-secret) in prefs alongside the session; remove the bare-code fallback. Also clear
  `pendingEmail` on successful `verify`, `login`, `logout` and `resetConfirm`.
- **Regression test:** in `AuthClientTest`, build a client with no prior `register()` and call
  `verify("123456")` (or the new signature with email); assert the Wire captured body token is
  `"a@b.pl:123456"` and not `"123456"`.

### AC-2 — Multiple shifts on one calendar date get separate daily norms (overtime under-count)
- **Severity / confidence:** S2 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt:85-126` (per-shift loop;
  `byDay`/`days.put` at 111-125). Downstream: `core/src/schedule.rs:43-49`,
  `core/src/payroll.rs:132-158` (esp. 144-146, 149-157), contract `docs/engine.md:156`.
- **What is wrong:** `MonthRequest.build()` iterates shifts and emits one `days` element per
  shift per calendar date. Segments of two shifts that share a date are never merged into one
  day. Rust processes each `days` entry as a full day: `day.overtime(480)` applies the 8 h
  daily norm per entry, and `saturdays += 1` runs per entry. `docs/engine.md:156` states
  overtime is counted per calendar day.
- **Trigger → consequence:** add two shifts on one date, e.g. 08:00–16:00 and 17:00–21:00
  (12 h worked that day). The request contains two day entries (480 min and 240 min); each is
  ≤ 480, so the engine reports **0 overtime** instead of 4 h. Brutto/netto lose 4 h of overtime
  base plus the 50 % (or 100 % at night/Sunday/holiday) bonus. Two shifts on one Saturday make
  `hours.saturdays = 2` (shown on Home, `ui/screens/Home.kt:97`) — the flat is still paid once, so money is
  unaffected there. Night/Sunday/holiday minutes and total worked hours are unaffected.
- **Suggested fix:** after computing per-shift segments (and applying that shift's own unpaid
  break), merge all segments into a `Map<LocalDate, MutableList<segment>>` across shifts and
  emit exactly one `days` entry per date (`dow`/`holiday` from that date).
- **Regression test:** `MonthRequestTest` (new): build JSON for two shifts on the same date
  (8 h + 4 h) and assert `days` has one element for that date with both segments (total 720
  min) — and, if run against the core fixture, that it yields 4 h overtime. A pure JVM test can
  parse `MonthRequest.build(...)` with `org.json` (already a test dependency).

### AC-3 — "Dodatek nocny" setting writes the overtime-at-night percent, not `nightPercent`
- **Severity / confidence:** S2 / VERIFIED (file is a UI screen adjacent to `SettingsStore`/`Models`, listed for dedupe)
- **Where:** `app/src/main/java/pl/godzinywyplaty/ui/screens/Settings.kt:105-109` (night section);
  duplicate editor at `ui/screens/Settings.kt:121-125`; model default `core/Models.kt:53`;
  engine mapping `core/src/rules.rs:22,29-30,61,63`.
- **What is wrong:** in the "night" card, the `PercentField` labelled `set_night_percent`
  ("Dodatek nocny") is initialised from `settings.overtimeNightPercent` and commits
  `settings.copy(overtimeNightPercent = it)`. The overtime card already edits the same key
  (`set_ot_night`, line 121-125). `Settings.nightPercent` (default `"20"`, feeds `night_pct` →
  the night supplement line) has no editor anywhere.
- **Trigger → consequence:** user changes "Dodatek nocny" from 20 to 30 expecting the night
  supplement to change: the night line is still computed at 20 % (`night_percent` unchanged),
  while `overtimeNightPercent` silently drops from 100 to 30 — overtime-at-night bonus is paid
  at 30 % instead of 100 %. The wrong value is saved and synced.
- **Suggested fix:** use `initial = settings.nightPercent` and
  `onChange(settings.copy(nightPercent = it))` at 105-109; keep the art. 151¹ helper text with
  the overtime field, not here.
- **Regression test:** extract the field→setting mapping into a small pure function/table (or a
  Compose/Robolectric test): committing the night field sets `nightPercent` and leaves
  `overtimeNightPercent` unchanged.

### AC-4 — "Overwrite planned" duplicates planned shifts instead of replacing them
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/ui/screens/Calendar.kt:276-279` (random seed at
  277, `buildShifts` call at 278), `core/PlanMath.kt:47-50,57-71`; design `docs/plan-ui-v2.md:37`.
- **What is wrong:** `resolvePlan()` includes existing planned dates when
  `overwritePlanned = true` and counts `toOverwrite`, but returns no ids to replace.
  `buildShifts()` derives `id = "plan-$idSeed-$date"` from the seed, and `PlanSheet` generates a
  fresh `UUID` seed on every Apply (`ui/screens/Calendar.kt:277`). `Repo.saveShifts` upserts by id, so the
  new planned row is added beside the old one. The `buildShifts` doc comment (`core/PlanMath.kt:57`)
  claims ids are deterministic so re-planning replaces — they are not across applies.
- **Trigger → consequence:** apply a plan (e.g. Mon–Fri), reopen the planner over an overlapping
  range with "overwrite planned" on, apply again → every overlapped date keeps the old planned
  shift and gains a second one. Calendar day detail lists both, hours badges double, and a
  later edit/delete only touches one. Planned shifts are excluded from `Calc`, so pay is not
  affected, but the duplicates persist and sync to other devices.
- **Suggested fix:** make planned ids date-based (`"plan-$date"`) or have the apply path replace
  existing planned rows for the result dates (reuse the existing planned ids per date, or
  tombstone the old planned ids via `deleteShift` before `saveShifts`).
- **Regression test:** `PlanMathTest`: with an existing planned shift on Monday and
  `overwritePlanned = true`, the shifts built for that date must carry the existing id (or an
  apply against a fake repo must leave exactly one planned row per date). Also re-apply twice
  through `Calendar`'s code path and assert one row.

### AC-5 — Unpaid break is clamped to the last segment, so part of it is never deducted
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt:102-109`.
- **What is wrong:** for `paidBreak == false`, the break is subtracted only from the last
  segment and clamped with `maxOf(segStart, segEnd - breakMin)`. For an overnight shift the last
  segment is the minutes after midnight; if it is shorter than `breakMin`, the remaining break
  minutes are silently ignored instead of being taken from the earlier segment.
- **Trigger → consequence:** shift 22:00–00:10 (`startMin=1320`, `endMin=10`) with
  `breakMin=30`, `paidBreak=false`: segments are 1320–1440 and 0–10; the last becomes 0–0 and
  is dropped; 120 min are counted instead of the expected 100. Worked hours, night hours, base
  pay and overtime all come out high (only for shifts whose post-midnight part is shorter than
  the break).
- **Suggested fix:** iterate segments from the last one backwards, consuming `breakMin` until
  it is exhausted (drop empty segments, keep ranges non-negative).
- **Regression test:** build the JSON for the shift above and assert the sum of segment lengths
  is 100 (and the 10-minute segment disappears).

### AC-6 — Payslip parser's next-line fallback steals a value from the next field's line
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/payslip/PayslipParser.kt:173-195` (fallback at
  line 181); UI marks confidence < 0.8 at `payslip/PayslipScreen.kt:245`.
- **What is wrong:** when a label matches line *i* but no amount follows it on that line,
  `extract()` unconditionally runs `pick(lines[i + 1], kind)`. It does not check whether line
  *i+1* is itself another field's label line. The 0.55 confidence only marks the field as
  "worth checking"; the wrong value is still stored and used by `Reconcile`.
- **Trigger → consequence:** OCR output such as
  `Składka emerytalna` / `Składka rentowa 83,47` (label wrapped onto the next line, where the
  next line starts with another label): `EMERYTALNA` gets `83.47` from the rentowa line and
  `RENTOWA` also gets `83.47`. The form shows 83.47 in emerytalna (flagged weak), and
  `Reconcile.compare` reports a false 83.47 difference with a misleading cause. Same for any
  label line with no value on it followed by a labelled line that has one.
- **Suggested fix:** before falling back to `lines[i + 1]`, skip it if it matches any label in
  `SPECS` (or require the next line to look like a pure value / not contain a known label);
  keep the existing split-label and wrapped-value handling.
- **Regression test:** parse the two-line snippet above and assert `slip.emerytalna == null`
  and `slip.rentowa == "83.47"`; keep `PayslipParserTest.noisy OCR…` passing (its wrapped value
  has a number-only next line and must still parse at < 0.8 confidence).

### AC-7 — Logout / delete / login are not serialized with the refresh mutex
- **Severity / confidence:** S3 / VERIFIED (race)
- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:98-111` (login),
  `124-136` (logout), `139-142` (deleteAccount), `154-170` (refresh), `172-176` (wipe).
- **What is wrong:** `refresh()` runs under `gate` and rotates + `tokens.save()`s; `wipe()` and
  `login()` mutate `access`/tokens without taking `gate`. A `call()` that got a 401 can be
  inside `/auth/refresh` when `logout()` runs: logout posts the old refresh, then wipes;
  the refresh response can land after the wipe and execute `access = body.access;
  tokens.save(rotated)`. Similarly a slow refresh started before `login()` can overwrite the
  new account's tokens with the old account's rotated refresh.
- **Trigger → consequence:** tap Sync then Logout (or delete account) while a sync refresh is
  in flight on a slow link (20 s read timeout widens the window). After logout the store can
  still hold a refresh token and `access` is set while `_state` is `SignedOut` (UI shows signed
  out but requests are signed). On the next cold start `AuthSession` initialises
  `SignedIn(load().email)` from the resurrected (server-revoked) token, showing a signed-in
  account panel until the first sync 401 wipes it. The login race leaves the new account
  session with the old account's token on disk.
- **Suggested fix:** hold `gate` around logout's token read/wipe, `wipe()`, and login's
  `access`/`tokens.save`; or add a session epoch incremented by wipe/login and make `refresh`
  drop its result if the epoch changed while the HTTP call was in flight.
- **Regression test:** `AuthClientTest`: a Wire whose `/auth/refresh` blocks on a
  `CountDownLatch`; start `auth.call("GET","/me")` in `async` (returns 401 → enters refresh),
  call `auth.logout()` once refresh is in flight, release the latch; assert `store.value == null`
  and `state() == SignedOut`, and that a subsequent `call` does not send the rotated bearer.
  Add the analogous login-during-refresh case.

### AC-8 — Current month and today frozen at composition (stale after resume)
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/MainActivity.kt:47` (`remember { YearMonth.now() }`),
  `ui/screens/AppNav.kt:101` (`remember { LocalDate.now() }`); used at `ui/screens/AppNav.kt:103-114`.
- **What is wrong:** `month` is created once per composition in `setContent` and drives
  `Calc.month`, `monthShifts`, titles and the widget-independent screens; `today` is created
  once in `AppNav` and drives `nextShift`. Neither is refreshed when the activity resumes
  without being recreated.
- **Trigger → consequence:** open the app on 31 Dec, send it to background, reopen from recent
  apps on 1 Jan (process survived, no config change): Home and Month still show December and
  the December amount; "next shift" is still computed against 31 Dec so yesterday's shift is
  shown as next. Same class of bug for any resume on a later day. (`ui/screens/Home.kt:139` recomputes
  `LocalDate.now()` at composition, which can disagree with the remembered `month`.)
- **Suggested fix:** hold the date/month in a small state refreshed on `Lifecycle.Event.ON_RESUME`
  (e.g. `LifecycleResumeEffect` or a `produceState` keyed to resume), or compute them from a
  clock state that changes on resume; pass the clock in for tests.
- **Regression test:** extract a small `MonthClock`/date-provider state holder with a `refresh()`
  method and unit-test that a resume/refresh after a simulated date change yields the new month
  and day; a Compose test can assert the hero label changes after a lifecycle resume.

### AC-9 — Additions are not observable: synced bonuses never reach `Calc` while open
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/MainActivity.kt:48`,
  `data/Repo.kt:32,44-45,47-58`, `auth/SyncEngine.kt:125-134`; consumer `ui/screens/AppNav.kt:103-105`.
- **What is wrong:** `val additions = remember(shifts, month) { repo.additionsFor(month) }` is
  keyed only on `shifts` and `month`. `Repo.additionsByMonth` is a plain `HashMap` (not a
  `StateFlow`), and no UI code calls `saveAdditions`. The only writer is
  `SyncEngine.pullDocs → repo.saveAdditions`, which mutates the map with no observable signal.
  A pulled additions doc whose page contains no newer shift rows does not change `shifts`, so
  the remembered `additions` remains stale and `Calc.month` keeps computing without the new
  bonuses/extras/deductions.
- **Trigger → consequence:** device B adds a 163.64 bonus for the current month and syncs;
  device A opens Account → Sync now (pull applies the doc), returns to Home: brutto, netto and
  doWyplaty do not change; the Payslip reconciliation also runs against the old result. Stale
  until the process restarts or a shift edit changes the `shifts` key.
- **Suggested fix:** expose additions through the `Repository` as observable state (files:
  `Repository.kt`, `Repo.kt`, `SyncEngineTest.FakeRepo`) — e.g. a
  `MutableStateFlow<Map<YearMonth, MonthAdditions>>` or a version counter bumped by
  `saveAdditions` — and collect it in `MainActivity` instead of `remember(shifts, month)`.
- **Regression test:** with a fake repo exposing a version/StateFlow, assert
  `saveAdditions` (as called by `pullDocs`) increments/emits so a collector sees the new doc;
  in a Compose test assert the displayed amount updates after `syncNow` replaces additions.

### AC-10 — Widget never refreshed from app writes; midnight re-arm lost on reboot
- **Severity / confidence:** S3 / VERIFIED (missing triggers); reboot consequence SUSPECTED (launcher-dependent)
- **Where:** `app/src/main/java/pl/godzinywyplaty/widget/MonthWidget.kt:25-28` (onUpdate),
  `36-42` (onReceive), `72-78` (scheduleMidnight / `AlarmManager.set` at 77);
  `notify/Reminder.kt:83-85` (BootReceiver); `app/src/main/res/xml/widget_info.xml` (`updatePeriodMillis="0"`).
- **What is wrong:** the widget is refreshed only when the launcher calls `onUpdate`, when its
  own `ACTION_DATE_CHANGED` alarm fires, or on enable. Nothing in the app calls
  `AppWidgetManager.updateAppWidget` or broadcasts `APPWIDGET_UPDATE` — a repo-wide grep finds
  `AppWidgetManager` only in `MonthWidget.kt`, and `Repo.write`/`saveSettings`
  (`data/Repo.kt:85-106`) never touch the widget; `updatePeriodMillis` is 0. `scheduleMidnight`
  uses `AlarmManager.set(RTC, …)`, which does not survive reboot, and `BootReceiver` re-arms
  only `Reminder.ensureScheduled` — the widget's midnight alarm is never restored.
- **Trigger → consequence:** (a) add/edit/delete a shift or change the rate in Settings, go to
  the home screen: the widget still shows the old netto, typically until the next midnight
  alarm or a launcher rebind. (b) Reboot the phone (or force-stop the app, which also cancels
  alarms): the 00:00 refresh is gone; if the month rolls over before the launcher happens to
  rebind the widget, it keeps showing the previous month's name and amount (exact duration
  depends on the launcher — hence SUSPECTED for this sub-path).
- **Suggested fix:** add `MonthWidget.refresh(context)` (updateAppWidget for all widget ids)
  and call it after successful repo writes or from `MainActivity` on `shifts`/`settings`
  changes (`LaunchedEffect(shifts, settings)`); make `scheduleMidnight` internal and call it
  from `BootReceiver` alongside the reminder.
- **Regression test:** Robolectric/instrumented: `Repo.saveShift` triggers a widget update
  intent; `BootReceiver.onReceive` arms both the reminder and the widget midnight alarm.

### AC-11 — Sync cursor advances even when `Repo` silently dropped the disk write
- **Severity / confidence:** S3 / VERIFIED (code path; trigger needs a disk-write failure)
- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:71-79` (and comment 33-35),
  `data/Repo.kt:93-106` (`write`), `47-58` (`saveAdditions`), `data/ShiftStore.kt:88-98`.
- **What is wrong:** `Repository.saveShifts` / `saveAdditions` return `Unit`. `Repo.write()`
  calls `shiftStore.save(sorted)`, which returns `false` on any write/fsync/rename failure
  (`writeAtomic` catches everything), and then `Repo` simply leaves `all`/`_shifts` unchanged
  without throwing. `saveAdditions` likewise ignores `writeAdditions(...) == false`. `SyncEngine`
  cannot tell the write failed: it updates `known`, calls `cursor.save(since)` and proceeds to
  the next page.
- **Trigger → consequence:** disk full or an I/O error during a pull page: the rows are not
  persisted, memory is unchanged, but the cursor is saved past them, so normal syncs (`since =
  cursor`) never fetch those server rows again. The shifts silently stay missing on the device
  (recoverable only via a conflict-triggered replay from 0, reinstall, or another device).
  Same for a pulled additions document. Contradicts the invariant stated at `auth/SyncEngine.kt:34`
  and `79` ("rows are on disk by now, so the page cannot be skipped").
- **Suggested fix:** change `saveShifts` and `saveAdditions` to return `Boolean` (or throw on
  failure); in `SyncEngine`, only `cursor.save(since)` and update `known` when the write
  succeeded — otherwise return/fail the sync leaving the cursor at the previous page so the
  next sync retries the page.
- **Regression test:** extend `SyncEngineTest.FakeRepo` with a `failNextWrite` flag; make
  `saveShifts` return false; assert `syncNow()` fails (or returns without advancing) and the
  cursor stays at the old value, so the next `syncNow` requests the same `since` again.

### AC-12 — Token persistence (Keystore + `commit()` fsync) runs on the Main thread
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/AuthClient.kt:107-108,154-169`,
  `auth/TokenStore.kt:33-53,59-71`, callers `ui/screens/account/AccountScreen.kt:81,109,187-188`.
- **What is wrong:** `AccountScreen` runs auth and sync inside `rememberCoroutineScope()`
  (Main dispatcher). `AuthApi.request` switches to `Dispatchers.IO` only around the HTTP call;
  everything after the suspension resumes on Main, including `tokens.save(...)` (Keystore
  AES-GCM encrypt, first-use key generation in `TokenStore.key()`, and
  `prefs.edit()…commit()` synchronous fsync) and `tokens.load()` (Keystore decrypt) inside
  `refresh()`/`AuthSession` construction. `TokenStore.load`'s catch path also calls
  `clear()` → `commit()` on Main. In `login()`, `access = body.getString("access")` (107) runs
  before `tokens.save(...)` (108).
- **Trigger → consequence:** first login, every token rotation during a sync, and cold-start
  session restore perform Keystore + disk fsync on the UI thread (jank; StrictMode
  disk-write/keystore violations; ANR risk on slow storage or slow Keystore). If `save` throws
  (Keystore key invalidated), `attempt()` returns `io_error` while `access` already holds a
  valid bearer and `_state` stays `SignedOut` — a half-signed-in session.
- **Suggested fix:** wrap token-store calls in `withContext(Dispatchers.IO)` inside
  `AuthSession` (`login`, `refresh`, `logout`, `deleteAccount`, and the constructor load if
  kept), and assign `access` only after `tokens.save` succeeds (or save first, then publish
  `access` and `_state`).
- **Regression test:** `AuthClientTest`: fake `TokenStorage` records the executing thread;
  run `login()` / a 401-refresh from `Dispatchers.Main` (kotlinx-coroutines-test `setMain` or
  a supplied dispatcher) and assert `save()` was not called on the main thread; make `save`
  throw and assert `access` is not used for a following call.

### AC-13 — `SyncEngine.syncNow()` runs the whole round on the caller's (Main) dispatcher
- **Severity / confidence:** S3 / VERIFIED
- **Where:** `app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:46-83`;
  caller `ui/screens/account/AccountScreen.kt:183-197` (`scope.launch { … engine.syncNow() }`).
- **What is wrong:** `syncNow()`/`round()` never switches dispatcher. Only `AuthApi.request`
  is IO-bound. JSON parsing of push/pull bodies, `mergeRows`, `repo.saveShifts`
  (`writeAtomic` + `fd.sync()`), `pullDocs` → `saveAdditions`/`saveSettings`, and
  `PrefsCursor.save` (`commit()`) all execute on the caller's dispatcher — Main when triggered
  from the Account screen.
- **Trigger → consequence:** pulling a large history or a slow flash write freezes the UI for
  the duration of the sync (file fsync on the main thread); a big pull can ANR.
- **Suggested fix:** `suspend fun syncNow(): Result<SyncReport> = … withContext(Dispatchers.IO) { round() } …`
  so the entire round (HTTP via AuthApi's own IO switch is fine) runs off Main.
- **Regression test:** FakeRepo records `Thread.currentThread().name` in `allShifts`/
  `saveShifts`; call `syncNow()` from a Main-dispatcher test scope and assert the repo was
  touched off the main thread.

### AC-14 — Corrupt `additions.json` is silently emptied (no quarantine) and overwritten
- **Severity / confidence:** S3 / VERIFIED (code path; trigger needs a corrupt/unreadable file)
- **Where:** `app/src/main/java/pl/godzinywyplaty/data/Repo.kt:121-136` (line 123).
- **What is wrong:** `loadAdditions()` does
  `runCatching { JSONObject(file.readText()) }.getOrNull() ?: return out`. Any parse or read
  failure yields an empty map with no backup of the file. `ShiftStore.load` handles the same
  case by quarantining `shifts.json` to `shifts.json.bad` (`data/ShiftStore.kt:24-27,72-78`) and
  has a regression test; `additions.json` does not. The next `saveAdditions`/`writeAdditions`
  (local edit or a pulled doc) rewrites the file with only the months currently in memory.
- **Trigger → consequence:** `additions.json` is corrupted, truncated or temporarily unreadable
  (disk issue, manual edit, interrupted copy): the app starts with every month's
  bonuses/extras/deductions empty; the first write replaces the file, permanently losing the
  other months locally (only a newer server doc, if one exists, can restore them).
- **Suggested fix:** reuse a quarantine helper (`additions.json` → `additions.json.bad`) before
  returning the empty map, as `ShiftStore` does; optionally try per-month recovery.
- **Regression test:** extend `AdditionsStoreTest`: write corrupt text, call `loadAdditions`,
  assert it returns empty and the file was renamed to `additions.json.bad`; a subsequent
  `writeAdditions` leaves `.bad` intact.

---

## Already-fixed items — completeness check (not re-reported)

- **G-V11 (`MonthResult.parse` raises on native error):** present at `core/Models.kt:44-47`
  (`optString("error")` non-blank → `throw CalcError`); covered by
  `core/MonthResultParseTest.kt` (2 tests, pass). App path is complete: `ui/screens/AppNav.kt:102-107`
  wraps `Calc.month` in `runCatching`, keeps `calcError`, and `ui/screens/Home.kt:50-56` shows it; the
  payslip screen uses the same `result`. Residual note: `widget/MonthWidget.kt:47-59` catches the
  error and shows `0,00 zł` — a widget cannot show a banner, treated as an acceptable fallback
  rather than re-reported.
- **G-V9 (planned-shift edit/delete):** present: `ui/screens/Calendar.kt:115-166` lists the selected
  day's shifts including planned ones (pill at 151) with `onEditShift(shift)` at 137;
  `ui/screens/AppNav.kt:157-170` passes `initial = shifts.firstOrNull { it.id == editId }` and
  `onDelete = onDeleteShift`; `Repo.deleteShift` (`data/Repo.kt:78-83`) writes a tombstone. Month
  screen deliberately hides planned shifts (`ui/screens/AppNav.kt:148`). Completeness holds. (The
  overwrite-duplication issue is AC-4, a separate defect.)
- **G-V10 (`POST_NOTIFICATIONS` request):** present: `MainActivity.kt:34-37` requests the
  permission when not granted; `notify/Reminder.kt:60-62` returns early unless granted;
  `AndroidManifest.xml` declares `POST_NOTIFICATIONS`. Complete.

## Checked clean (inspected, no finding)

- `auth/AuthApi.kt` — HttpURLConnection timeouts 10 s connect / 20 s read match the contract;
  error stream read for ≥ 400; `disconnect()` in `finally`; all HTTP on `Dispatchers.IO`;
  `AuthException` code/message fallbacks; body only written when non-null with JSON content type.
- `auth/TokenStore.kt` (crypto/format) — `iv||ciphertext` with 12-byte GCM IV and 128-bit tag,
  AES-256-GCM key in AndroidKeyStore; corrupt blob/short blob/keystore reset caught →
  `clear()` + `null`, never a crash; access token never on disk. Threading is AC-12.
- `auth/AuthClient.kt` (single-flight refresh) — three concurrent 401s share one refresh,
  exactly one retry, 401 from `/auth/refresh` wipes tokens + SignedOut, 5xx keeps tokens and
  session; cancellation rethrown; covered by `AuthClientTest` (4 tests, pass). (Code-email loss
  is AC-1, races AC-7, main-thread AC-12.)
- `auth/SyncEngine.kt` (merge/cursor logic) — push-before-pull; `mergeRows` strictly-newer
  server row wins and a tie keeps local (matches `docs/sync-contract.md` client rule 3 and
  `equalTimestampKeepsLocalRow`); conflict replay from `since = 0`; cursor advanced per page
  after shifts + docs; page size 500, max 50; settings/additions whole-document LWW with stamp
  guard; `YearMonth.parse` guarded; malformed rows skipped; covered by `SyncEngineTest`
  (8 tests, pass). (Silent write failure is AC-11, dispatcher AC-13.)
- `core/Models.kt` — `Money.zl` thousands grouping (incl. negative amounts), `hours`
  `stripTrailingZeros`, `parseInput` comma/space/NBSP tolerance and non-negative check;
  `MonthResult` defaults; `CalcError`. No bug.
- `core/MonthRequest.kt` (apart from AC-2/AC-5) — 22:00–06:00 splits into 1320–1440 + 0–360;
  `dow` (1–7) and holiday computed per calendar segment; planned shifts and other months
  filtered; settings keys match `core/src/rules.rs` (`overtimeDayPercent`,
  `overtimeNightPercent`, `nightPercent`, …); extras `inBrutto`/`inNetto` mapped; paid break
  left untouched. `startMin == endMin` being treated as 24 h (`Shift.overnight = endMin <=
  startMin`, `core/Models.kt:25`, mirrored by `ScreenKit.shiftMinutes`) looks deliberate; noted as
  a design judgement, not a bug.
- `core/PlanMath.kt` (apart from AC-4) — weeks ≤ 0 plans nothing, clamp to 8, dates before
  today skipped, worked days never taken, planned days skipped unless overwrite, unique sorted
  dates; `PlanMathTest` (8 tests, pass).
- `NativeCalc.kt` — tiny JNI surface; `System.loadLibrary`; `Calc.month` callers wrap in
  `runCatching` (`ui/screens/AppNav.kt:103-105`, `widget/MonthWidget.kt:47-55`), so a missing/stale `.so` does
  not crash.
- `payslip/Reconcile.kt` — compares only fields present on the slip; overtime hours =
  `overtime50 + overtime100`; multisport sourced from app deductions (case-insensitive);
  cause selection has no cycle; MAJOR only above 10 zł; deltas via BigDecimal; hours-only
  differences cap at MINOR; `ReconcileTest` (3 tests, pass). No independent bug; depends on
  parser values (AC-6).
- `payslip/PayslipParser.kt` (apart from AC-6) — `AMOUNT`/`toDecimal` handle space/NBSP/dot
  thousands, comma/dot decimals (1–2 dp), 3-digit groups that are not decimals, negatives;
  percent column skipped; split label over two lines; weak confidences surfaced; MULTISPORT
  minus stripped; `looksLikePayslip` HINTS ≥ 2; `lowercase()` is locale-invariant; covered by
  `PayslipParserTest` (4 tests, pass).
- `notify/Reminder.kt` — inexact repeating alarm needs no `SCHEDULE_EXACT_ALARM` on Android
  13/14 (targetSdk 34); 19:30 rollover correct (`!next.isAfter(now)`); same PendingIntent
  (requestCode 1, `FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE`) keeps scheduling idempotent; channel
  created on every call (idempotent); `POST_NOTIFICATIONS` check in receiver; `BOOT_COMPLETED`
  re-arm present, permission + receiver declared in manifest with `exported="false"` (system
  protected broadcasts still reach non-exported manifest receivers; same pattern as
  WorkManager's `RescheduleReceiver`); no reminder on/off setting exists, so unconditional
  re-arm is consistent.
- `widget/MonthWidget.kt` (build logic) — `YearMonth.now()` evaluated at build time, so the
  computed month is correct whenever it runs; `Calc` failure caught; click opens `MainActivity`.
  (Refresh triggers are AC-10.)
- `AppLocale.kt` — supported tags match `res/xml/locales_config.xml` (pl/en/uk/ru); unsupported
  or "system" clears the override; guarded by equality so no recreate loop.
- `MainActivity.kt` — palette seeded before first frame from `themeMode`, system bars follow
  theme, reduce-motion OR system animator scale off, language applied on settings change;
  permission request path. (State staleness is AC-8/AC-9.)
- `data/ShiftStore.kt` — corrupt JSON quarantined to `.bad` and kept; atomic tmp + `fd.sync()`
  + rename; legacy unstamped rows load; tombstones/stamps round-trip; `ShiftStoreTest`
  (4 tests, pass). Minor notes only: `IOException` on read returns empty without quarantine,
  and the legacy id fallback `"${date}T${startMin}"` can collide for two id-less rows with the
  same date/start (only pre-id files).
- `data/SettingsStore.kt` — payload vs stamp kept in separate keys, unknown keys ignored,
  missing keys fall back to `Settings()` defaults, holiday set parse tolerant, pre-sync stamp
  seeding; round-trips `Settings` fields including the older `overtimeFirst2hPercent` /
  `overtimeBeyondPercent` aliases. Minor note: `save()` uses `apply()` (async) while `Repo`
  claims disk-before-memory; tiny loss window on hard kill, not reported as a finding.
- `data/Repo.kt` (apart from AC-9/AC-11/AC-14) — shift writes update memory only after the
  file save succeeds; upsert by id; tombstone on delete; `docStamp` keeps a newer pulled stamp
  and gives local edits `now` (`DocStampTest` 2 tests); single writer enforced via `Repo.get`
  (only `Repo.get` constructs `Repo`).
- `data/Repository.kt` — interface defaults; `allShifts` default for fakes.
- UI binding code read for logic: `AccountScreen.kt` (busy guard, resume state, error code
  mapping, `outcome` cancellation), `AppNav.kt` (calc error surfacing, edit/delete wiring),
  `Month.kt`, `Home.kt`, `Calendar.kt`, `AddShift.kt`, `Settings.kt`, `ScreenKit.kt`
  (`Money.parseInput` canonical values committed; `shiftMinutes` 24 h wrap; `nightMinutes`
  documents the default-window shortcut), `PayslipScreen.kt` (weak-field flag).
- `app/src/test/**` — all 11 test files read; 41 tests / 10 suites pass on the run above.

## Notes / non-blocking observations

- **Account switching (design boundary):** `PrefsCursor` (`gw_sync`) and local shifts are kept
  across logout (deliberate: "local shifts are never touched", `auth/AuthClient.kt:138`), so logging
  in as a *different* account on the same device pushes the previous account's shifts to the
  new account and the old cursor skips the new account's rows older than the previous cursor.
  Consistent with the stated design, but worth knowing.
- **G-V11 residual on widget:** `MonthWidget` shows `0,00 zł` when `Calc.month` fails (see
  above).
- **`SettingsStore.save` uses `apply()`:** see checked-clean note.
