# Payroll engine (Rust core)

`core/src/{money,rules,schedule,payroll}.rs`, entry point `summary(&str) -> String`.
Pure: no clock, no I/O, no locale, no `f64`. The contract is `docs/contracts.md`; this file
explains how the engine implements it and what the golden fixture proves.

## Units and rounding

| stage | representation |
|---|---|
| request money strings (`"27.3073"`) | `i64` units of 1/10000 zł (`money::parse`) |
| percents (`"9.76"`, `"20"`, `"100"`) | fraction × 10000 (`976`, `2000`, `10000`) |
| every payslip line | `i64` grosz, rounded once, half-up away from zero |
| brutto / ZUS total / netto / do wypłaty | sums of already-rounded lines |

Every line is computed as one exact rational in `i128` and rounded exactly once, when the line is
created (`money::round_div`). There is no "round to 4 dp, then to grosz" double step, so a line
worth 262.1549 zł pays 262.15, not 262.16.

Hours in the response are display-only (`minutes × 100 / 60`, half-up). Money never goes through
the displayed hours; it uses the exact minutes, so `worked` × `rate` may differ from the base line
by a grosz when a month has non-whole minutes.

## Formulas

Notation: `m` minutes, `rate`/`minRate` in 1/10000 zł per hour, `p` fraction × 10000, all divisions
below are the single half-up rounding of the line.

```
segments       = the day's segments with breakMin trimmed off the tail of the last one, spilling
                 backwards into earlier segments (clamped at 0); worked, night and overtime are
                 all computed from this normalised view
day worked     = Σ(segment.endMin - startMin)
night          = Σ overlap(segment, [nightFrom,1440) ∪ [0,nightTo))   (window wraps when from > to)
day overtime   = max(0, worked - 480)                            (480 = 8 h daily norm)
art. 151¹ (payroll.rs): the overtime tail of each day is classified by where it falls —
  ordinary day and Saturday:
    ot_night     = minutes of the day's overtime tail inside the night window
    ot50         = day overtime - ot_night
    ot100        = ot_night
    ot_bonus_num += ot50 × p_ot_day + ot_night × p_ot_night      (minutes × percent)
  Sunday and holiday:
    ot100        += day overtime         (no separate overtime bonus: the Sunday/holiday
                                          supplement below already pays 100 % for every hour)
overtime50     = Σ ot50 over the month    (display hours; p_ot_day = overtimeDayPercent, default 50)
overtime100    = Σ ot100 over the month   (display hours; p_ot_night = overtimeNightPercent, default 100)

base           = m_worked   × rate / (60 × 100)
overtime base  = m_ot       × rate / (60 × 100)          (m_ot = overtime50 + overtime100)
night          = m_night    × nightRate × p_night / (60 × 10000 × 100)
overtime bonus = ot_bonus_num × rate / (60 × 10000 × 100)
sunday         = m_sunday   × rate × p_sunday  / (60 × 10000 × 100)
holiday        = m_holiday  × rate × p_holiday / (60 × 10000 × 100)
saturday       = saturdayFlat (grosz) once a month, if any Saturday was worked

brutto         = Σ all lines above (bonuses and extras with inBrutto:true are lines too)
zus_em         = 9.76 % of brutto     (rounded)
zus_ren        = 1.5  % of brutto     (rounded)
zus_cho        = 2.45 % of brutto     (rounded)
zus_total      = zus_em + zus_ren + zus_cho
zdrowotna      = 9 % of (brutto - zus_total)            (rounded)
pit            = 0 if pitUnder26, else max(0, 12 % of (brutto - zus_total - pitRelief))
netto          = brutto - zus_total - zdrowotna - pit + Σ extras(inNetto && !inBrutto)
doWyplaty      = netto - Σ deductions
```

`nightRate` is `rate` when the wire field `nightBase` is `"own"` (the stored value for the "Własna"
own-rate setting) or its legacy alias `"rate"`; it is `minRate` for anything else, including
`"minimum"` and a missing/empty value.

Paid hours are inside `base` (night, overtime and Saturday hours all count), exactly like the real
slip; the night allowance, overtime base and overtime bonus are separate lines on top of it — the
fixture's brutto is the sum of all seven lines, which only closes this way.

`hours.saturdays` counts Saturdays (dow = 6) with worked minutes. Saturday and Sunday work also sit
inside `base`; `sunday`/`holiday` add the configured percentage on top.

`lines` order: base wage → Saturday flat → bonuses (request order) → overtime base → night →
overtime bonus → Sunday → holiday → extras with `inBrutto:true`. A line is emitted only when its
quantity is non-zero, so a month with no nights has no night line. The overtime-bonus label is
"Dodatek nadliczbowe 50 %" while every overtime chunk is at the ordinary-day (overtimeDayPercent)
rate, and plain "Dodatek nadliczbowe" once a 100 % chunk (night/Sunday/holiday overtime) exists
(one line either way).

## What the golden fixture proves

Request (`core/tests/fixture.rs`): October 2026, rate 31.50, minimum 27.3073, under 26,
20 × 8 h of days adjusted to 144 h, 6 night shifts 22:00–06:00 (48 h night), two 10 h days
(2 h overtime each), 4 worked Saturdays, two 163.64 bonuses, 25.00 net extra, 106.73 deduction.

| check | arithmetic | result |
|---|---|---|
| base | 144 h × 31.50 | 4536.00 |
| Saturday flat | flat once a month | 250.00 |
| overtime base | 4 h × 31.50 | 126.00 |
| night | 48 h × 27.3073 × 20 % = 262.15008 | 262.15 |
| overtime bonus | 2 h × 31.50 × 50 % on each of two days | 63.00 |
| brutto | sum of the seven rounded lines | 5564.43 |
| ZUS | 9.76 % / 1.5 % / 2.45 % of brutto | 543.09 / 83.47 / 136.33 → 762.89 |
| zdrowotna | 9 % × (5564.43 − 762.89) = 432.1386 | 432.14 |
| PIT | under 26 → 0 (otherwise 12 % × 4501.54 = 540.18) | 0.00 |
| netto | 5564.43 − 762.89 − 432.14 + 25.00 | 4394.40 |
| do wypłaty | 4394.40 − 106.73 | 4287.67 |

`minimum_rate_needs_four_decimals` reruns the same request with `minimumRate: "27.31"` and asserts
the night line becomes **262.18** (27.31 × 20 % × 48 = 262.176) and brutto 5564.46. That is why the
request carries 4 dp; the 2 dp constant cannot reproduce the slip.

Two readings the fixture rules out, and what the engine does instead:

- **Saturday flat is a monthly flat, not `flat × count`.** The fixture has 4 Saturdays, a 250.00
  setting and a 250.00 line; `4 × 250.00` would be 1000.00 and brutto would be 6314.43. The engine
  pays the flat once when at least one Saturday was worked (`saturday_flat_is_paid_once_a_month`
  pins 1 → 502.00 and 4 → 1258.00 for 8 h Saturdays).
- **The 4 overtime hours are 2 h on each of two days, not 4 h on one day.** Under the art. 151¹
  model (1.2.1) ordinary-day overtime is 50 % in full, so the fixture line is 63.00 (4 h × 50 %)
  whichever way it is split; `overtime_on_a_working_day_is_paid_at_50_percent` pins a 12 h ordinary
  day (`overtime50 = "4.00"`, `overtime100 = "0.00"`, bonus 63.00). Only overtime at night, on
  Sundays or on holidays is paid at 100 %.

## Request handling

- Kotlin owns dates, `dow` and shift splitting. `date` is ignored. Segments must satisfy
  `0 <= startMin <= endMin <= 1440`, otherwise the whole response is `{"error": "bad segment …"}`.
- Validation: `dow` must be `1..=7`, `breakMin >= 0`, every money amount (`rate`, `minimumRate`,
  `saturdayFlat`, `pitRelief`, bonuses, extras, deductions) must be non-negative, every percent must
  be in `0..=100`, and the night window must sit in `0..=1440`; any violation returns
  `{"error": "..."}` instead of a result.
- Break: Kotlin trims the unpaid break off the last segments itself and sends no `breakMin`, and the
  engine does not read `breakMinutes`/`breakPaid`. A day may still carry an optional `breakMin`
  (unpaid minutes, default 0): the engine trims it off the tail of the day's last segment, spilling
  backwards into earlier segments (clamped at 0), before worked, night and overtime are computed —
  the fixture does not send it.
- `nightFromMin`/`nightToMin` come from settings; `from > to` wraps midnight, `from < to` is a
  plain interval (used by `night_window_does_not_wrap`).
- Unknown request fields are ignored; missing `days`/`bonuses`/`extras`/`deductions` are empty.
- Any parse/validation failure returns `{"error": "..."}` and never panics — release builds use
  `panic = "abort"`, so a panic inside JNI would kill the app.
- `ppk` is always `"0.00"`: PPK is not deducted in v1.

## Known limits

- Employer-specific rules are not modelled: no `inBrutto` extra is included in the ZUS/PIT base
  beyond being a line, no author's-cost rules, no minimum-wage top-up, no seniority allowance.
- No L4/sick leave, no urlop/wypowiedzenie averages, no absence or part-time (1/2 etatu) norm; the
  daily norm is fixed at 480 minutes and every month is treated as fully worked.
- No PPK: neither the employee part (2 %) nor the employer part (1.5 %) is computed or deducted.
- PIT is the flat 12 % of (brutto − ZUS − relief) with no `koszty uzyskania przychodu`, no 32 %
  bracket and no annual reconciliation; `pitUnder26` only zeroes it.
- ZUS/health percentages are 2026 constants in `rules.rs`, not settings.
- A holiday falling on a Sunday counts as holiday only (no double Sunday + holiday allowance).
- Sunday/holiday work earns the configured percentage of the hourly rate, not a day's flat; there is
  no separate overtime treatment for Sundays or holidays.
- Hours in the response are rounded to 2 dp for display; the money uses exact minutes.


## Overtime model (changed in 1.2.1)

Replaced the "first 2 h at 50 %, beyond at 100 %" rule with **art. 151¹ §1 Kodeksu pracy**:

- **50 %** — overtime on an ordinary working day (`overtimeDayPercent`, default 50);
- **100 %** — overtime at night, on Sundays and on holidays (`overtimeNightPercent`, default 100).

Implementation: `Day::overtime(norm, night_window)` takes the **tail** of the day's worked minutes
(overtime is what happens after the 8-hour norm) and returns `(total, night_minutes)`; `payroll.rs`
classifies the tail, so a night shift's overtime is 100 % while the same hours at 06:00–18:00 are 50 %.
Sunday/holiday overtime receives **no separate bonus**: those hours already get the 100 %
Sunday/holiday supplement, and paying both would double-count.

Provenance of the numbers — do not "fix" these without evidence:

| value | source |
|---|---|
| 50 % / 4 h / 63,00 zł | the October 2026 pasek (`I. godz. 50% = 4,00`, `Dodatek nadliczbowe 50% = 63,00`) |
| night 20 % / 48 h / 262,15 zł | the pasek; the 27,3073 base was reverse-engineered from it |
| 100 % for night/Sunday/holiday | art. 151¹ §1 pkt 1 (statute), **not** the pasek — the slip has no such lines |
| Saturday flat 250 zł | assumed from `Dodatek DWS 250,00`; DWS is not explained on the slip — **unverified** |
| Sunday/holiday supplement on all hours | statute assumes those are non-working days for her; the app cannot know her schedule |

Limits that remain: overtime is counted per calendar day (no 40-hour weekly or period average),
holidays are a manual list, and the double base (normal wage covers all hours **and** a separate
`Wyn. godziny nadliczbowe` line pays the overtime hours again) mirrors the pasek's structure — verify
once with the employer whether the 144 h already include the 4 overtime hours.
