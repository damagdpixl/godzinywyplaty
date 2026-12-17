# Full emulator/device test plan — GodzinyWyplaty 1.3.0

Devices on this host:
- **Pixel 7** (`29071FDH200048`), Android 17, arm64-v8a → release APK (arm64-only).
- **Emulator** (`emulator-5554`), Android 14, x86_64 → debug APK (all ABIs).
- Auth server: `http://localhost:8081` on the host, reachable from the emulator as `10.0.2.2:8081`.

## 1. Static and unit (host)

| # | command | pass |
|---|---|---|
| 1.1 | `cargo test` in `core/` | 25/25 |
| 1.2 | `cargo clippy --all-targets -- -D warnings` | no warnings |
| 1.3 | `gradle testDebugUnitTest` | 39/39 |
| 1.4 | `gradle assembleDebug` | BUILD SUCCESSFUL |
| 1.5 | `gradle assembleRelease` + `apksigner verify` | signed, versionCode 6 |

## 2. Install matrix

- Pixel 7: `adb -s 29071FDH200048 install -r dist/godzinywyplaty-1.3.0.apk`.
- Emulator: `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk`.

## 3. UI flows (each: screenshot + no FATAL in logcat)

1. Cold start to Home, no crash, no blank frame.
2. Bottom tabs: Today / Month / Calendar / Settings, island follows, labels fit.
3. Theme: Auto → Jasny → Ciemny, system bars follow, borders dim, no pure white.
4. Language: PL → EN → UK → RU, no restart, strings switch.
5. Add shift: wheel start/end, presets, paid-break switch, save; reopen and edit; delete.
6. Calendar: long-press + drag Mon–Sat, sheet shows 6 shifts, apply, dashed planned days; conflict with a worked day is skipped.
7. Month: empty state and one-shift totals; payslip screen opens.
21. Settings: switches (paid break, PIT under 26, reduce motion), theme segmented, account section present.
8. Widget: add month widget to the launcher, it renders the current month.
9. Auth (emulator, local server): register → code from server log → verify → login → add shift → Synchronizuj teraz → DB row exists → logout → delete account (local shifts stay).
10. Upgrade path (Pixel 7): install 1.2.1, add a shift, install 1.3.0 over it, confirm the shift and settings survive.

## 4. Evidence

- Screenshots: `docs/screenshots/test-<step>.png`.
- Logcat: `adb logcat -d -t 500` filtered for `FATAL|ANR|godzinywyplaty` after each flow.
- Server: `docker compose exec -T db psql -U gw -d gw -c "select ..."` rows.
- Final table in `docs/test-report-emulator.md` with pass/fail and the exact command output.

## 5. Pass criteria

Every row pass, zero FATAL/ANR, no data loss on upgrade, auth sync writes exactly one row per shift.

## 6. Known limits

- The release APK is arm64-only, so the emulator can only run the debug build.
- Auth needs the local server; without it the account screen must still open and fail gracefully.
- Widget placement needs a launcher interaction; if it cannot be automated it is marked NOT VERIFIED.