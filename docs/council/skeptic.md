# Skeptic — council position

**Verdict: not shippable "today", and the reason is not effort — it is three unverified dependencies and one fixture that does not add up.**

Checked against the machine, not assumed: `D:/Ai/projects/godzinywyplaty` is **empty** at 22:28 Sat 28 Nov 2026. "Today" therefore means ~90 minutes, or one long night if the owner silently means that. Full plan is 18–25 h of work. A cut-down plan is 5.5–7 h. Neither is "today" as written.

## 1. What each workstream really costs

| Workstream | Optimistic | Realistic | Why the spread |
|---|---|---|---|
| Rust crate + JNI + jniLibs + Gradle | 1.5 h | 3 h | Crate is ~400 LOC. The proven path exists (`niagara_re/core/.cargo/config.toml`, 4 ABIs already built), so this is copy-and-rename — but every JNI signature is a chance to lose an hour to `UnsatisfiedLinkError`. |
| Compose UI, 6 screens | 3 h | 6–9 h | **No Compose artifact is in `~/.gradle`** (only AGP 8.5.2, Kotlin 1.9.24). The "proven path" niagara is **Views**, not Compose: it proves JNI and APK packaging, not the Compose toolchain. First build = 300–500 MB of downloads plus a compiler/BOM version gamble. |
| OCR parse of a scanned payslip | 3 h | 6–10 h | Emulator-tested OCR is easy; real scanned tables, EXIF rotation, Polish diacritics and column bleed are not. And see §3: the target numbers do not reconcile, so "to the grosz" cannot be met by any code. |
| Widget | 1.5 h | 3 h | Glance = another dependency chain + `AppWidgetProvider`/update semantics + previews. RemoteViews alternative is uglier but 1 h. |
| i18n ×4 | 1.5 h | 2–4 h | Polish `few/many`, Ukrainian/Russian `one/few/many/other` plurals. Cheapest item, but it is 4 files nobody but her will read. |
| Signing + release APK | 30 min | 1 h | Keystore generation, `signingConfig`, `assembleRelease`, `apksigner verify`. Low risk. Delivery to the phone is the untracked risk, not the build. |
| Reminder notification | 30 min | 1.5 h | Needs `POST_NOTIFICATIONS` (API 33+), and exact alarms are restricted — `SCHEDULE_EXACT_ALARM` is not granted by default to new apps, so 20:00 becomes "some time after 20:00" unless you use an exact alarm and fight the OS. |

Sum of realistic values: **21–28 h.** Remove everything but entry + month total + PL + signing + reminder: **5.5–7 h.** That second number is the only honest plan.

## 2. What blows the deadline, ranked by expected loss

1. **The fixture (§3).** It will be discovered mid-build, after the calc is written, as a failing test. Then comes the argument about which number is wrong — hers, the brief's, or the payslip's. Budget 2–6 h, or budget zero by resolving it *before* the first line of Rust.
2. **Compose's cold start.** Nothing cached. If the pinned Kotlin is 1.9.24, the Compose compiler is 1.5.14 and the BOM must be 2024.06; a 2.0-style `compose.compiler` plugin or a 2025 BOM fails *after* the download. This failure is invisible until minutes 40–90 of the night.
3. **OCR.** Highest variance, and the one deliverable that cannot be validated without the real phone and the real photo.
4. **Widget.** Third new dependency on a toolchain that has not compiled once.
5. **i18n.** Least risky, but it is pure time for zero behavioural value tonight.

## 3. Correctness traps — with numbers

**The fixture does not close.** Verified arithmetic:
- ZUS: 5564.43 × 9.76 % = 543.09; × 1.5 % = 83.47; × 2.45 % = 136.33 → **762.89**.
- Zdrowotna: 9 % × (5564.43 − 762.89) = **432.14** — matches the brief, so the ZUS base is brutto and the health base is brutto − ZUS. Good.
- Netto: 5564.43 − 762.89 − 432.14 − 0 − 106.73 = **4262.67**. The brief says **4394.40**. Gap: **131.73 zł**. `do wypłaty` 4394.40 − 106.73 = 4287.67 closes, so the netto figure itself is the outlier.
- Brutto is also unreachable from the stated inputs: 144 × 31.50 = 4536.00, plus 4 h × 50 % = 63.00, plus 48 night hours = 5564.43 requires a night rate of 20.11 zł/h, i.e. a **minimum hourly wage of 100.57 zł**. The real minimum is ~32 zł. So the payslip contains at least one unstated component (premia, correction, different base) — or the brief mistyped brutto by ~130 zł.
- **The overtime rule contradicts the fixture.** "First 2 h at 50 %, then 100 %" on 4 h gives 2×31.50×0.5 + 2×31.50 = **94.50**; the fixture says 4 h at 50 % = **63.00**. One of the two is wrong by 31.50 zł before any code exists.

**Per-day vs per-month overtime.** 8 h/day or 40 h/week average are different rules. A 10 h Monday plus a 6 h Tuesday is 0 weekly overtime and 2 h daily. Also: which calendar day owns a 22:00–06:00 shift (the *doba pracownicza* starts with the shift) — the fixture doesn't disambiguate, and the choice moves the Sunday/holiday bonus.

**Night hours across midnight and DST.** 22:00–06:00 clipped per calendar date gives the same 8 h — until a shift starts at 21:30 (7.5 h night) or ends at 06:20. On 29 Mar the shift is 7 wall-clock hours, on 25 Oct it is 9; wall-clock arithmetic pays 8 either way, so both nights are wrong by an hour (≈6.42 zł at 20 % of a 32.10 rate — small, but "to the grosz" is the acceptance test). Worse on Android: `chrono::Local` has no tzdata and silently yields UTC, so every evening entry is logged one hour off. Store UTC instants, convert with `chrono-tz`/`Europe/Warsaw`.

**Rounding.** 45 min at 31.50 = 23.625. Per-entry rounding then summing ≠ rounding the month; ZUS must be rounded **per component to the grosz** (543.09 + 83.47 + 136.33 = 762.89), not on the sum. Health on brutto instead of brutto − ZUS gives 500.80 instead of 432.14 — a 68.66 error.

**PIT under 26** is not a constant `0`. It is capped at 85,528 zł/year (annual brutto here is 66,773, so not hit), ends in the month she turns 26, and requires the employee's oświadczenie — without it the employer withholds. Hardcode 0 and the app is silently wrong for anyone else who installs it.

**PPK 2 %** is deducted from netto, base = podstawa wymiaru składek emerytalno-rentowych (≈brutto), and is *not* a ZUS component. Apply it before ZUS and every line shifts.

**Saturday flat 250 zł (DWS)** is not a rate. Three hours on Saturday pays 250, not 94.50 — it must be a shift-level override (no hourly math, no night/OT on top), summed as overrides, not hours.

**MultiSport 106.73** is taken from netto — the fixture confirms it (4394.40 − 106.73 = 4287.67). That part is consistent; don't "fix" it.

## 4. Hidden failure modes

- **JNI.** Name mangling if the Kotlin package changes; `System.loadLibrary` order; a Rust `panic!` across FFI aborts the process (use `panic = "abort"` + no panics, or `catch_unwind`); `f64` money → use `i64` grosze; local-reference leaks in loops; `UnsatisfiedLinkError` when `abiFilters` and jniLibs disagree.
- **16 KB page size — verified here.** All four `libniagara_core.so` have `LOAD` `p_align = 0x1000` (4 KB): NDK 26's clang default is `max-page-size=4096`. On a 16 KB-page build (Android 15+ 16 KB mode, mandated for new devices) `dlopen` fails and the app dies at the first JNI call. One rustflag fixes it (`-Wl,-z,max-page-size=16384`); not knowing it costs a 2 a.m. hunt. Also: `targetSdk 34` on an Android 17 device runs in compatibility mode, and bumping `compileSdk` to 35 with AGP 8.5.2 is unsupported.
- **ML Kit.** `com.google.mlkit:*` is absent from the Gradle cache. The Play-services variant **downloads the model on first use** — fails offline and on a fresh install with no data; the bundled variant works offline at +20–30 MB. Camera/gallery bitmaps arrive rotated by EXIF, so OCR reads sideways unless the bitmap is rotated first; payslip tables produce two-column line soup.
- **Compose/Kotlin mismatch.** Cache pins Kotlin 1.9.24 → Compose compiler 1.5.14, BOM ~2024.06. Any 2.0-style plugin or newer BOM is a hard failure after the download. Fully avoidable only by not using Compose — or by a 30-minute dry build with one `Text("hi")` before any UI work.
- **Gradle/network.** `dl.google.com` answers 200 in 76 ms right now, so downloads will work, but the first Compose+ML Kit+Glance build is 300–500 MB; one flaky minute turns the 45-minute scaffold into two hours. No wrapper exists in the empty repo — commit one or standardise on the system Gradle 8.7 (AGP 8.5.2 requires 8.7, so that matches).
- **Device absence.** AVD `niagara` (android-34, x86_64) exists; `adb` is not on PATH (the binary is in SDK `platform-tools`); **no physical Pixel 7 is connected**. Widgets, exact reminders, `POST_NOTIFICATIONS`, Play Protect sideload friction and OCR-on-a-real-photo can only be verified on her phone. Tonight's "tested" means emulator-only, and the arm64 `.so` is never exercised.
- **Signing/ops.** No keystore exists anywhere in `niagara`. Generate one, back it up, and **keep it out of the public MIT repo** — a leaked signing key is permanent update authority for anyone. Same for `gradle.properties` passwords and for her **real payslip scan**: PESEL, employer, exact salary in a public repo is a privacy incident. Commit a synthetic fixture with the same arithmetic, keep the scan private.
- **Distribution.** No channel is set up: no USB cable session, no adb pair, no file host. "Signed APK today" may end as "file exists on D:", which is not delivered.

## 5. Cut list, in drop order

1. **OCR** — drop. Highest variance, unverifiable tonight, and the acceptance test is unsatisfiable until the fixture is reconciled. She types three numbers; that is faster than debugging a scan.
2. **Widget** — drop. Third cold dependency for a number she can see by opening the app.
3. **UA + RU** — drop. Ship PL; keep `strings.xml` structure so translations are a later PR. EN only if it costs nothing.
4. **Future-shift calendar** — drop the calendar grid; a short "upcoming shifts" list on the summary screen covers the intent.
5. **Two of the six screens** — merge to three: Entry, Month, Settings (rate, minimum wage, PPK, birth year).
6. Keep: **signed release APK, shift entry, correct month total in `i64` grosze, PL strings, evening reminder** (WorkManager, inexact — do not gold-plate exact alarms tonight).

**Non-negotiable:** keystore generated and backed up before anything else; fixture reconciled before the calc is written; money as integer grosze end to end; one JNI spike to arm64 (`add(2,3)` over JNI, `.so` with 16 KB alignment) before any UI; at least one install on the AVD; an honest statement of what was never run on hardware.

## 6. The only timeline that fits

22:30–23:15 scaffold + JNI spike (copy niagara's `.cargo/config.toml`, add `max-page-size=16384`) → 23:15–00:30 reconcile the fixture, calc in Rust, test to the grosz → 00:30–02:30 three screens → 02:30–03:00 PL strings → 03:00–03:30 sign, install on AVD, verify → 03:30–04:00 buffer. **5.5 h, zero slack.** Everything else is tomorrow, and saying so now is cheaper than saying it at 04:00.

## 7. Where I could be wrong

If the real payslip has a component the brief omits (premia, correction), the numbers may close with data I cannot see — the repo is empty, so I cannot check. If the owner accepts "APK exists, untested on the Pixel", scope shrinks by about an hour, and the risk of a first-run crash on her phone goes up accordingly.
