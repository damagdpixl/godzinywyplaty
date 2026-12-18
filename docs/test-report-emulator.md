# Emulator test report — 2026-12-16 run (bug hunt)

Device: AVD `niagara` (API 34, google_apis x86_64), debug APK `app-debug.apk` (rebuilt today).
Method: adb `input tap/swipe` + `uiautomator dump` text/bounds + screenshots
(`docs/screenshots/smoke-2026-12-16-*.png`). App data carried over from prior install on this AVD.

| Case (test-plan §3) | Result | Evidence |
|---|---|---|
| §1.1 core cargo test 25/25 | PASS (audit re-run 2026-12-16) | `reports/bugs-godziny-kazanok-2026-12-16.md` §1.1 |
| §1.3 gradle testDebugUnitTest 39 | **PASS 39/39, 0 failures** (first executed run — wrapper generated today, G-V6 fixed) | `app/build/test-results/testDebugUnitTest/*.xml` counted 2026-12-16 |
| §1.4 assembleDebug | PASS | `./gradlew assembleDebug` BUILD SUCCESSFUL |
| §3.1 cold start → Home | PASS | uiautomator dump: ЭТОТ МЕСЯЦ / К выплате, pid alive, no FATAL in logcat |
| §3.2 tabs | PASS | Today/Month/Calendar/Settings all switch (taps verified by dumps) |
| §3.3 theme Auto→Dark | PASS | dark render verified by screenshot vision read; no defects |
| §3.4 language RU→PL instant | PASS | UI re-rendered in Polish after PL tap, no restart (dump: POTRĄCENIA… DOSTĘPNOŚĆ…) |
| §3.5 add shift (preset 14–22) + save | PASS | Home: «16.12.2026 14:00–22:00 · 8 h», totals 5h→13h, brutto 157,50→409,50 zł |
| §3.5 edit shift (Month row) | PASS | «Редактирование смены» opens with 14:00–22:00 values |
| §3.5 delete shift | PASS | immediately removed, totals back to 5 h / 157,50 zł |
| §3.6 calendar day detail | PARTIAL | day select + detail («1 смена 14:00–22:00») verified; long-press plan drag NOT exercised |
| §3.7 month totals + payslip breakdown | PASS | СОСТАВЛЯЮЩИЕ/УДЕРЖАНИЯ breakdown renders; values recompute after add/delete |
| §3.8 widget | NOT VERIFIED | no widget placement attempted on emulator |
| §3.9 auth full loop | NOT RE-RUN | Account screen renders signed-in state from prior e2e data; live register→sync loop needs server+mail (G-V3); 1.3.0 dev e2e reports stand |
| §3.10 upgrade 1.2.1→1.3.0 | NOT VERIFIED | no 1.2.1 APK install run today |

Known issues confirmed today: G-V1 fixed in build config (release requires explicit
`-PauthBaseUrl`); G-V2 README corrected; dead `onSaveAdditions` wiring + duplicate
`io_error` label removed. G-V3 (codes to server log) and G-V4 (no account export) open.

## Run 2 addendum (2026-12-16, button hunt)

| Case | Result | Evidence |
|---|---|---|
| Custom wheels 22:00-06:00 + note + break toggle | PASS | Home NOCNE 8h, brutto +43,69 night allowance exact |
| Calendar day "Dodaj zmianę" | PASS | opens AddShift for day; header back returns |
| Long-press PlanSheet + weekday chips + drag range | PASS | resolve counts correct (skipped worked/planned); planned shifts created 18.12/21.12 |
| Planned shift edit/delete (G-V9 fix) | PASS | after fix: Calendar row opens edit, delete works |
| Month nav prev/next incl. year flip | PASS | Dec<->Jan 2027, Nov 2026 |
| Rate invalid input | PASS (survives) | "abc" stays with hint, no crash |
| Rate 40.00 -> totals | PASS | brutto 563,69 exact |
| Languages EN/UK/RU/PL instant | PASS | all relabel in place |
| Themes Auto/Jasn-Ciemn taps | PASS (no crash) | selection not exposed in semantics dump |
| Account Sync now, server off | PASS (graceful) | "Kopia wstrzymana - brak internetu" |
| Logout + empty-login validation | PASS | login form, inline email error |
| Delete all worked -> empty states | PASS | Home/Month 0,00 no crash |
| Reminder permission (G-V10 fix) | PASS | prompt on launch, granted=true in dumpsys |
| Widget placement (Niagara launcher) | BLOCKED | receiver registered; adb cannot drive Niagara widget flow |
| System Back on sub-screens (G-V8 suspected) | FAIL (minor) | exits app; header back works |


## Deploy round (2026-12-18) — homelab server, release APK

| Case | Result | Evidence |
|---|---|---|
| gw-server on homelab | PASS | `docker ps` gw-server Up; `GET http://192.168.0.109:8090/health` -> `{"ok":true,"db":true}` |
| Auth loop via API | PASS | register 202 -> verify 204 -> login 200 (access/refresh/user) |
| Release build with homelab URL | PASS | `assembleRelease -PauthBaseUrl=http://192.168.0.109:8090` BUILD SUCCESSFUL; apksigner DN CN=GodzinyWyplaty |
| APK really points at the homelab | PASS | dex contains `http://192.168.0.109:8090`, no `http://10.0.2.2:8081` |
| Cleartext policy | PASS (LAN only) | network_security_config allows 192.168.0.109 + 10.0.2.2 + localhost, all other hosts TLS-only |
| Login from the release APK | PASS | Account screen -> "Backup is on" |
| Push sync | PASS | PUT /sync 200; new shift 06:00-14:00 visible in the server DB (360..840) |
| Pull sync | PASS | server-side edit to 06:00-15:00 -> app Home shows 9 h, overtime 1 h, gross 330,75 |
| Login rate limit | OBSERVED | 5 tries per IP, the 6th -> 429; also trips from the UI after 5 bad passwords |
| Mail transport | NOT ENABLED (owner) | codes only in `docker logs gw-server`; G-V3 stays open for non-owner accounts |
| Widget placement | STILL BLOCKED | AVD launcher is Niagara; needs a real launcher |

## Upgrade round (2026-12-18) — 1.2.1 -> 1.3.0, and G-V11

| Case | Result | Evidence |
|---|---|---|
| 1.2.1 adds a shift (10:00-18:00, break 30 paid, note `UPGRADE-TEST-MARK`) | **FAIL (G-V11)** | shift saved correctly (`files/shifts.json`), but the payslip showed `HOURS 0 h`, gross 0,00 zl, netto 0,00 zl |
| Root cause | stale native lib | 1.2.1 APK ships `.so` sha `9990b8a8f517` (old `overtimeFirst2hPercent`), while its client sends `overtimeDayPercent`; Rust answers `{"error": ...}`, the client parsed it as zeroes |
| Upgrade 1.2.1 -> 1.3.0 in place (`adb install -r`, same key) | PASS | data kept (shift id, times, note), payslip became 8 h / gross 252,00 / netto 197,88 |
| Fix: native error is raised, not parsed as zeroes | PASS | APK with the stale `.so` now shows `Calculation error: bad request: missing field \`overtimeFirst2hPercent\`` on Home; the fixed build shows no banner and correct numbers |
| Fix: build guard (`scripts/build_all.sh`) | PASS | guard reports "would block" when a `core/src/*.rs` file is newer than the packaged `.so` |
| Regression test | PASS | `MonthResultParseTest` (2 cases); `./gradlew testDebugUnitTest` -> 41 tests, 0 failures (was 39) |
| Release-wide schema audit | 1 of 4 broken | v1.1.0 ok, v1.2.0 ok, **v1.2.1 broken (7 downloads)**, v1.3.0 ok |
| Calendar day cell -> day detail | PASS | tap 18.12 -> `18.12.2026`, `1 shift`, `10:00-18:00`, `8 h`, note `UPGRADE-TEST-MARK` (G-V9 in the release build) |
| Day-detail row -> Edit shift | PASS | opens Edit with the stored times, break 30 paid and the note |
| Edit shift -> Delete | PASS | shift removed from the UI; the row becomes a tombstone (`deleted:true` in shifts.json) so a pull cannot resurrect it; Calendar shows "Select a day to see its shifts.", Home back to 0 shifts / 0 h |
