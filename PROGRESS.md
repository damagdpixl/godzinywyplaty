---
project: godzinywyplaty
task: 1.3.0 accounts/sync + bug hunt (auth URL, dead wiring, emulator smoke)
harness: hermes
status: active
next: "Decide production server host for AUTH_BASE_URL (release builds now fail without -PauthBaseUrl by design); codes-to-log (G-V3) blocks non-owner accounts until mail transport exists. Full auth loop + widget + upgrade path still unverified — see docs/test-report-emulator.md."
updated: 2026-12-17
commit: "bug-hunt 2026-12-16 fixes committed in one commit: build.gradle guard, README G-V2, dead wiring, G-V9 calendar edit, G-V10 notification permission, gradle wrapper, emulator evidence (this commit)"
---

# Progress log — GodzinyWyplaty

Append-only. One line per event: date, harness, what changed, evidence.
Evidence = command + exit/count, commit hash, or file path.

- 2026-11-29 [hermes] DONE — 1.3.0 shipped (optional email+password accounts, token vault, manual shift/settings sync, server + deploy kit); evidence: git log `a4b0b1b`, `docs/e2e-auth-sync{,-2}-report.md`.
- 2026-12-16 [hermes] AUDIT — bug audit (G-V1..V6 verified, G-S1..S5 suspected); evidence: `D:/Ai/reports/bugs-godziny-kazanok-2026-12-16.md` §1.
- 2026-12-16 [hermes] DONE — Gradle wrapper generated (G-V6): `gradle wrapper --gradle-version 8.7` exit 0; `./gradlew testDebugUnitTest` BUILD SUCCESSFUL, **39 tests, 0 failures** (XML count from `app/build/test-results/testDebugUnitTest/`).
- 2026-12-16 [hermes] FIX — G-V1 release auth URL: release builds without `-PauthBaseUrl` now fail fast with a clear GradleException (emulator `10.0.2.2` stays debug-only default); `app/build.gradle` defaultConfig. Debug build unaffected (assembleDebug OK).
- 2026-12-16 [hermes] FIX — G-V2 README sync scope corrected (syncs shifts + settings + additions, matching SyncEngine/server code).
- 2026-12-16 [hermes] FIX — dead wiring removed: `onSaveAdditions` param/lambda (no UI edits MonthAdditions anywhere — additions are sync-delivered read-only; manual additions entry is a missing feature, not a bug) + duplicate `"io_error"` label in AccountScreen `errorRes` when-branch. Both were the only two Kotlin warnings in compileDebugKotlin.
- 2026-12-16 [hermes] DONE — emulator smoke (AVD niagara, API 34, debug APK): cold start Home OK; Month payslip breakdown renders (+recalc after add: brutto 409.50/net 321.56 for 13h); Calendar grid + day detail OK; Settings theme dark renders clean; language PL switch applies instantly, no restart; add-shift via swipe on date card + preset 14–22 saves (Home shows next shift, totals 5h→13h); edit via Month row opens «Редактирование смены» with values; delete returns totals to 5h/157.50; Account screen renders signed-in state from prior e2e data. Evidence: `docs/test-report-emulator.md`, screenshots `docs/screenshots/smoke-2026-12-16-*.png`.
- 2026-12-16 [hermes] NOT VERIFIED — widget (G-S1), upgrade 1.2.1→1.3.0 data survival (§3.10), full auth loop against live server (G-V3 codes-to-log still blocks non-owner use), calendar long-press plan drag, evening reminder delivery, payslip OCR on real paper. Docker server tests: pending in bug-hunt report.
- 2026-12-16 [hermes] DONE — server tests in Docker (rust:1.89-bookworm + postgres:16, DATABASE_URL): auth 6/6 PASS, sync 9/9 PASS, health 1/1 PASS. Toolchain window: 1.82 too old (edition2024 deps), latest broken (sqlx 0.7.4 inference break #148922), 1.87 too old (lockfile MSRV 1.88–1.89), 1.89 works. Dockerfile pins rust:1.99-slim = broken prod build until sqlx bump or pin ≤1.89 (G-V7, owner decision). Evidence: `D:/Ai/reports/bug-hunt-2026-12-16.md`.
- 2026-12-16 [hermes] DONE (run2 button hunt) — custom wheel night shift 22:00-06:00 + note + paid-break toggle verified; night math exact (8h, +43,69 zl = 20% min wage). Calendar: day add, long-press PlanSheet (drag range resolve correct, skipped worked/planned counted), month nav both ways. Settings: invalid rate survives with hint, valid 40.00 recomputes brutto 563,69 exact; languages EN/UK/RU/PL instant. Account: sync-without-server graceful pause text; logout -> login form; empty-login validation; "Nie mam konta?" = onLater back (by design). Empty states after deleting all worked shifts render clean.
- 2026-12-16 [hermes] FIX G-V9 — planned shifts were undeletable: Month filters !planned, Calendar day rows had no click. Fix: Calendar day-detail rows clickable -> onEditShift (same openAdd path; AddShift preserves planned flag). Verified on emulator: planned 18.12 opened in edit, deleted, day empty, Home next rolled to 21.12. BUILD SUCCESSFUL.
- 2026-12-16 [hermes] FIX G-V10 — evening reminder dead on Android 13+: targetSdk 34, POST_NOTIFICATIONS never requested anywhere, receiver silently returns. Fix: request permission in MainActivity.onCreate (minSdk 33). Verified: system dialog on launch, Allow -> dumpsys granted=true. Alarm 19:30 RTC_WAKEUP was already scheduled correctly.
- 2026-12-16 [hermes] SUSPECTED G-V8 — system Back on sub-screens (AddShift/Account/Settings) exits the app instead of returning (no BackHandler; header arrows work). Low severity, not fixed.
- 2026-12-16 [hermes] BLOCKED — widget placement: AVD launcher is Niagara; adb long-press does not open its widget flow. MonthWidget receiver registered (dumpsys). Manual step on real launcher needed.
- 2026-12-17 [hermes] COMMIT — all bug-hunt changes committed to master (G-V1 release auth gate, G-V9 calendar edit rows, G-V10 POST_NOTIFICATIONS, dead wiring, README G-V2, gradle wrapper 8.7, emulator evidence docs/test-report-emulator.md + screenshots); scratch root `win.xml` adb dump deleted (duplicate of tracked docs/screenshots/ui.xml); evidence: this commit in git log. Not pushed. G-V7 prod Dockerfile (rust:1.99-slim vs sqlx) still owner-gated.
