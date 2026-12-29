# Contracts — GodzinyWyplaty v1

Everything below is binding for all subagents. Do not change a signature without editing this file.

## Money and units

- All money crosses the JNI boundary as a **decimal string**: `"31.50"`, `"27.3073"`, `"0"`.
  No floats anywhere. Rust parses the string into `i64` units of 1/10000 zł and returns the same.
- Hours are decimal strings with 2 dp: `"8.00"`, `"0.50"`.
- Kotlin user input is `BigDecimal`-parsed to a canonical string (scale 2 or 4), never `Float`.

## JNI surface (only two functions)

```kotlin
object NativeCalc {
    external fun add(a: Long, b: Long): Long            // smoke test
    external fun summary(requestJson: String): String   // JSON in -> JSON out
}
```

`summary` is pure: same input -> same output, no I/O, no clock, no locale.

## Request JSON

```json
{
  "settings": {
    "rate": "31.50",
    "minimumRate": "27.3073",
    "nightBase": "minimum",
    "nightPercent": "20",
    "nightFromMin": 1320,
    "nightToMin": 360,
    "overtimeDayPercent": "50",
    "overtimeNightPercent": "100",
    "sundayPercent": "100",
    "holidayPercent": "100",
    "saturdayFlat": "250.00",
    "breakMinutes": 30,
    "breakPaid": true,
    "ppkPercent": "2",
    "pitUnder26": true,
    "pitRate": "12",
    "pitRelief": "300.00"
  },
  "days": [
    {
      "date": "2026-10-01",
      "dow": 4,
      "holiday": false,
      "segments": [ { "startMin": 360, "endMin": 1080 } ]
    }
  ],
  "bonuses":     [ { "name": "Premia jakościowa", "amount": "163.64" } ],
  "extras":      [ { "name": "Ekwiwalent za pranie", "amount": "25.00", "inBrutto": false, "inNetto": true } ],
  "deductions":  [ { "name": "MultiSport", "amount": "106.73" } ]
}
```

Rules of the request:

- `nightBase`: the app stores and syncs `"minimum"` or `"own"`; the engine uses the own `rate` when
  the wire value is `"own"` or its legacy alias `"rate"` (the client currently maps `"own"` to
  `"rate"` on the wire) and `minimumRate` for anything else, including `"minimum"` and a missing value.
- `dow`: 1 = Monday … 7 = Sunday. **Kotlin computes it**, Rust never reads dates.
- `segments` are already split at local midnight by Kotlin: a 22:00–06:00 shift becomes
  `{startMin:1320,endMin:1440}` on day 1 and `{startMin:0,endMin:360}` on day 2.
  `startMin`/`endMin` are minutes from local midnight, `0 <= x <= 1440`.
- Break minutes are subtracted once per **shift**: when `breakPaid == false` Kotlin trims them off
  the end of the shift (spilling into the preceding day segment if the last one is shorter) and
  drops empty segments; when `breakPaid == true` the request is unchanged and `breakMin` is 0.
  A day may also carry `breakMin` directly (unpaid minutes): the engine trims it off the tail of the
  day's last segment, spilling backwards into earlier segments (clamped at 0), before worked, night
  and overtime are computed. Kotlin itself does not send `breakMin` on days.
- Validation: `dow` is `1..=7`, `breakMin >= 0`, money amounts (rates, `saturdayFlat`, `pitRelief`,
  bonuses, extras, deductions) are non-negative, percents are `0..=100`, segments satisfy
  `0 <= startMin <= endMin <= 1440`, and the night window is inside `0..=1440`; any violation returns
  `{"error": "..."}` and never panics.
- `extras` with `inBrutto:false, inNetto:true` are added after netto (clothing, meals).
- `deductions` are subtracted from netto to get `doWyplaty` (MultiSport, PPK advance, union).
- Rounding: each money line is rounded half-up to grosz once; the totals are sums of rounded lines.

## Response JSON

```json
{
  "hours": { "worked": "144.00", "night": "48.00", "overtime50": "4.00", "overtime100": "0.00",
             "sunday": "0.00", "holiday": "0.00", "saturdays": 4 },
  "lines": [ { "label": "Wynagrodzenie zasadnicze", "kind": "wage|night|overtime|overtimeBonus|saturday|sunday|holiday|bonus", "amount": "4536.00" } ],
  "brutto": "5564.43",
  "zus": { "emerytalna": "543.09", "rentowa": "83.47", "chorobowa": "136.33", "total": "762.89" },
  "zdrowotna": "432.14",
  "pit": "0.00",
  "ppk": "0.00",
  "netto": "4394.40",
  "extras": [ { "name": "Ekwiwalent za pranie", "amount": "25.00" } ],
  "deductions": [ { "name": "MultiSport", "amount": "106.73" } ],
  "doWyplaty": "4287.67",
  "warnings": []
}
```

Order of `lines` mirrors the payslip: base, DWS/saturday, bonuses, overtime base, night, overtime bonus,
Sunday/holiday, extras with `inBrutto:true`.

## Golden fixture (must match to the grosz)

October 2026, UoP, under 26, rate 31.50, minimum 27.3073, 144 h worked, 4 h overtime at 50 % (two days, 2 h each),
48 night hours, 4 Saturdays:

| line | value |
|---|---|
| Wynagrodzenie zasadnicze | 4536.00 |
| Dodatek DWS (sobota) | 250.00 |
| Premia jakościowa | 163.64 |
| Premia frekwencyjna | 163.64 |
| Wyn. godziny nadliczbowe (base) | 126.00 |
| Wyn. godziny nocne | 262.15 |
| Dodatek nadliczbowe 50 % | 63.00 |
| **brutto** | **5564.43** |
| emerytalna 9.76 % | 543.09 |
| rentowa 1.5 % | 83.47 |
| chorobowa 2.45 % | 136.33 |
| zdrowotna 9 % | 432.14 |
| PIT | 0.00 (ulga dla młodych) |
| **netto** | **4394.40** |
| Ekwiwalent za pranie (+25.00, вне brutto) | |
| MultiSport (−106.73) | |
| **do wypłaty** | **4287.67** |

Note the night rate: 27.3073 × 20 % = 5.46146 → 5.4615/h × 48 = 262.15. A 27.31 constant yields 262.18
and fails the fixture — that is why the request carries 4 dp.

## Kotlin packages (disjoint write zones)

| package | owner | contents |
|---|---|---|
| `pl.godzinywyplaty` | parent | `MainActivity`, `NativeCalc` (JNI bridge; kept as `pl.godzinywyplaty.NativeCalc` in ProGuard) |
| `pl.godzinywyplaty.core` | parent | `Money`, `Models` (`MonthResult`), `MonthRequest`, `PlanMath` |
| `pl.godzinywyplaty.data` | C | `Shift`, `Settings`, `ShiftStore`, `SettingsStore`, `Repository` |
| `pl.godzinywyplaty.ui.theme` | B | `PaperTheme`, colors, type, shapes, `PaperBackground` |
| `pl.godzinywyplaty.ui.components` | B | `PaperCard`, `PaperButton`, `IconSticker`, `PaperInput`, `Pill`, `Segmented`, `TapPress` |
| `pl.godzinywyplaty.ui.screens` | C | `HomeScreen`, `MonthScreen`, `AddShiftScreen`, `CalendarScreen`, `SettingsScreen`, `PayslipScreen`, `AppNav` |
| `pl.godzinywyplaty.payslip` | D | `PayslipOcr`, `PayslipParser`, `Reconcile` |
| `pl.godzinywyplaty.notify` | C | `Reminder`, `ReminderReceiver` |
| `pl.godzinywyplaty.widget` | C | `MonthWidget`, `MonthWidgetReceiver` |

The parent owns: `MainActivity`, `build.gradle`, `AndroidManifest.xml`, `res/values*/strings.xml` merge,
`.cargo`, signing, APK assembly.

## Component API (B promises this to C)

```kotlin
@Composable fun PaperBackground(content: @Composable BoxScope.() -> Unit)
@Composable fun PaperCard(tilt: Float = -1.2f, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit)
@Composable fun PaperButton(text: String, onClick: () -> Unit, kind: BtnKind = BtnKind.Primary, enabled: Boolean = true, modifier: Modifier = Modifier)
@Composable fun IconSticker(symbol: String, onClick: (() -> Unit)? = null, contentDescription: String? = null)
@Composable fun PaperInput(value: String, onValueChange: (String) -> Unit, label: String, keyboard: KeyboardType = Text, suffix: String? = null)
@Composable fun Pill(text: String, accent: Boolean = false)
@Composable fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit)
@Composable fun PaperChip(text: String, selected: Boolean, onClick: () -> Unit)
@Composable fun EmptyState(emoji: String, title: String, line: String, action: String? = null, onAction: (() -> Unit)? = null)
```

## Non-negotiables

- Kotlin never does payroll arithmetic beyond splitting shifts and formatting.
- Rust never touches `System.currentTimeMillis`, timezones, or files.
- No new Gradle dependency without the parent's approval (Compose BOM, activity-compose, core-ktx,
  lifecycle-runtime-compose, ML Kit text-recognition only).
- Every user-visible string lives in `res/values/strings.xml` (PL default) with `values-en`,
  `values-uk`, `values-ru`; no hardcoded Polish in Kotlin except log tags.
