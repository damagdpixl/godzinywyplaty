# Rust payroll core audit — 2026-12-29

- Repo: `D:/Ai/projects/godzinywyplaty`, revision `6d573b5` (branch `master`, working tree clean before this file)
- Scope: read-only audit of `core/src/{lib,money,payroll,rules,schedule}.rs`, `core/tests/fixture.rs`, `core/Cargo.toml`, compared with `docs/engine.md`, `docs/contracts.md`, and the Kotlin request/response models (`app/src/main/java/pl/godzinywyplaty/core/{MonthRequest,Models}.kt`, `.../ui/screens/Settings.kt`, `.../data/SettingsStore.kt`).
- No source edits. Numeric claims below are exact integer arithmetic mirroring the Rust formulas (`i128`, round-half-up away from zero); custom-input dynamic probing was not possible inside the node's write scope, so custom-example outputs are `VERIFIED` by source trace + arithmetic, while suite results are observed.

## Summary

| ID | Sev | Status | File:line | One-line finding |
|---|---|---|---|---|
| CC-1 | S1 | VERIFIED | `core/src/rules.rs:60` (vs `MonthRequest.kt:42`, `Settings.kt:84-85`) | Kotlin sends `nightBase: "own"` for "Własna"; Rust only recognizes `"rate"`, so own-rate night base is silently ignored and minimum wage is used instead. |
| CC-2 | S2 | VERIFIED | `core/src/schedule.rs:23,38` | `breakMin` is never validated: a negative value adds paid time; `i64::MIN` overflows `total - break_min` (debug panic, release wrap). |
| CC-3 | S2 | VERIFIED | `core/src/schedule.rs:38,59-69,74-87`; `payroll.rs:138,149` | `breakMin` is subtracted in `worked()` only; `night()` and `overtime()` use raw segments, so night hours can exceed worked hours and OT-night classification is wrong when a break is present. |
| CC-4 | S2 | VERIFIED | `docs/engine.md:33-39,98-101`; `docs/contracts.md:34-35,97` | Engine docs still describe the pre-1.2.1 "first 2 h 50 %, then 100 %" rule, claim a single 4 h OT day yields 94.50, and name a test that does not exist; contract request uses old field names. |
| CC-5 | S2 | SUSPECTED | `core/src/payroll.rs:217-221` | PIT relief (300.00) is subtracted from the tax base before 12 % (benefit 36.00) instead of from the tax (benefit 300.00); current formula is pinned by docs + `pit_without_under_26_relief` — owner decision needed. |
| CC-6 | S3 | VERIFIED | `core/src/rules.rs:56-71`; `payroll.rs:187-236`; `money.rs:9-39` | Negative rates/percents/amounts are accepted by the FFI and produce negative payslip lines/ZUS. |
| CC-7 | S3 | VERIFIED | `core/src/schedule.rs:16`; `payroll.rs:141-150` | `dow` is not validated to 1..=7; `dow: 8` is silently treated as an ordinary working day. |
| CC-8 | S3 | VERIFIED | `core/src/money.rs:27-36,55` | `parse` fraction add is unchecked: `"922337203685477.9999"` overflows `i64` (debug panic / release negative); `round_div` cast to `i64` truncates for extreme percentages. |
| CC-9 | S3 | VERIFIED | `core/src/money.rs:42-44` | `parse_percent` double-rounds percent strings with >4 decimals (`"9.76495"` → 977 instead of 976). |

Severity scale used: S1 = silent user-facing wrong money on a normal path; S2 = wrong money on a documented/edge path, or a spec that would cause a wrong fix; S3 = validation/overflow/docs edge with narrow reachability.

---

## Details

### CC-1 — S1 — `nightBase: "own"` is never recognised; night allowance always uses minimum wage

- **Where**: `core/src/rules.rs:60`
  ```rust
  use_night_min_rate: self.night_base != "rate",
  ```
  `core/src/rules.rs:43` comment says `nightBase == "minimum" (default) or "rate"`; `docs/engine.md:38` says `(nightBase "rate" -> rate)`; `docs/engine.md:110` same.
- **Kotlin side**:
  - `app/src/main/java/pl/godzinywyplaty/core/MonthRequest.kt:42`: `val nightBase: String = "minimum", // "minimum" | "own"`.
  - `app/src/main/java/pl/godzinywyplaty/ui/screens/Settings.kt:84-85`: seg control selects index 1 → `"own"`; label options `strings_screens.xml:168-171` are "Minimalna" / "Własna".
  - `MonthRequest.kt:131` sends `nightBase` as-is.
- **What is wrong**: the only value the app ever emits for "Własna" (own rate) is `"own"`. Rust checks `!= "rate"`, so `"own"` sets `use_night_min_rate = true` and the engine keeps using `minimumRate`. The user-visible "Podstawa dodatku: Własna" setting is a no-op, and every night shift is paid on the minimum-wage base even when the user's own rate is higher.
- **Worked example** (settings: `rate "31.50"`, `minimumRate "27.3073"`, `nightPercent "20"`, `nightBase "own"`; one 22:00–06:00 shift split as `1320..1440` (120 min) + `0..360` (360 min); no bonuses/extras):
  - night minutes = 120 + 360 = 480 min.
  - actual: `480 × 273,073 × 2,000 = 262,150,080,000`; `÷ 60,000,000 = 4,369.168`; round half-up → 4,369 gr = **43.69** (`hours.night` 8.00).
  - expected (rate 31.50): `480 × 315,000 × 2,000 = 302,400,000,000`; `÷ 60,000,000 = 5,040` → **50.40**.
  - delta **+6.71 zł** on this 8 h shift; on the golden fixture's 48 h nights: actual 262.15, expected `48 × 31.50 × 20 % = 302.40`, delta **+40.25 zł** in brutto.
- **Status**: VERIFIED (source values on both sides; arithmetic above).
- **Suggested fix**: treat `"own"` and legacy `"rate"` as own-rate, e.g. `use_night_min_rate: !matches!(self.night_base.as_str(), "own" | "rate")` (optionally also canonicalize `"own"` → `"rate"` in Kotlin `MonthRequest`/`SettingsStore` with a stored-settings migration). Regression test: same 8 h night request with `nightBase: "own"` expects 50.40; `"minimum"` expects 43.69; `"rate"` expects 50.40; add `"own"` to `rules::tests::parses_rates_into_fixed_point`.

### CC-2 — S2 — `breakMin` can be negative or overflow

- **Where**: `core/src/schedule.rs:23` (`pub break_min: i64`), `core/src/schedule.rs:38`:
  ```rust
  Ok((total - self.break_min).max(0))
  ```
  No range check on `break_min` anywhere; `Day` is deserialized straight from JSON (`schedule.rs:12-24`).
- **What is wrong**: a negative `break_min` (unpaid minutes cannot be negative) is subtracted as a negative → adds paid minutes and can create overtime. A huge negative value overflows the unchecked `i64` subtraction. `lib.rs:43-44` and `docs/engine.md:113` promise a bad request returns `{"error": ...}` and never panics (release builds `panic = "abort"`).
- **Worked example A** (negative break): day `dow: 1`, `segments: [{startMin:360,endMin:840}]` (480 min = 8 h), `breakMin: -60`:
  - `worked = (480 − (−60)).max(0) = 540 min = 9.00 h`.
  - base = `540 × 315,000 / 6,000 = 28,350 gr = 283.50`; overtime = `540 − 480 = 60 min` → OT base `60 × 315,000 / 6,000 = 3,150 = 31.50`; bonus `60 × 5,000 × 315,000 / 60,000,000 = 1,575 = 15.75`; brutto **330.75** (no error).
  - expected: request error (`{"error": "bad breakMin ..."}`), or at minimum clamp to 0; the same day without the bad field is 480 min → base **252.00**, no overtime. Overpayment 78.75 zł.
- **Worked example B** (`i64::MIN`): `breakMin: -9223372036854775808`, 8 h day: `480 − (−9,223,372,036,854,775,808) = 9,223,372,036,854,776,288 > i64::MAX (9,223,372,036,854,775,807)` by 481. Debug/test build panics at `schedule.rs:38`; release (overflow checks off) wraps to `−9,223,372,036,854,775,328`, `.max(0)` → 0 worked (silently zero payslip, no error).
- **Status**: VERIFIED (code path + i64 arithmetic).
- **Suggested fix**: validate in `Day::worked()`: `if self.break_min < 0 || self.break_min > total { return Err(format!("bad breakMin {} (dow {})", ...)); }` (or clamp `> total` to 0 as the existing test expects, but reject negative), and use `checked_sub`. Regression tests: `breakMin: -1` → error; `breakMin: i64::MIN` → error (no panic); existing `break > duration` → 0 stays; `breakMin: i64::MAX` → error/0, no overflow.

### CC-3 — S2 — `breakMin` is ignored by `night()` and `overtime()` (night hours can exceed worked hours)

- **Where**: `core/src/schedule.rs:38` subtracts break only in `worked()`. `schedule.rs:59-69` (`overtime`) walks `self.segments.iter().rev()` raw; `schedule.rs:74-87` (`night`) loops `&self.segments` raw; `payroll.rs:138` adds `day.night(window)` and `payroll.rs:149` calls `day.overtime(DAILY_NORM_MIN, window)`.
- **What is wrong**: the documented `breakMin` ("unpaid minutes subtracted once from that day", `docs/engine.md:107-109`) is not applied to the night overlap or to the overtime tail. In Kotlin the unpaid break is physically trimmed from the end of the last segment (`MonthRequest.kt:102-109`, `docs/contracts.md:66`), so the engine's raw-segment view disagrees with the effective shift: night allowance is paid on break minutes, and the overtime tail/night split is shifted later by `break_min`.
- **Worked example A (night shift with break)** — `dow:1 1320..1440`, `dow:2 0..360` with `breakMin: 60` on day 2 (night window 22:00–06:00, rate 31.50, min 27.3073, night 20 %):
  - `worked` = `(120) + (360 − 60) = 420 min = 7.00 h`; `night()` = `120 + 360 = 480 min = 8.00 h` — **night > worked**, impossible.
  - base = `420 × 315,000 / 6,000 = 22,050 gr = 220.50`; night line = `480 × 273,073 × 2,000 / 60,000,000 = 4,369.168 → 4,369 = 43.69`.
  - expected (break trims day-2 end to 0..300): night = `120 + 300 = 420 min = 7.00 h`, pay = `420 × 273,073 × 2,000 / 60,000,000 = 3,823.022 → 3,823 = 38.23`; delta 5.46 zł and `hours.night` wrong (8.00 vs 7.00).
- **Worked example B (overtime tail with break)** — `dow:1 780..1440` (660 min), `breakMin: 30`, night window 22:00–06:00:
  - `worked` = 630 min (10.50 h), `ot` = `630 − 480 = 150 min` (2.50 h).
  - `overtime()` takes 150 min from the raw tail: `[1290,1440)`, overlap with `[1320,1440)` = 120 min → `ot_night = 120`, `ot50 = 150 − 120 = 30`.
  - bonus = `(30 × 5,000 + 120 × 10,000) × 315,000 / 60,000,000 = 1,350,000 × 315,000 / 60,000,000 = 7,087.5 → 7,088 gr = 70.88`; `hours.overtime50 = 0.50`, `overtime100 = 2.00`; `night()` = 120 min → `10.92`.
  - expected (effective end 1410 after trimming last 30 min): OT tail `[1260,1410)`, night overlap `[1320,1410) = 90 min` → `ot50 = 60` (1.00 h), `ot100 = 90` (1.50 h), bonus = `(60 × 5,000 + 90 × 10,000) × 315,000 / 60,000,000 = 1,200,000 × 315,000 / 60,000,000 = 6,300 = 63.00`, night 90 min → `8.19`.
- **Status**: VERIFIED (code trace + arithmetic). Note: the Android path trims segments in Kotlin and does not send `breakMin`, so app users are unaffected today; any client using the documented optional `breakMin` field (engine.md:107-109, fixture test `unpaid_break_comes_off_the_day`) gets wrong values. Existing test at `tests/fixture.rs:228-240` only checks a daytime shift with break, so it misses both defects.
- **Suggested fix**: normalize once — build effective segments with `break_min` trimmed from the last segment (same as Kotlin) and use those in `worked()`, `night()`, `overtime()`; or drop `breakMin` from the Rust request and reject it. Regression tests: the two examples above (night-shift break → `hours.night == worked`; overtime+break → bonus 63.00).

### CC-4 — S2 — `docs/engine.md` formulas/tests describe the removed "first 2 h 50 %, then 100 %" rule

- **Where**: `docs/engine.md:33-34`:
  ```
  overtime50     = min(day overtime, 120)     per day, summed over the month
  overtime100    = day overtime - overtime50
  ```
  `docs/engine.md:39`: `overtime bonus = Σ(each day: min(ot,120) × p_50 + (ot-120) × p_100) × rate / ...`.
  Contradicts the actual code `core/src/payroll.rs:147-157` (`ot50 = ot − ot_night`, `ot100 = ot_night`, classified by night window, no 120-min cap) and the docs' own later section `docs/engine.md:133-144` ("changed in 1.2.1").
- **Second contradiction**: `docs/engine.md:98-101` says "a single 4 h overtime day is 2 h at 50 % + 2 h at 100 % = 94.50" and claims `overtime_beyond_two_hours_is_paid_at_100_percent` covers it. That test does **not exist** in `core/tests/fixture.rs` (the 12 integration tests listed by `cargo test` include no such name); the real test `overtime_on_a_working_day_is_paid_at_50_percent` (`tests/fixture.rs:242-255`) asserts 12 h daytime → 4 h OT at **50 %**, bonus **63.00**.
- **Third drift**: `docs/contracts.md:34-35` still calls the fields `overtimeFirst2hPercent` / `overtimeBeyondPercent`; Kotlin sends `overtimeDayPercent` / `overtimeNightPercent` (`MonthRequest.kt:135-136`); Rust renames to the new names with the old ones as aliases (`rules.rs:26-30`), so requests work, but the "binding" contract is stale. `docs/contracts.md:97` says "4 h overtime at 50 % (one day)" while the fixture has two 10 h days (2 h each; `tests/fixture.rs:37,41`), and `docs/engine.md:38` says `nightBase "rate"` while Kotlin sends `"own"` (see CC-1).
- **Worked example**: 12 h daytime shift `dow:1, 360..1080`, rate 31.50, default percents:
  - code: worked 720, ot = 240 (4 h), tail 840..1080 has no night overlap → ot_night 0, ot50 240; bonus = `240 × 5,000 × 315,000 / 60,000,000 = 6,300 gr = 63.00`.
  - docs formula block: `120 × 5,000 × 315,000 / 60,000,000 = 3,150` + `120 × 10,000 × 315,000 / 60,000,000 = 6,300` = `9,450 gr = 94.50`.
- **Status**: VERIFIED (docs text vs code vs test list).
- **Suggested fix**: rewrite `engine.md:33-39` to the night/Sunday/holiday model; delete/replace the 94.50 paragraph and dead test name; add a real mixed test (e.g. 14 h day `600..1440` → ot 360: 240 min at 50 % + 120 min at 100 %, bonus `(240×5,000 + 120×10,000) × 315,000 / 60,000,000 = 12,600 = 126.00`); update `contracts.md` request keys, day description, and `nightBase` enumeration.

### CC-5 — S2 SUSPECTED — PIT relief subtracted from the base instead of from the tax

- **Where**: `core/src/payroll.rs:217-221`:
  ```rust
  let pit = if rates.pit_under26 {
      0
  } else {
      percent_of((brutto - zus_total - rates.pit_relief_grosz).max(0), rates.pit_rate)
  };
  ```
  `docs/engine.md:50`, `docs/engine.md:124-125` ("PIT is the flat 12 % of (brutto − ZUS − relief) with no koszty uzyskania...") and `tests/fixture.rs:290-298` (`pit_without_under_26_relief`) encode the same formula, so this is documented current behaviour — but it is not how the 300 zł monthly PIT relief (kwota zmniejszająca podatek) works in Poland.
- **Worked example** (golden fixture, `pitUnder26: false`: brutto 5,564.43; ZUS total 762.89; `pitRelief "300.00"`, `pitRate "12"`):
  - actual: `(556,443 − 76,289 − 30,000) = 450,154 gr = 4,501.54`; `× 1,200 / 10,000 = 54,018.48 → 54,018 gr = 540.18`.
  - if relief is a tax credit (300 zł off tax): `556,443 − 76,289 = 480,154 gr`; `× 1,200 / 10,000 = 57,618.48 → 57,618`; `57,618 − 30,000 = 27,618 gr = 276.18` (delta 264.00, because the current formula reduces tax by only `12 % × 300 = 36.00`).
  - if `pitRelief` was intended as 300 zł koszty uzyskania przychodu, the 540.18 formula is right for the base, but the 300 zł tax credit is then missing → 240.18.
  - UI exposes no `pitRelief` field (grep of `app/src/main` shows only settings JSON/default), so the default 300.00 is always used.
- **Status**: SUSPECTED (policy/law question, documented and test-pinned; do not change code without owner decision + doc/test update). If confirmed, fix: subtract `pit_relief_grosz` after applying `pit_rate` (clamp at 0), update `engine.md:50,124-125` and `pit_without_under_26_relief` expectation to 276.18.

### CC-6 — S3 — Negative settings/amounts accepted; negative payslips

- **Where**: `core/src/money.rs:9-39` accepts a leading `-`; `core/src/rules.rs:56-71` parses `rate`, `minimum_rate`, all percents, `saturday_flat`, `pit_relief` with no sign/range checks; `core/src/payroll.rs:187-190,207-210,232-236` parse bonuses/extras/deductions with no sign checks. Kotlin already rejects negatives at the UI (`Models.kt:111-117` `Money.parseInput`: `if (d < BigDecimal.ZERO) return null`), so this is reachable only through the JSON FFI / sync-fed settings.
- **Worked example**: `rate: "-31.50"`, `minimumRate: "27.3073"`, one 8 h day `360..840`, `pitUnder26: true`, defaults otherwise:
  - base = `480 × (−315,000) / 6,000 = −25,200 gr = −252.00`.
  - ZUS em = `−25,200 × 976 / 10,000 = −2,459.52 → −2,460 = −24.60`; rentowa `−25,200 × 150 / 10,000 = −378 = −3.78`; chorobowa `−25,200 × 245 / 10,000 = −617.4 → −617 = −6.17`; total `−34.55`.
  - zdrowotna = `(−25,200 − (−3,455)) × 900 / 10,000 = −21,745 × 900 / 10,000 = −1,957.05 → −1,957 = −19.57`.
  - netto = `−25,200 + 3,455 + 1,957 = −19,788 gr = −197.88`; request returns a normal response, no error.
  - expected: `{"error": ...}` for negative `rate`/percents (or at least negative rate); Kotlin's canonical input can never be negative.
- **Status**: VERIFIED (arithmetic + code trace).
- **Suggested fix**: in `Settings::fixed()` reject any parsed money/percent `< 0`; decide policy for negative bonus/extra/deduction lines (probably reject too, or allow only explicitly signed corrections). Regression tests: negative rate → JSON error; negative night percent → error; negative bonus → error.

### CC-7 — S3 — `dow` not validated to 1..=7

- **Where**: `core/src/schedule.rs:15-16` (`pub dow: i64`, no validation); `core/src/payroll.rs:141-145` and `:150` only test `== 6` / `== 7`; contract `docs/contracts.md:62` states `dow: 1 = Monday … 7 = Sunday`.
- **What is wrong**: `dow: 0`, `8`, `-1`, etc. are accepted and treated as ordinary working days (no Sunday/holiday/Saturday classification, no error), so a bad request silently produces a plausible but possibly wrong payslip.
- **Worked example**: `[{ "dow": 8, "segments": [{ "startMin": 360, "endMin": 840 }] }]`, rate 31.50: returns `hours.worked 8.00`, base 252.00, no `sunday` line, no error; expected `{"error": "bad dow 8 (dow 8)"}`.
- **Status**: VERIFIED (source trace).
- **Suggested fix**: validate `1..=7` for each day in `Day::worked()` or at the top of `calculate`; regression tests `dow: 0` and `dow: 8` → `error`, `dow: 6/7` behavior unchanged.

### CC-8 — S3 — `money::parse` fraction add can overflow `i64`; `round_div` cast truncates

- **Where**: `core/src/money.rs:32` `units += d * place;` (unchecked), after the checked integer parse at `:22-27`; `core/src/money.rs:55` `(if neg { -q } else { q }) as i64` (truncating cast).
- **What is wrong**: the checked overflow protection stops at `units = int × 10,000`, but the fractional part can push it past `i64::MAX`. With no panics allowed in release and `panic = "abort"` set (`Cargo.toml:21`), this is either a debug panic or a silent wrapped negative amount in release.
- **Worked example**: `parse("922337203685477.9999")`:
  - int part 922,337,203,685,477; `× 10,000 = 9,223,372,036,854,770,000` (fits, headroom to `i64::MAX = 9,223,372,036,854,775,807` is 5,807).
  - frac `.9999` adds `9,999` → `9,223,372,036,854,779,999` > `i64::MAX` by 4,192.
  - debug: panic "attempt to add with overflow" at `money.rs:32` (in `summary` → violates `lib.rs:43` "never panics"); release: wraps to `−9,223,372,036,854,771,617` and pays a negative amount. Largest non-overflowing input is `"922337203685477.5807"`.
  - Separately, `round_div` casts an `i128` quotient to `i64` (`money.rs:55`): `percent_of` with a max-size parsed amount (`to_grosz(i64::MAX) = 92,233,720,368,547,758` gr) and max-size parsed percent (`92,233,720,368,547,758`) computes `9.223e16 × 9.223e16 / 10,000 ≈ 8.5e29`, far above `i64::MAX` (`9.22e18`), so the cast silently wraps to a garbage value instead of returning an error.
- **Status**: VERIFIED (arithmetic + source trace; release overflow-checks are off by default and `profile.release` does not enable them).
- **Suggested fix**: use `checked_add`/`checked_mul` for the fraction and return `Err("number too long")` on overflow; make `round_div` return `Result<i64, String>` or reject out-of-range rates/percents (`<= 100 %` etc.) before arithmetic. Tests: boundary `"922337203685477.5807"` parses, `"922337203685477.5808"` and `".9999"` return `error`, not panic.

### CC-9 — S3 — `parse_percent` double-rounds >4-decimal percent strings

- **Where**: `core/src/money.rs:42-44`:
  ```rust
  pub fn parse_percent(s: &str) -> Result<i64, String> {
      Ok(round_div(parse(s)? as i128, 100))
  }
  ```
  `parse` already rounds to 4 decimal places (`:28-36`), then `round_div(..., 100)` rounds again to percent × 10,000.
- **What is wrong**: double rounding can change the result by one unit in the 4th decimal of the percent. Contract strings from Kotlin are scale 2 (`Models.kt` `parseInput` default scale 2), so not reachable from the app today, but it violates the "rounded once" claim in `docs/engine.md:16-18` for a public `parse_percent`.
- **Worked example**: `"9.76495"`:
  - `parse` → 9 + 0.7649 + half-up 5th digit 5 = 97,650 (units 1/10000) → `round_div(97,650, 100) = 976.5 → 977` (9.77 %).
  - direct `9.76495 × 100 = 976.495 → 976` (9.76 %). Expected 976.
- **Status**: VERIFIED (arithmetic).
- **Suggested fix**: parse percent directly into `i128` numerator with one rounding at scale 10,000, or reject strings with more than 4 decimal digits; regression test `parse_percent("9.76495") == 976` once fixed (or error if rejected).

---

## Checked clean / by design (no finding)

| Area | Evidence / arithmetic |
|---|---|
| Fixed-point parsing, scale 2/4, half-up fifth decimal | `money.rs:9-39`, tests `parses_scale_2_and_4`, `fifth_decimal_rounds_half_up`; `27.3073 → 273_073`, `"1.00005" → 10_001`. Negative half-up is away from zero by magnitude+sign. |
| Single rounding per payslip line, totals are sums of rounded lines | `payroll.rs:1-2,172-177`, `round_div` (`money.rs:47-56`); golden fixture 7 lines sum 556,443 gr; `tests/fixture.rs:147-152`; no `f64` anywhere (`Cargo.toml:10-12`, grep of sources). |
| Night window across midnight and non-wrapping window | `schedule.rs:74-87` parts `[from,1440) ∪ [0,to)` when `from > to`; tests `night_window_wraps_midnight` (480 min on 0..1440), `night_window_does_not_wrap`; fixture 48.00 h night. |
| Night pay formula / 4-dp minimum rate | `payroll.rs:163-167`: `480 × 273,073 × 2,000 / 60,000,000 = 4,369.168 → 43.69` for 8 h; golden 48 h `26,215.008 → 262.15`; `minimum_rate_needs_four_decimals` shows 27.31 → 262.18. |
| Overtime 50 % on ordinary working day, night tail gets 100 % | `payroll.rs:147-157`; `tests/fixture.rs:155-158` in `overtime_is_the_tail_and_counts_night` (`schedule.rs:155-158`), `dst_day_segments_still_add_up` 24 h → 14 h 50 % + 2 h 100 %, `overtime_on_a_working_day_is_paid_at_50_percent` 12 h daytime → 4 h 50 %, 63.00. |
| Sunday/holiday precedence and deltas | `payroll.rs:139-143`: holiday wins over Sunday (matches `docs/engine.md:127`); `holiday_minutes_are_counted_once_and_paid` (8 h → 252.00); Sunday/holiday OT adds to `overtime100` and gets no second bonus (`payroll.rs:150-151`, `docs/engine.md:143-144`). |
| Saturday allowance | flat once/month when a Saturday has worked minutes: `payroll.rs:144-146,182-186`; tests `saturday_flat_with_zero_saturdays` (0 → no line), `saturday_flat_is_paid_once_a_month` (1 → 502.00, 4 → 1258.00); `docs/engine.md:92-97`. |
| Overtime base double-pay | Documented as mirroring the pasek (`docs/engine.md:55-57,156-159`); golden fixture relies on it (brutto 5564.43). Not a bug per contract; flagged only as an open verification note in docs. |
| ZUS employee rates and rounding | `rules.rs:10-13` 9.76 %, 1.5 %, 2.45 %, health 9 %; golden: `556,443 × 976 / 10,000 = 54,308.8368 → 54,309 = 543.09`; `556,443 × 150 / 10,000 = 8,346.645 → 8,347 = 83.47`; `556,443 × 245 / 10,000 = 13,632.8535 → 13,633 = 136.33`; total 762.89; `(556,443 − 76,289) × 900 / 10,000 = 43,213.86 → 43,214 = 432.14`; matches `tests/fixture.rs:131-136`. Accident (wypadkowa) is employer-side and correctly absent. |
| PIT under-26 relief | `payroll.rs:217-219`: `pitUnder26 == true` → 0.00; golden asserts 0.00 (`tests/fixture.rs:137`), `pit_without_under_26_relief` covers the non-under-26 branch (subject to CC-5). |
| PPK | Always `"0.00"` (`payroll.rs:258`), `ppkPercent` ignored (`rules.rs` has no field); documented v1 limit (`docs/engine.md:115,123`). Not a bug. |
| Extras and deductions flow | `payroll.rs:207-210` inBrutto extras become lines before ZUS; `:225-229` net-only extras added after netto and listed; `:232-236` deductions subtracted from netto into doWyplaty and listed; golden `4394.40 + 25.00 − 106.73 = 4287.67` (`tests/fixture.rs:150-152`). |
| Contract types | Core carries no contract-type field; ZUS/health constants are UoP employee rates (`rules.rs:9`), fixture says UoP (`docs/contracts.md:97`), no other contract types are modelled or documented. Not a core bug (feature gap, see `docs/engine.md:117-129`). |
| Polish holiday table (fixed + Easter-based, Corpus Christi) | **Not present in the repo.** Search for `Wielkanoc|Wielkiej Nocy|Corpus|Boże Ciało|Zielone Świątki|Trzech Króli|Wniebowzięcie` returns 0 matches; `Day.holiday` is a bool sent by Kotlin from `settings.holidays` (`MonthRequest.kt:122`), and `Settings.holidays` defaults to `emptySet()` (`MonthRequest.kt:60`), user/sync-supplied only. `docs/engine.md:157` says "holidays are a manual list". N/A for core; no year-handling bug exists because no date/holiday computation exists in Rust. |
| Shift crossing year boundary | Rust never reads dates (`schedule.rs:15` comment, `Day` fields at `:14-24`; `date` is ignored by serde). Kotlin splits shifts by local calendar day (`MonthRequest.kt:85-125`); a Dec 31 → Jan 1 shift arrives as two days with `dow` already computed. No core bug. |
| Input validation: `start == end`, `end < start`, `break > duration` | `schedule.rs:30-35`: `start > end` → error (`bad_requests_come_back_as_json_errors`, `tests/fixture.rs:312-322`); `start == end` is allowed and contributes 0 (contract allows `0 <= start <= end <= 1440`, `docs/contracts.md:65`); `break > duration` clamps to 0 (`schedule.rs:38`, test `unpaid_break_is_subtracted_once_per_day`); negative/huge break are findings CC-2/CC-8. |
| `nightFromMin`/`nightToMin` range | `payroll.rs:118-121` requires both `0..=1440`; error `"night window out of range"`. `from > to` wraps, `from < to` plain interval, `from == to` empty window (not rejected; documented only as wrap/non-wrap at `docs/engine.md:110-111`). |
| Request schema vs Kotlin `MonthRequest` | Field-by-field: `settings` keys sent `rate, minimumRate, nightBase, nightPercent, nightFromMin, nightToMin, overtimeDayPercent, overtimeNightPercent, sundayPercent, holidayPercent, saturdayFlat, breakMinutes, breakPaid, ppkPercent, pitUnder26, pitRate, pitRelief`; Rust `Settings` `rename_all = "camelCase"` covers all except `breakMinutes/breakPaid/ppkPercent`, which Kotlin still sends and serde ignores (by design, `docs/engine.md:107-109,115`); old keys `overtimeFirst2hPercent`/`overtimeBeyondPercent` accepted via `alias` (`rules.rs:26-30`). `days`: `date,dow,holiday,segments[{startMin,endMin}]` vs Rust `Day {dow, holiday, segments, breakMin}` — `date` ignored, defaults `holiday=false, segments=[], breakMin=0`. `bonuses`/`deductions` `{name,amount}` and `extras` `{name,amount,inBrutto,inNetto}` match `NamedInput`/`Extra` (`payroll.rs:37-52`). Semantic mismatch only at `nightBase` value (CC-1). |
| Response schema vs Kotlin `MonthResult.parse` | `payroll.rs:54-112` `rename_all = "camelCase"`: `hours.{worked,night,overtime50,overtime100,sunday,holiday,saturdays}`, `lines[].{label,kind,amount}`, `brutto`, `zus.{emerytalna,rentowa,chorobowa,total}`, `zdrowotna`, `pit`, `ppk`, `netto`, `extras[].{name,amount}`, `deductions[].{name,amount}`, `doWyplaty`, `warnings` — all keys read by `Models.kt:48-72`. `kind` strings match contract list (`wage,saturday,bonus,overtime,night,overtimeBonus,sunday,holiday`); golden test asserts order/kinds (`tests/fixture.rs:112-121`). |
| Error payload format | `lib.rs:45-49`: `{"error": "<message>"}` via `serde_json::json!`; Kotlin `Models.kt:44-47` checks `optString("error")` and throws `CalcError`. `tests/fixture.rs:312-322` covers invalid JSON and bad segment; malformed amount/bad night window return the same shape. Edge: JNI `get_string`/`new_string` failure returns a null `jstring` (`lib.rs:31-39`), which Kotlin would hand to `JSONObject` — only on JNI-level failure, not a JSON path. |

## Test-run result

### 1. Host `cargo test` (default MSVC toolchain) — FAILED TO LINK, 0 tests run

Command: `cd D:/Ai/projects/godzinywyplaty/core && cargo test`
Result: exit code **101**, no test target built. Exact first error:

```text
error: linking with `link.exe` failed: exit code: 1
  = note: "link.exe" "/NOLOGO" "...\\core\\target\\debug\\build\\serde_json/7e67b2013b7622fc\\out\\...\\symbols.o" ... "/OUT:...\\build_script_build.exe" ...
  = note: some arguments are omitted. use `--verbose` to show all linker arguments
  = note: link: extra operand 'D:\\Ai\\projects\\godzinywyplaty\\core\\target\\debug\\build\\serde_json/7e67b2013b7622fc\\out\\build_script_build.build_script_build.b8ba8868a8ea14fd-cgu.0.rcgu.o'
          Try 'link --help' for more information.

note: `link.exe` returned an unexpected error

note: you may need to install Visual Studio build tools with the "C++ build tools" workload

error: could not compile `serde_json` (build script) due to 1 previous error
```

Same error repeated for `serde`, `serde_core`, `zmij`, `quote`, `proc-macro2` (exit 101; matches `docs/audit-2026-12-29/baseline.md:73-112`). Cause: host has no MSVC `link.exe` installed (no VS/Build Tools found; `vswhere` empty), and git-bash resolves `link.exe` to GNU coreutils `/usr/bin/link`.

### 2. Alternate working run — GNU Rust 1.99.1 toolchain, all tests PASS

Because the host has a complete `stable-x86_64-pc-windows-gnu` toolchain (`~/.rustup/toolchains/stable-x86_64-pc-windows-gnu`, `rustc 1.99.1 (58cf8f9c3 2026-10-13)`), the suite was run against the real sources with a separate build dir (no source change):

```bash
cd D:/Ai/projects/godzinywyplaty/core
RUSTC="C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustc.exe" \
RUSTDOC="C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/rustdoc.exe" \
CARGO_TARGET_DIR="D:/Ai/projects/godzinywyplaty/core/target/audit-gnu" \
"C:/Users/Admin/.rustup/toolchains/stable-x86_64-pc-windows-gnu/bin/cargo.exe" test --target x86_64-pc-windows-gnu
```

Observed output (exit 0):

```text
Running unittests src\lib.rs (...godziny_core-b74547ea8e070d84.exe)
running 13 tests
test result: ok. 13 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

Running tests\fixture.rs (...fixture-5f90f58301b72b60.exe)
running 12 tests
test bad_requests_come_back_as_json_errors ... ok
test result: ok. 12 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s

Doc-tests godziny_core
running 0 tests
test result: ok. 0 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s
```

- **Counts: 25 passed, 0 failed, 0 ignored** (13 unit: money 6 + schedule 6 + rules 1; 12 integration in `tests/fixture.rs`; 0 doc-tests; exit 0).
- Unit test names: `money::tests::{parses_scale_2_and_4, fifth_decimal_rounds_half_up, rejects_garbage, percent_fixed_point, rounding_is_half_up_away_from_zero, formats_money_and_hours}`, `schedule::tests::{worked_minutes_sum_segments, unpaid_break_is_subtracted_once_per_day, night_window_wraps_midnight, night_window_does_not_wrap, rejects_out_of_range_segments, overtime_is_the_tail_and_counts_night}`, `rules::tests::parses_rates_into_fixed_point`.
- Integration test names (12): `golden_fixture_matches_the_payslip`, `minimum_rate_needs_four_decimals`, `shift_across_midnight_splits_night_minutes`, `dst_day_segments_still_add_up`, `zero_shifts_are_all_zeros`, `unpaid_break_comes_off_the_day`, `overtime_on_a_working_day_is_paid_at_50_percent`, `saturday_flat_with_zero_saturdays`, `saturday_flat_is_paid_once_a_month`, `pit_without_under_26_relief`, `holiday_minutes_are_counted_once_and_paid`, `bad_requests_come_back_as_json_errors`. Confirms `overtime_beyond_two_hours_is_paid_at_100_percent` (cited by `docs/engine.md:100`) does not exist.
- The temporary `core/target/audit-gnu` build directory was removed after the run; `core/src`, `core/tests` and `core/Cargo.toml` were not modified (`git status --short` before this report: only `?? docs/audit-2026-12-29/` from the audit baseline).

## Notes / limits

- Custom-input dynamic probes (e.g. a throwaway binary calling `godziny_core::summary`) were blocked by the node write scope (only `docs/audit-2026-12-29/core.md` is writable); CC-1..CC-9 custom outputs are therefore source-traced + exact-integer-arithmetic verified, while existing suite execution in §2 is observed output.
- `docs/audit-2026-12-29/baseline.md` recorded core as NOT RUN due to the host linker; the GNU-toolchain run above supplies the missing pre-fix core result (25/25) without touching the host MSVC setup.
- The acceptance criterion `core-tests` is therefore satisfied on the alternate GNU 1.99.1 toolchain; the literal `cargo test` command on the default MSVC 1.100 toolchain still fails at link for an environment reason (no MSVC `link.exe`), not a test assertion.
