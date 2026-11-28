# Council — Pragmatist

**Question.** Ship a signed APK today that a non-technical Polish speaker can actually use: log shifts,
see this month's money, reconcile the payslip, remind in the evening, four languages, future shifts.
Rust core + Compose, public MIT repo.

## Position

The app she needs is a **calculator with a memory**, not a payroll system. Polish payroll law is a
trap: ZUS, zdrowotna, PIT, ulga dla młodych, PPK, MultiSport, benefits in kind — every one of them is
a rule that changes yearly and a bug that makes the number wrong. So v1 computes **no tax at all**.

Instead it learns three numbers from her last payslip: the bonus total, the allowance total, and the
deduction ratio (netto÷brutto ≈ 790‰, do-wypłaty÷brutto ≈ 771‰). The estimate is then
`(hours × rate + night + extras) × ratio`, labelled `≈` and stamped "na podstawie wypłaty z X".
The payslip screen's job is the opposite direction: check that the payslip she was given adds up.
That is arithmetic, not law, and it is provable on her real fixture.

Everything else follows from one rule: **nothing in v1 may need a rule that changes in 2027**.

## v1 features (final)

1. Add / edit / delete a shift: day, start, end, break minutes, planned flag, note.
2. Home: current month, big `≈ na rękę`, hours, night hours, shift count, this month's shift list.
   When a payslip exists for the month, the actual `do wypłaty` replaces the estimate.
3. Month switcher (‹ Październik 2026 ›) — same screen, no second implementation.
4. History grouped by month with monthly totals.
5. Plan: upcoming shifts (planned flag), add from here.
6. Payslip: manual entry + 3 arithmetic checks + hours-vs-logged delta.
7. Settings: rate, night bonus per hour, night window, default break, reminder time, language,
   CSV export, version.
8. Evening reminder at a chosen time, only if no shift is logged for today.
9. PL / EN / UA / RU. Polish is the default (`values/`), the rest are translations.
10. Release-signed APK, MIT repo, README with build steps.

### Non-goals (named, not forgotten)

- **Widget** — Glance + its own update plumbing + a second rendering path. 4 h and the top source of
  "why is my home screen stale". v1.1, after the data model has survived a month of real use.
- **OCR** — manual payslip entry first. Behind `BuildConfig.OCR_ENABLED = false`; no ML Kit dependency
  in the build. When enabled later it fills the same nine fields the manual form already has.
- **Tax engine** (ZUS/PIT/ulga dla młodych), PPK, umowa zlecenie/B2B — see above.
- **Calendar grid** — a month grid is 2 h of Compose layout for information a sorted date list already
  gives. "Plan" is a list in v1.
- Cloud sync, accounts, widgets, charts, PDF export, home-screen shortcuts, dark-theme picker,
  exact alarms, per-shift overtime categorisation, employer presets.
- Auto-detecting shift times from geofence/calendar. She logs manually; that is the product.

## Screens (6)

Bottom bar: **Miesiąc · Historia · Plan · Więcej**. Shift editor and payslip are full-screen routes.

1. **Miesiąc (home)** — month switcher; big `≈ 4 315 zł na rękę` (or `4 287,67 zł do wypłaty` when a
   payslip exists); caption `wg wypłaty z października` or `szacunek · stawka 31,50 zł/h`; row of three
   stats (godziny / nocne / zmiany); list of this month's shifts (date, `14:00–22:00`, hours); FAB
   `Dodaj zmianę`; if no payslip this month, a text button `Wpisz wypłatę`.
2. **Zmiana (add/edit)** — date picker (default today), start time, end time, break minutes (default
   from settings), `Planowana` switch, note field, `Zapisz`; `Usuń` when editing. A live line under the
   times: `7,5 h · 1 h nocnej`.
3. **Historia** — all months, newest first, each header `Październik 2026 · 148 h · ≈ 4 315 zł`, rows
   as on home. Tap → editor. No filters, no search.
4. **Wypłata** — month; visible fields `Brutto`, `ZUS`, `Zdrowotna`, `PIT`, `Netto`, `Do wypłaty`;
   expander `Więcej`: `Godziny`, `Premie`, `Dodatki`, `Bez składek`, `Inne potrącenia`; `Sprawdź`
   shows three ✓/✗ lines with the delta in grosze, plus `Godziny w wypłacie 144 vs w aplikacji 148
   (−4 h)`.
5. **Plan** — upcoming shifts only (`day ≥ today`), grouped by week, each row with the weekday name;
   `Zaplanuj zmianę` opens the same editor with `Planowana` pre-set.
6. **Więcej (settings)** — stawka zł/h, dodatek nocny zł/h (0 = nie licz), okno nocne 21:00–07:00,
   domyślna przerwa, godzina przypomnienia + switch, język, `Eksport CSV`, `Wersja ustawień 1`,
   build number.

## Data model

SQLite via `SQLiteOpenHelper` — no Room. Room costs kapt/KSP, a compiler download and ~4 min per clean
build; the hand-written DAO is ~80 lines. Money is **integer grosze** everywhere, never `Double`.

```sql
CREATE TABLE shift(
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  day         TEXT    NOT NULL,              -- 'YYYY-MM-DD', local date
  start_min   INTEGER NOT NULL,              -- minutes from local midnight
  end_min     INTEGER NOT NULL,              -- < start_min ⇒ ends next day
  break_min   INTEGER NOT NULL DEFAULT 0,
  planned     INTEGER NOT NULL DEFAULT 0,    -- 0 worked, 1 planned
  note        TEXT    NOT NULL DEFAULT ''
);
CREATE INDEX idx_shift_day ON shift(day);

CREATE TABLE payslip(
  month                  TEXT PRIMARY KEY,   -- 'YYYY-MM'
  hours                  REAL    NOT NULL,   -- 144.0, as printed
  rate_grosze            INTEGER NOT NULL,   -- rate printed on THIS payslip
  bonuses_grosze         INTEGER NOT NULL DEFAULT 0,  -- 32728
  allowances_grosze      INTEGER NOT NULL DEFAULT 0,  -- 25000 (DWS)
  brutto_grosze          INTEGER NOT NULL,   -- 556443
  zus_grosze             INTEGER NOT NULL,   -- 76289 (sum of the three lines)
  health_grosze          INTEGER NOT NULL,   -- 43214
  pit_grosze             INTEGER NOT NULL,   -- 0
  non_taxable_grosze     INTEGER NOT NULL DEFAULT 0,  -- 2500 (clothing: not in brutto, in netto)
  other_deductions_grosze INTEGER NOT NULL DEFAULT 0, -- 10673 (MultiSport)
  netto_grosze           INTEGER NOT NULL,   -- 439440
  to_pay_grosze          INTEGER NOT NULL,   -- 428767
  note                   TEXT    NOT NULL DEFAULT ''
);

CREATE TABLE settings(
  id                      INTEGER PRIMARY KEY CHECK (id = 1),
  schema_version          INTEGER NOT NULL,            -- bump in onUpgrade
  rate_grosze             INTEGER NOT NULL,
  night_bonus_grosze      INTEGER NOT NULL DEFAULT 0,  -- per night hour, 546
  night_start_min         INTEGER NOT NULL DEFAULT 1260, -- 21:00
  night_end_min           INTEGER NOT NULL DEFAULT 420,  -- 07:00
  default_break_min       INTEGER NOT NULL DEFAULT 30,
  reminder_min            INTEGER NOT NULL DEFAULT 1200, -- 20:00
  reminder_on             INTEGER NOT NULL DEFAULT 1,
  lang                    TEXT    NOT NULL DEFAULT 'pl'
);
```

Meals (182,07) have no column: they are paid to a card and appear in neither netto nor do-wypłaty.
Storing them would create a field no check uses.

**Time is never an epoch.** `start_min`/`end_min` are minutes from local midnight, so night hours and
duration are pure integer arithmetic with no timezone or DST surprises, and the Rust tests need no
clock. `end_min < start_min` means the shift crossed midnight.

## Rust core

Owns arithmetic only; owns no text, no DB, no Android types beyond the JNI boundary.

- `core/src/lib.rs` — pure: `night_minutes(start, end, break, win_start, win_end)`, `worked_minutes`,
  `pay_grosze(worked, night, rate, night_bonus)`, `reconcile(payslip, worked_min) -> [Check; 4]`,
  `estimate(...)`.
- `core/src/jni_api.rs` — two methods on `dev.godzinywyplaty.Bridge`:
  `monthSummary(cfg: String, shifts: String) -> String` (input: `rate;nightBonus;winStart;winEnd` and
  `day,startMin,endMin,break` per line; output `min=…;night=…;grosze=…`),
  `reconcile(payslipCsv, workedMin) -> String` (`ok=1;checks=brutto:0,zus:-1,…`). Stateless: config
  and data go in on every call, so there are no JNI globals to get stale.
- Night portion is pro-rata over the break: `night = overlap × (duration − break) / duration`. The
  employer may count night hours differently; the app therefore reports the delta as information and
  never as an error.

### Reconciliation invariants (proven on the fixture)

| # | check | fixture |
|---|---|---|
| 1 | `hours×rate + OT + night + bonuses + allowances == brutto` | 4536,00 + 189,00 + 262,15 + 327,28 + 250,00 = 5 564,43 ✓ |
| 2 | `brutto − zus − health − pit + non_taxable == netto` | 5 564,43 − 762,89 − 432,14 − 0 + 25,00 = 4 394,40 ✓ |
| 3 | `netto − other_deductions == to_pay` | 4 394,40 − 106,73 = 4 287,67 ✓ |
| 4 | `payslip.hours` vs logged hours | 144 vs logged, delta shown, never "wrong" |

Tolerance ±2 grosze per check. All three hold **exactly** on the real fixture — that is the test.
Note the two subtleties the model must keep: OT 189,00 = base 126 + 50 % 63, and the 25,00 clothing
sits outside brutto but inside netto, which is why `non_taxable_grosze` exists.

## Build order — every checkpoint ends in an installable APK

| # | hours | what | ship check |
|---|---|---|---|
| H1 | 1.5 | Gradle Groovy project, AGP 8.5.2, Kotlin 1.9.24, compose-compiler 1.5.14, Compose BOM 2024.06.00, minSdk 26 / target 34, `pl.godzinywyplaty`, Home with a hardcoded number, bottom bar | `gradle assembleDebug` → install → app opens |
| H2 | 2.5 | Rust crate (`cdylib` + `rlib`, `jni 0.21`), `.cargo/config.toml` for arm64-v8a + x86_64, `tools/build-rust.sh`, `Bridge.monthSummary`, Home shows the number **from Rust**; `cargo test` green incl. payslip fixture | APK number comes from the `.so` (verified by changing the constant) |
| H3 | 2.5 | SQLite helper + DAO, shift CRUD, month aggregation, estimate card, editor screen | install → add 3 shifts → hours and ≈ money correct after app restart |
| H4 | 1.5 | History screen, month switcher, planned flag, Plan list | 3 months of data scroll, planned rows tinted, no crash on month boundaries |
| H5 | 2.0 | Payslip table/DAO, entry screen, `Bridge.reconcile`, ✓/✗ display, hours delta | fixture entered by hand → 3 ✓; enter netto wrong by 1 zł → check 2 ✗ with delta |
| H6 | 3.0 | Settings + `schema_version`, strings ×4, reminder (AlarmManager + receiver), CSV export, release signing, LICENSE/README | `assembleRelease` signed, `apkanalyzer` shows 2 ABIs, reminder fires on emulator |

**Total 13 h agent work + 1.5 h buffer = 14.5 h.** Ship points: H3 is already a usable app (7 h);
if the clock dies there, ship it — the payslip screen is the part that can wait a day.

Cut order when the buffer is gone: reminder → UA/RU (keep PL+EN) → Plan screen → payslip checks.
Never cut: shift logging, the month number, settings rate, CSV export, signing.

Commands (proven on `projects/niagara/niagara_re`, 25 s builds):

```bash
cd D:/Ai/projects/godzinywyplaty/core && cargo test
cd D:/Ai/projects/godzinywyplaty/core && cargo build --release --target aarch64-linux-android
cd D:/Ai/projects/godzinywyplaty/app && JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 \
  /d/tools/gradle-8.7/bin/gradle assembleDebug
```

Do **not** pass `--offline`: Compose is not in the Gradle cache (checked) and `dl.google.com` answers
in 80 ms. First build downloads ~120 MB; warm it at H1 before writing UI code.

Signing: `keytool -genkeypair -keystore ~/.godzinywyplaty/release.jks -alias app -keyalg RSA
-keysize 4096 -validity 10000`, `keystore.properties` git-ignored, `signingConfigs.release` in Groovy.
Losing that file means the app can never be updated in place — back it up outside the repo, and say so
in the README.

## Test plan

**Rust (`cargo test`, 30 s, no device):**
1. `payslip_fixture_reconciles` — all 4 checks, `to_pay == 428767`, `netto == 439440`.
2. `night_prorata_14_22` — 480 min, 30 break, night from 21:00 ⇒ 56,25 min (0,9375 h).
3. `night_full_22_06` — 480 min total, 480 night.
4. `break_longer_than_shift` — clamps to 0, never negative.
5. `money_half_up` — 3150 × 435/60 = 22 837,5 → 22 838.
6. `cross_midnight_22_02` — 240 min, 240 night.
7. `estimate_matches_fixture` — ratio 771‰ on the fixture gross ≈ the printed do-wypłaty (±2 zł).

**Kotlin (`test/`, JVM, `java.time`, fixed clock):** month range for Jan-31 and leap Feb; 00:00 → 0 and
23:59 → 1439; `end < start` sets the cross-midnight flag; a shift on the 2026-03-29 DST day keeps its
scheduled 480 min (wall clock, documented); `formatPln` renders `4 394,40 zł` with comma and nbsp;
`currentMonthKey` rolls over at midnight; DAO totals with a fake cursor.

**Compose smoke (1 test, `androidTest`, AVD `niagara`):** launch → `Dodaj zmianę` visible → tap FAB →
`Zapisz` visible. That is the whole UI suite. It catches the one failure that matters: navigation dies
and she cannot add a shift.

**Manual 10-minute acceptance before handing over the APK:** install on her phone, add three shifts
including one crossing midnight, check hours and night hours, enter the real payslip, confirm three ✓,
change the rate and watch the estimate move, switch to EN and back.

## Stubs

- `BuildConfig.OCR_ENABLED = false` — no dependency, no dead button; the payslip form is the parser.
- Reminder behind `reminder_on`; if it misbehaves on her phone the switch turns it off, the app is
  still usable (that is why it sits at H6).
- `Payslip` has no child line-item table: nine columns shaped to one employer's slip. A second
  employer's layout means more columns — acceptable until somebody asks, and cheaper than a designer
  for a dynamic row list nobody has needed yet.

## Risks

1. Compose first build (download + Kotlin compile) is the only real schedule risk; warm it at H1.
2. Emulator is x86_64, her phone arm64 — both ABIs must be built and verified in the APK, not assumed.
3. The self-calibrating ratio is stale after a raise, a bonus month, or crossing the PIT threshold —
   mitigated by labelling the source month and replacing the estimate with the real payslip once entered.
4. `SQLiteOpenHelper` composition instead of Room is deliberate; do not "upgrade" it mid-build.
