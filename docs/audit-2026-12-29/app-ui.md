# Android UI / resource layer — bug audit (2026-12-29)

Read-only audit. No source or resource file was modified. Revision `6d573b5` (`master`, branch HEAD at audit time). No Gradle / emulator run in this task: every finding is from source reading, except where an earlier recorded emulator run (`docs/test-report-emulator.md`) is cited.

Scope inspected: `app/src/main/java/pl/godzinywyplaty/ui/screens/*` (AppNav, Home, Month, Calendar, AddShift, Settings, ScreenKit, account/AccountScreen), `ui/components/*`, `ui/theme/*`, `payslip/PayslipScreen.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `res/xml/*`, `res/layout/widget_month.xml`, `res/values*/strings*.xml` (pl/en/uk/ru), plus `widget/MonthWidget.kt`, `AppLocale.kt`, `core/Models.kt`, `core/PlanMath.kt`, `core/MonthRequest.kt` (Kotlin package `pl.godzinywyplaty.core`, cited below by basename as `Models.kt`, `PlanMath.kt`, `MonthRequest.kt`), `data/Repo.kt`, `auth/AuthClient.kt`, `auth/AuthApi.kt`, and the Rust core/server files (`core/src/*.rs`, `server/src/**`) needed to confirm behaviour.

Status legend: **VERIFIED** = confirmed from the cited code/line (or a recorded emulator result). **SUSPECTED** = plausible but not executed. Severity: S1 = wrong money / crash / permanent data loss, S2 = major functional defect or lost user work, S3 = minor / a11y / copy / edge.

Already-fixed items re-checked, not re-reported: G-V9 (calendar day rows clickable — `Calendar.kt:131-138`, `ScreenKit.kt:479-482`), G-V10 (`MainActivity.kt:34-37`), G-V11 (`AppNav.kt:102-107`, `Home.kt:50-56`).

## Summary

| ID | Sev | Area | file:line | What is wrong | Status |
|---|---|---|---|---|---|
| AU-1 | S1 | Settings / pay rules | `Settings.kt:105-109` vs `MonthRequest.kt:43,49`, `MonthRequest.kt:132,136`, `core/src/rules.rs:22,61,63` | "Dodatek nocny" field edits `overtimeNightPercent`; `nightPercent` is unreachable and never shown | VERIFIED |
| AU-2 | S2 | Back handling (G-V8) | `AppNav.kt:128`; routes at `:145,:157,:172,:186` | System Back handled only on Account; Month/Add/Calendar/Payslip exit the app | VERIFIED |
| AU-3 | S2 | Payslip state | `AppNav.kt:88,89-99`; `PayslipScreen.kt:211` | OCR result + edit draft are `remember`, lost on rotation; in-flight OCR cancelled | VERIFIED |
| AU-4 | S2 | Calendar plan overwrite | `Calendar.kt:277-278`; `PlanMath.kt:57-65` | Re-plan with "Nadpisz zaplanowane" creates duplicate planned shifts (random id seed) | VERIFIED |
| AU-5 | S2 | Midnight / month boundary | `MainActivity.kt:47`; `AppNav.kt:101,84`; `Calendar.kt:55` | `month` and `today` are frozen in `remember` while the activity stays alive | VERIFIED |
| AU-6 | S2 | AddShift | `AddShift.kt:56,158`; `strings_screens.xml:67` | No UI control binds `planned`; a planned shift can never be turned into a worked one | VERIFIED |
| AU-7 | S2 | Settings recomposition | `ScreenKit.kt:263`; `Settings.kt:105-109,121-125` | `ValidatedInput` keeps stale text when `initial` changes; duplicate field shows old value | VERIFIED |
| AU-8 | S2 | Calc error surfacing | `AppNav.kt:106-107,145-155`; `Month.kt:37-44`; `PayslipScreen.kt:72-79`; `MonthWidget.kt:47-59` | Calc failure banner exists only on Home; Month/Payslip/Widget silently show 0 | VERIFIED |
| AU-9 | S3 | i18n / a11y hardcoded | `Paper.kt:452`; `WheelTimePicker.kt:180,196,222,225,229`; `Settings.kt:205` | Polish/English strings hardcoded; translated `time_hours`/`time_minutes` unused | VERIFIED |
| AU-10 | S3 | i18n core labels | `Month.kt:102`; `core/src/payroll.rs:11-18` | Core `lines[].label` are Polish-only, shown verbatim in EN/UK/RU | VERIFIED |
| AU-11 | S3 | Widget freshness | `MonthWidget.kt:25-28`; `res/xml/widget_info.xml:9` | Widget never refreshed after a save or language switch; stale until next midnight | VERIFIED |
| AU-12 | S3 | Account / rotation | `AccountScreen.kt:81,86-97,109,187` | Non-secret state and in-flight requests reset/cancelled on rotation | VERIFIED |
| AU-13 | S3 | Bottom tab bar | `AppNav.kt:200,213` | Tabs shown on Add/Payslip, Home tab highlighted; tapping one discards the Add form | VERIFIED |
| AU-14 | S3 | Account error copy | `AccountScreen.kt:610-619`; `server/src/auth/handlers.rs:181-187` | Wrong verification code → "link expired"; `server_error`/`http_404` → "no internet" | VERIFIED |
| AU-15 | S3 | Dark cold start | `res/values/themes.xml:4`; `MainActivity.kt:39-42` | Theme windowBackground is light; dark-mode cold start flashes cream | VERIFIED |
| AU-16 | S3 | SwipeToAddRow | `SwipeToAddRow.kt:53-54,123-137` | KDoc says a plain tap fires add; no `clickable`, tap does nothing | VERIFIED |
| AU-17 | S3 | Additions staleness | `MainActivity.kt:48`; `Repo.kt:47-60` | `additions` remembered only on `(shifts, month)`; sync-pulled additions doc not shown | VERIFIED |
| AU-18 | S3 | Account copy/UX | `AccountScreen.kt:416,303` | "Nie mam konta?" link calls `onBack` and leaves the Account screen | VERIFIED |

## Findings

### AU-1 (S1) Settings: "Dodatek nocny" writes the wrong setting; `nightPercent` is unreachable — VERIFIED

**Where:** `app/src/main/java/pl/godzinywyplaty/ui/screens/Settings.kt:105-109`

```kotlin
PercentField(
    label = stringResource(R.string.set_night_percent),      // "Dodatek nocny"
    initial = settings.overtimeNightPercent,                 // <-- wrong field
    onCommit = { onChange(settings.copy(overtimeNightPercent = it)) },
)
```

**What is wrong:** the night section's "Dodatek nocny" (night supplement, `set_night_percent`, `strings_screens.xml:98`) is bound to `overtimeNightPercent`. The real night-supplement field `Settings.nightPercent` (`MonthRequest.kt:43`, default `"20"`) is sent to Rust (`MonthRequest.kt:132`) and used for the night allowance (`core/src/rules.rs:61`, `core/src/payroll.rs:163-167`; `docs/engine.md:79` "night 48 h × 27.3073 × 20 % = 262.15") but **no control anywhere in the app reads or writes it** (`grep nightPercent app/src/main/java` → only Models/SettingsStore/MonthRequest). The overtime section's own field (`Settings.kt:121-125`, `set_ot_night`) binds the same `overtimeNightPercent`.

**Trigger + consequence:** open Settings → "Noc" section already shows `100` (the overtime-night default) as "Dodatek nocny", not `20` (the actual night supplement). A user who "corrects" it to the statutory 20 % is actually lowering `overtimeNightPercent` from 100 % to 20 % → overtime at night/Sunday/holiday is then underpaid (wrong money). Conversely the night allowance can never be changed from 20 %. Both fields editing one setting is also the stale-display trigger in AU-7.

**Suggested fix:** `initial = settings.nightPercent`, `onCommit = { onChange(settings.copy(nightPercent = it)) }`. The label `set_ot_helper` under the Night section (`Settings.kt:111`) currently quotes the art. 151¹ overtime rule and belongs with the overtime section, not here (copy mismatch).
**Regression check:** extend the existing JVM `AccountAuthUiTest`-style approach is not applicable (Compose); add a small pure helper/test that asserts the field-to-property mapping (e.g. extract `Settings.copyNightPercent`) or an instrumentation test: set "Dodatek nocny" to 25 → `repo.settings.value.nightPercent == "25"` and `overtimeNightPercent` unchanged.

### AU-2 (S2) System Back on sub-screens exits the app (G-V8 confirmed) — VERIFIED

**Where:** `AppNav.kt:128`

```kotlin
BackHandler(enabled = route == Route.Account) { route = Route.Settings }
```

Only `Route.Account` is handled. Every other route falls through to the Activity default (finish → app goes to launcher/recents), even where the screen shows a header back arrow or a Back button.

**Affected screens (all confirmed from code; the emulator report `docs/test-report-emulator.md:47` records "System Back on sub-screens (G-V8 suspected) — FAIL (minor) — exits app; header back works"):**

| Route | Screen | Header back target (ignored by system Back) | Entry points |
|---|---|---|---|
| `Route.Month` (`AppNav.kt:145`) | `MonthScreen` (`Month.kt:54` `IconSticker("←", onBack, …)`) | `Route.Home` (`AppNav.kt:149`) | Home hero card |
| `Route.Add` (`AppNav.kt:157`) | `AddShiftScreen` (`AddShift.kt:71`) | `Route.returnTo` (`AppNav.kt:169`) | Home swipe rows, Month rows, Calendar day detail |
| `Route.Calendar` (`AppNav.kt:172`) | `CalendarScreen` (`Calendar.kt:72`) | `Route.Home` (`AppNav.kt:179`) | bottom tab, and has a back arrow |
| `Route.Payslip` (`AppNav.kt:186`) | `PayslipScreen` (`PayslipScreen.kt:109` `PaperButton(payslip_back, onBack)`) | `Route.Month` (`AppNav.kt:196`) | Month "Sprawdź pasek" button |

Top-level `Home` and `Settings` exiting on Back is platform-standard and not a defect. Dialog sheets (`PickerSheet`, `ScreenKit.kt:338-339`) dismiss correctly through `Dialog.onDismissRequest`.

**Trigger + consequence:** on AddShift (new or edit) press system Back instead of the header arrow → activity finishes; the whole form (times, break, note, new-shift values) is discarded with no save/discard prompt. On Payslip, Back closes the app instead of returning to Month. On Month/Calendar, Back leaves the app even though a visible "←" returns Home.

**Suggested fix:** one additional `BackHandler` covering the non-tab sub-screens, mirroring each screen's `onBack`:
`BackHandler(enabled = route != Route.Home && route != Route.Settings && route != Route.Account) { route = when (route) { Route.Month -> Route.Home; Route.Add -> returnTo; Route.Calendar -> Route.Home; Route.Payslip -> Route.Month; else -> Route.Home } }` (keeping the existing Account handler or folding it into the same `when`).
**Regression check:** emulator: from AddShift/Calendar/Month/Payslip press `adb shell input keyevent KEYCODE_BACK` → expect previous route, `pidof` still alive, no FATAL.

### AU-3 (S2) Payslip OCR result and edit draft are lost on rotation — VERIFIED

**Where:** `AppNav.kt:88` (`var payslipState by remember { mutableStateOf<PayslipUiState>(PayslipUiState.Idle) }`), `AppNav.kt:89-99` (OCR launched in `rememberCoroutineScope()`), `PayslipScreen.kt:211` (`var draft by remember(initial) { mutableStateOf(initial) }`).

**What is wrong:** `payslipState` is plain `remember`, not `rememberSaveable` and not in a ViewModel. `PayslipUiState.Editing` holds the parsed `ParsedPayslip` (values + OCR `rawText`), and every keystroke's value lives only there (`PayslipScreen.kt:237-241` calls `onManualEdit(next)` → `AppNav.kt:194`). `draft` is derived from `state.payslip`, so it is lost with it. `rememberCoroutineScope()` is cancelled when the composition is disposed on configuration change, so an OCR scan running at rotation is also aborted.

**Trigger + consequence:** Month → "Sprawdź pasek" → pick a photo → wait for the form → rotate the phone → the screen is back at `Idle` ("Dodaj zdjęcie paska"); all recognised and hand-typed values are gone and the photo must be re-picked (or re-typed). Rotate while on "Odczytuję pasek…" → result is dropped and the screen returns to Idle.

**Suggested fix:** hoist the payslip state into a `ViewModel` (`viewModelScope` for OCR, survives configuration change), or give `PayslipUiState` a `Saver`/`rememberSaveable(stateSaver = …)` (Editing → field values + confidences + `rawText`; Scanning → re-launch or downgrade to Idle). Run `PayslipOcr.recognize` in a scope that is not tied to the composition.
**Regression check:** JVM test for the Saver/mapping round-trip; emulator: start scan, `adb shell settings put system user_rotation 1` (or rotate), verify form values persist and screen is not Idle.

### AU-4 (S2) Re-planning with "Nadpisz zaplanowane" duplicates planned shifts — VERIFIED

**Where:** `Calendar.kt:276-279` (random seed per Apply), `PlanMath.kt:57-65` (`buildShifts`), `Repo.kt:70-75` (`saveShifts` → `upsert` keyed by `id`).

```kotlin
val seed = java.util.UUID.randomUUID().toString().take(8)
onApply(buildShifts(result, request, seed))
```
```kotlin
// PlanMath.kt:57  "Ids are deterministic, so re-planning a day replaces instead of duplicating."
id = "plan-$idSeed-$date",
```

**What is wrong:** `buildShifts` puts the random `idSeed` into the row id. `Repo.saveShifts` upserts by `id` only. `resolvePlan` with `overwritePlanned = true` returns dates that already have planned rows (`PlanMath.kt:45-52` counts them in `toOverwrite` but does not emit the old ids to delete). So the new rows get new ids (`plan-<newSeed>-<date>`) and the old planned rows (`plan-<oldSeed>-<date>`) stay → two planned shifts per date. The KDoc's "deterministic id" premise is broken by the only caller (`Calendar.kt:277` is the only `buildShifts` call site in `app/src/main`).

**Trigger + consequence:** Calendar → long-press/drag a range (e.g. Mon–Sat) → PlanSheet → Apply. Repeat the same range, switch "Nadpisz zaplanowane" on → Apply. Every day in the range now has two "planowana" rows in Calendar day detail and two shifts in `shifts.json`; `Home` "Następna zmiana" shows one of them. Nothing in the UI de-duplicates. (Non-overwrite re-plans skip planned dates, so they don't duplicate.)

**Suggested fix:** drop the seed from the id (`id = "plan-$date"`) so re-planning replaces the row, **or** in `Calendar.kt` build the apply list as the new shifts plus tombstones for existing planned shifts whose date is in `result.dates` (and do a second update for rows created by older seeded ids). Keep whichever id rule `PlanMath` documents.
**Regression test (JVM, pure):** in `PlanMathTest`: plan range with `seed = "a"` → `resolvePlan(overwrite = true)` again with `seed = "b"` → simulate `saveShifts` upsert map → assert one row per date (currently 2).

### AU-5 (S2) Current month and `today` never advance while the activity stays alive — VERIFIED

**Where:** `MainActivity.kt:47` `val month = remember { YearMonth.now() }`; `AppNav.kt:101` `val today = remember { LocalDate.now() }`; `AppNav.kt:84` `calMonthStr` seeded from that month; `Calendar.kt:55` `val today = remember { LocalDate.now() }`; `Home.kt:139` computes `LocalDate.now()` but only when recomposed.

**What is wrong:** all of these are captured once per composition/activity. An Activity that is merely backgrounded is not recreated, so `month` stays the month of first composition. `remember` does not re-evaluate on resume, and there is no midnight ticker / lifecycle observer. (`calc` at `AppNav.kt:103` and `additions` at `MainActivity.kt:48` are keyed to this frozen `month`.)

**Trigger + consequence:** leave the app in Recents over New Year (or over any midnight). Reopen on 1 Jan: Home hero still says "Do wypłaty w grudniu 2026" and shows December totals; `nextShift` still filters from 31 Dec; Month shows December; Calendar opens on December. If a new shift is saved, it goes to January in storage but the screen still computes December, so the new shift appears nowhere until the activity is recreated (rotate or kill the app). Same at any midnight for the Home "Dziś/Jutro" rows and `today` ring when recomposition is triggered by an unrelated state change.

**Suggested fix:** hold `today` in a state refreshed on `Lifecycle.Event.ON_RESUME` (and optionally schedule the next midnight boundary via `LaunchedEffect` delay), derive `month = YearMonth.from(today)`, pass `today` down to `AppNav`/`Calendar` instead of each screen reading the clock, and reset `calMonthStr` when the derived month changes (or only keep a user-chosen month while it differs from the default).
**Regression check:** emulator with `adb shell date`/`date -s` (or `adb shell cmd alarm` + resume) across a month boundary; JVM: not applicable (clock), unless a clock/state holder is extracted and unit-tested.

### AU-6 (S2) AddShift has no `planned` control — planned shifts cannot be converted to worked — VERIFIED

**Where:** `AddShift.kt:56` declares `var planned by rememberSaveable(stateKey) { mutableStateOf(initial?.planned ?: false) }` and `AddShift.kt:158` saves `planned = planned`, but the composable body (`AddShift.kt:62-207`) never renders a control that changes it. `strings_screens.xml:67` (`add_planned` "Zaplanowana") exists and is translated in all four locales (`values-en:62`, `values-uk:62`, `values-ru:62`) yet is referenced nowhere (`grep R.string.add_planned` → 0 hits). `MonthScreen` only receives `monthShifts.filter { !it.planned }` (`AppNav.kt:148`), so planned shifts never count toward pay.

**Trigger + consequence:** plan a day from Calendar → the day has a planned shift → tap it in Calendar day detail (or find it via Calendar list) → "Edycja zmiany" → the form has Date/Od/Do/Break/Notatka only. Work the day, adjust the times, press "Zapisz" → the row is still `planned = true`, still excluded from hours/pay on Home/Month. The only workaround is delete + re-add the shift. Same for any "I'm scheduling this as worked" intent from AddShift itself: the screen can only ever create worked shifts.

**Suggested fix:** add a "Zaplanowana" switch row bound to `planned` in `AddShift.kt` (use `R.string.add_planned`; the same `SwitchRow`/`PaperSwitch` pattern as Settings), or at least a "Przepracowana / Zaplanowana" toggle when `initial != null`.
**Regression check:** emulator: edit a planned row, flip the switch, save → row shows no "planowana" pill, Home hours increase. JVM: `Shift(planned = false)` round-trip already covered by store tests.

### AU-7 (S2) `ValidatedInput` shows stale values when the underlying setting changes outside the field — VERIFIED

**Where:** `ScreenKit.kt:263` `var text by rememberSaveable { mutableStateOf(initial) }` (no key on `initial`, no sync effect); used by `MoneyField` / `PercentField` / `MinutesField` / `TimeField` (`ScreenKit.kt:284-333`); duplicated `overtimeNightPercent` controls at `Settings.kt:105-109` and `Settings.kt:121-125`.

**What is wrong:** `initial` is only read on first composition (or after process-death restore). When `settings` changes from outside the field, the field keeps rendering its own earlier text. Two independent sources of external change exist:
1. The duplicate binding of `overtimeNightPercent` (AU-1): editing one field leaves the other showing the old value.
2. Sync: `SyncEngine.pullDocs` (`SyncEngine.kt:118-123`) calls `repo.saveSettings(...)` while the Settings screen is open (Account sync can also finish while the user is on Settings); `settings` in `MainActivity`/`AppNav`/`SettingsScreen` recomposes with the new payload, but every `ValidatedInput` keeps its old `text`.

**Trigger + consequence:** Settings → change "Nadgodziny — noc, niedziela, święto" from 100 to 60 → scroll up to the "Noc" section → "Dodatek nocny" still reads 100 (the stored setting is 60). Or: device B changes rate to 40.00 and syncs; device A taps "Synchronizuj teraz" (on Account), returns to Settings → the rate field still shows 31,50 while `settings.rate` is 40.00. If the user then edits the stale field, they commit on top of a value they cannot see (e.g. appending to "31,50" → saves a rate derived from the old number).

**Suggested fix:** sync the field with `initial` while it is not being edited/focused, e.g. `var lastInitial by rememberSaveable { mutableStateOf(initial) }; if (initial != lastInitial && !focused) { text = initial; bad = false; lastInitial = initial }` (or `LaunchedEffect(initial)`), and remove the duplicate binding per AU-1. Avoid plain `rememberSaveable(initial)` because it resets the text mid-typing when the committed canonical form differs from the typed form (e.g. "31,5" → "31.50").
**Regression check:** instrumentation/UI test: render the settings block, change the state above it, assert the field text follows; or unit-test a small `syncText(initial, text, focused)` helper.

### AU-8 (S2) A calculation error is surfaced only on Home; Month, Payslip and the widget silently show 0 — VERIFIED

**Where:** `AppNav.kt:103-107` computes `calcError`; `AppNav.kt:134-143` passes it only to `HomeScreen`; `MonthScreen` signature `Month.kt:37-44` has no error parameter and is called at `AppNav.kt:145-155` with `result` = `MonthResult()` zeros; `PayslipScreen` (`PayslipScreen.kt:72-79`) gets the same zero `appResult`; `MonthWidget.kt:47-59` `runCatching { … }.getOrNull()` → `result?.netto ?: "0.00"`.

**What is wrong:** G-V11's fix ("a native error must not become a silent 0 h / 0,00 zł payslip") was applied to Home only. `Calc.month` throwing (`CalcError` from `MonthResult.parse`, `Models.kt:42-47`) still leaves every other consumer rendering the default `MonthResult()`.

**Trigger + consequence:** a stale `.so` / schema mismatch (exactly the G-V11 scenario) or bad rates: Home shows "Błąd obliczeń: bad request: missing field…", but switching to the Month tab shows "≈ 0,00 zł", "Przepracowane 0 h", empty "Składniki" and zeros in the deduction card with no indication anything failed; the payslip comparison compares a payslip against 0; the home-screen widget shows "0,00 zł" (with `w_caption` "Do wypłaty").

**Suggested fix:** pass `calcError` to `MonthScreen` and render the same `home_calc_error` banner at the top (and hide the numeric cards or mark them invalid when `calcError != null`); pass it to `PayslipScreen` to disable the comparison / show the error; in `MonthWidget.buildViews` show "—" (or a short error text) when `result == null` instead of "0.00".
**Regression check:** JVM is already covered for the throw (`MonthResultParseTest`); UI: emulator run with the stale `.so` (as in test-report-emulator.md:73) and read Month + widget; or an instrumentation test with a forced error state.

### AU-9 (S3) User-visible and TalkBack strings hardcoded in components; translated resources unused — VERIFIED

**Where:**
- `ui/components/Paper.kt:452` `stateDescription = if (checked) "włączone" else "wyłączone"` (Polish for every locale; every `PaperSwitch` in the app).
- `ui/components/WheelTimePicker.kt:180` `name = "Godzina"`, `:196` `name = "Minuty"`, `:222` `contentDescription = "$name ${twoDigits(selected)}"`, `:225` `"$name +1"`, `:229` `"$name -1"` — Polish TalkBack content description/custom actions in the time picker used on AddShift and in PlanSheet, in every locale.
- `ui/screens/Settings.kt:205` `val short = listOf("Auto", "PL", "EN", "UK", "RU")` — the first segment is the hardcoded English "Auto" in all locales even though `set_lang_auto` is translated (`values-ru/strings_swipe.xml:9` "Авто", `values-uk` "Авто", `values-en` "Auto").
- The translations for exactly these words already exist and are unused: `time_hours` / `time_minutes` (`values/strings_screens.xml:74-75`; en "Hour"/"Minutes"; uk "Година"/"Хвилини"; ru "Час"/"Минуты") — `grep R.string.time_hours` → 0 hits.

**Trigger + consequence:** set app language EN/UK/RU, enable TalkBack (or just use the time picker): the switch announces "włączone/wyłączone", the wheel announces "Godzina 06 / Minuty 30", custom actions read "Godzina +1"; the language selector shows "Auto" instead of "Авто". No crash; accessibility/localization defect only.

**Suggested fix:** add `set_switch_on`/`set_switch_off` string resources (×4 locales) and take the state description as a parameter or read `stringResource` in `PaperSwitch`; pass `stringResource(R.string.time_hours)` / `stringResource(R.string.time_minutes)` into `WheelTimePicker`/`Wheel` (or read them inside the composable); use `stringResource(R.string.set_lang_auto)` for the first entry of `short`.
**Regression check:** grep test / lint (`HardcodedText` does not catch Compose string literals) or screenshot of TalkBack dump in RU/EN; resource-key comparison script (Appendix A) shows `time_hours`/`time_minutes` become used.

### AU-10 (S3) Core payslip line labels are Polish-only in every locale — VERIFIED

**Where:** `ui/screens/Month.kt:100-103` renders `MoneyRow(line.label, Money.zl(line.amount))`; labels are constants in `core/src/payroll.rs:11-18` (`"Wynagrodzenie zasadnicze"`, `"Dodatek DWS (sobota)"`, `"Wyn. godziny nadliczbowe"`, `"Wyn. godziny nocne"`, `"Dodatek nadliczbowe 50 %"`, `"Dodatek nadliczbowe"`, `"Dodatek niedzielny"`, `"Dodatek świąteczny"`) via `Line::new(label, kind, grosz)` (`payroll.rs:174-206`).

**What is wrong:** the Month "Składniki" card in EN/UK/RU shows these Polish strings. The `kind` field (`wage`, `saturday`, `overtime`, `night`, `overtimeBonus`, `sunday`, `holiday`, `bonus`) is already carried to the client (`Line(kind)` in `Models.kt:9,58`) but `Month.kt:102` ignores it. User-supplied bonus names (`kind == "bonus"`) are fine to show as-is; the fixed kinds are not localizable today.

**Trigger + consequence:** app language EN (or UK/RU) → Month tab with any shifts → "COMPONENTS" card lists "Wynagrodzenie zasadnicze", "Wyn. godziny nocne", "Dodatek DWS (sobota)" etc. in Polish. Visible in every non-Polish locale; `docs/test-report-emulator.md:20` only checked card headings, not line labels.

**Suggested fix:** map `line.kind` to new string resources in `MonthScreen` (e.g. `month_line_wage`, `month_line_saturday`, `month_line_overtime`, `month_line_night`, `month_line_overtime_bonus`, `month_line_overtime_bonus_mixed`, `month_line_sunday`, `month_line_holiday`) in all four locales, falling back to `line.label` for `bonus` and unknown kinds. (Alternative: change the Rust `Line` to emit `kind` only, but that breaks the wire fixture — a Kotlin-side mapping is the smaller change.)
**Regression check:** JVM test: `kind → string res id` mapping covers every kind emitted by `payroll.rs`; locale key comparison (Appendix A) includes the new keys in all four files.

### AU-11 (S3) Widget is never refreshed after app data or language changes — VERIFIED

**Where:** `widget/MonthWidget.kt:25-28` (`onUpdate` / `onEnabled` only), `res/xml/widget_info.xml:9` `android:updatePeriodMillis="0"`; no other code references `MonthWidget` or `AppWidgetManager.updateAppWidget` (`grep -rn 'MonthWidget\|updateAppWidget' app/src/main/java | grep -v widget/MonthWidget.kt` → no matches). `Repo.saveShift` / `saveShifts` / `deleteShift` / `saveSettings` (`data/Repo.kt:66-90`) do not notify the widget.

**Trigger + consequence:** place the widget, note "Do wypłaty X". Add or delete a shift, or change the rate → Home/Month update immediately, the widget keeps the old amount until the next midnight alarm (`scheduleMidnight`, `MonthWidget.kt:72-78`) or a launcher-driven update (reboot/re-add). Same after switching app language: the widget keeps the previous locale's `w_month`/`w_caption` until its next update. (Widget placement itself is unverified on the emulator per test-report-emulator.md:46,64, but the refresh path is absent in code.)

**Suggested fix:** add a small `MonthWidget.refresh(context)` helper that reads `AppWidgetManager.getAppWidgetIds(ComponentName(...))` and calls `updateAppWidget` when non-empty, and invoke it after successful `Repo` writes (shifts/settings/additions) — e.g. from `Repo.write`/`saveSettings` — and after `AppLocale.apply` changes the locale. Keep it best-effort in `runCatching` so a launcher failure never blocks a save.
**Regression check:** emulator: add widget on a launcher that supports placement, add a shift, `dumpsys appwidget` / screenshot shows the new amount without waiting for midnight; or unit-test the helper with a fake `AppWidgetManager` if it is refactored behind an interface.

### AU-12 (S3) Account screen: non-secret state and in-flight requests reset on rotation — VERIFIED

**Where:** `ui/screens/account/AccountScreen.kt:81` (`rememberCoroutineScope`), `:84-97` state declarations (`email`, `resetStep`, `pendingEmail` are `rememberSaveable`; `password`, `code`, `newPassword`, `error`, `info`, `busy`, `deleteOpen`, `sync` are plain `remember`; password is deliberately not saved — comment at `:85`), `:109` `scope.launch`, `:187` sync launch.

**Trigger + consequence:** rotate while on the verification step → the 6-digit `code` is cleared (user re-types), `error`/`info` disappear; rotate while the delete-confirmation `PickerSheet` is open → `deleteOpen` false, sheet gone; rotate while "Synchronizuję…" is running → coroutine cancelled, `sync` back to `Idle`, `busy` false (result dropped, though data may have been applied). Rotate mid-login/register/reset → the HTTP request is cancelled at the client; if the server already processed it, the user sees the fresh form and a retry can hit `email_taken`/rate-limit. Non-secret inputs (`code`, `newPassword`, `error`, `sync`, `deleteOpen`) could reasonably survive; the password fields staying memory-only is intentional and should stay.

**Suggested fix:** move the auth/sync state and the request coroutines into a `ViewModel` (survives configuration change) or make `code`/`error`/`info`/`deleteOpen`/`sync` saveable with a `Saver`; keep `password`/`newPassword` in the ViewModel (not in SavedStateHandle) so they survive rotation without being written to disk — or accept the reset and document it.
**Regression check:** emulator rotation on each step; JVM test for any `Saver` added.

### AU-13 (S3) Bottom tab bar on Add/Payslip highlights Home and discards the Add form — VERIFIED

**Where:** `AppNav.kt:200` `if (route != Route.Account) BottomTabs(route) { route = it }`; `AppNav.kt:213` `val index = tabs.indexOfFirst { it.first == route }.coerceAtLeast(0)`.

**What is wrong:** `Route.Add` and `Route.Payslip` are not in `tabs` (`AppNav.kt:207-212`), so `indexOfFirst` returns `-1`, coerced to `0` → the "Dziś/Home" island is shown as selected while the user is on AddShift or Payslip; and the bar remains tappable. Tapping any tab from AddShift sets `route` directly (`AppNav.kt:200`), bypassing `onBack`/`returnTo`, so the half-filled form is discarded without warning (same class of loss as AU-2). Account is already excluded from the bar; Add/Payslip are not.

**Trigger + consequence:** open AddShift from Home, enter times/note, tap "Miesiąc" in the bottom bar → form is gone, no confirmation; while on AddShift the active tab indicator is wrong (Home highlighted). On Payslip opened from Month, the bar shows Home selected instead of Month.

**Suggested fix:** render `BottomTabs` only for the four tab routes (hide for `Add`/`Payslip` like `Account`), or if the bar must stay, compute the active tab from `returnTo` for `Add`/`Payslip` and intercept tab taps from `Add` with a discard confirmation.
**Regression check:** emulator: open AddShift, confirm no tab bar (or Home not highlighted); `uiautomator dump` bounds.

### AU-14 (S3) Account error-code copy is misleading for wrong codes and server errors — VERIFIED

**Where:** `AccountScreen.kt:610-619` (`errorRes`):
- `:616` `"token_invalid", "token_expired", … -> R.string.acct_err_link` ("Ten link już nie działa. Wyślij nowy." — "this link no longer works, send a new one").
- `:613` `"http_404", "server_error" -> R.string.acct_err_offline` ("Brak internetu. Zmiany nadal zapisują się na telefonie…" — "No internet").
- `:611` only `io_error`/`network_error` are really offline; `server_error` comes from `AuthClient.failure` when the server returns 500 without a body (`AuthClient.kt:184-185`) or with `"error":"server_error"` (`server/src/error.rs:51`).
- Server codes not mapped: `email_taken`, `invalid_timestamp`, `too_many_shifts` (`server/src/error.rs:40-53`) fall to `fallback` (ok), and `"invalid_code"`/`"code_expired"`/`"too_many_attempts"` are client guesses that the server never emits (harmless).

**Trigger + consequence:** pending verification, type a wrong 6-digit code → server returns `401 {"error":"token_invalid"}` (`server/src/auth/handlers.rs:181-187` increments attempts then `TokenInvalid`) → the UI says "this link no longer works, send a new one" instead of "wrong code" (and after 5 attempts it says the same). Server down / misconfigured base URL (404/500) → the UI says "No internet", sending the user to check Wi-Fi. Reset-confirm with a wrong/expired code has the same "link expired" wording, which is closer for expired but not for a typo.

**Suggested fix:** map `token_invalid` on verify/reset-confirm to a new `acct_err_code` ("Kod jest nieprawidłowy…"); reserve `acct_err_link` for `token_expired`; map `server_error`/`http_5xx`/`http_404` to a new `acct_err_server` ("Nie udało się połączyć z serwerem…") and keep `io_error`/`network_error` → offline.
**Regression test:** extend the existing JVM test `app/src/test/java/pl/godzinywyplaty/ui/screens/account/AccountAuthUiTest.kt:29-38` (`wireCodesMapToCopy`) with the new code→resource expectations; the function is pure and already test-covered.

### AU-15 (S3) Dark-mode cold start uses the light `windowBackground` — VERIFIED (static)

**Where:** `app/src/main/res/values/themes.xml:3-9` (`parent="android:Theme.Material.Light.NoActionBar"`, `windowBackground = @color/ic_launcher_background` = `#F6F1E7` in `values/colors.xml:3`), no `values-night/` folder (`find app/src/main/res -type d` → only `values`, `values-en`, `values-uk`, `values-ru`). `MainActivity.kt:39-42` comment: "Seed the palette before the first frame: a dark cold start must not flash light", and it only seeds `Paper.applyPalette` + system bars in `onCreate` — the starting window and the window background until the first Compose frame remain the theme's cream.

**Trigger + consequence:** theme = Dark (or Auto with system dark), cold start from launcher → the starting window / pre-first-frame background is light cream (#F6F1E7) with light status-bar icons until Compose draws the dark `PaperBackground`; a brief light flash, contradicting the comment's goal. No crash.

**Suggested fix:** add `values-night/themes.xml` with a dark `windowBackground` (e.g. `#17181C` = `DarkPaper.cream`) and matching `windowLightStatusBar=false`, and/or in `onCreate` before `super.onCreate` pick the theme from `repo.settings.value.themeMode` / system night mode and set `window.setBackgroundDrawable(ColorDrawable(bg))`. Keep `MainActivity.applySystemBars` as is.
**Regression check:** emulator: set Dark, `am force-stop`, cold start, screenshot of the first frames / `dumpsys window` background; or verify with `adb shell cmd uimode night yes`.

### AU-16 (S3) `SwipeToAddRow`: plain tap does nothing, contrary to its KDoc — VERIFIED

**Where:** `ui/components/SwipeToAddRow.kt:51-55` KDoc: "A plain tap also fires it, so TalkBack and switch access keep working." Implementation (`:115-138`) has `pointerInput { detectHorizontalDragGestures(...) }` and `semantics { … onClick(label = actionLabel) { commit(); true } }`, but **no `clickable`/`detectTapGestures`**. A `semantics.onClick` action is only invoked by accessibility services, not by touch.

**Trigger + consequence:** a sighted user taps the "Dziś, 29.12" row on Home (the visual is a full-row card) → nothing happens; only a right-drag ≥45 % of the width or TalkBack double-tap fires `onAdd`. The subtitle ("brak wpisu · przesuń w prawo") does hint the swipe, so this is a discoverability/KDoc mismatch rather than a broken flow.

**Suggested fix:** add `.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { commit() }` next to the existing semantics (keep role/contentDescription; remove the duplicate semantics onClick or let clickable provide it), or correct the KDoc if tap is intentionally unsupported.
**Regression check:** emulator tap on the row → AddShift opens; instrumentation `performClick`.

### AU-17 (S3) Sync-pulled additions are not reflected until a shift/month change or restart — VERIFIED

**Where:** `MainActivity.kt:48` `val additions = remember(shifts, month) { repo.additionsFor(month) }`; `Repo.kt:47-60` (`additionsByMonth` is a plain `HashMap`, `saveAdditions` updates it without a `StateFlow`); `SyncEngine.kt:125-134` applies pulled additions documents via `repo.saveAdditions(...)`.

**What is wrong:** `additions` is recomputed only when `shifts` or `month` changes. `saveAdditions` replaces the map entry with a new `MonthAdditions` object, but `AppNav` keeps the old instance in its `remember` slot, so `calc` (`AppNav.kt:103`) never sees it. Also the snapshot ignores a pulled settings doc that changes rates only if `shifts` doesn't change? (settings is a StateFlow, so `calc` recomputes — but with the old `additions`.)

**Trigger + consequence:** device B adds a bonus/deduction for the current month (additions doc) and syncs; device A taps "Synchronizuj teraz" → `saveAdditions` runs, but Home/Month totals stay on the old `additions` snapshot until some shift changes or the app is restarted. No UI in this app edits additions directly, so the only path is sync.

**Suggested fix:** expose additions as observable state — e.g. `MutableStateFlow<Map<String, MonthAdditions>>` in `Repo` (collect in `MainActivity` and call `additionsFor(month)` from it), or include a version counter in `Repo` that `saveAdditions` bumps and use it as a `remember` key.
**Regression test (JVM):** data-layer test: `repo.saveAdditions(month, doc)` emits a new map/document from the exposed flow (mirrors `AdditionsStoreTest`).

### AU-18 (S3) "Nie mam konta?" link leaves the Account screen — VERIFIED

**Where:** `AccountScreen.kt:415-418` `Link(stringResource(R.string.acct_no_account), Modifier.weight(1f), onLater)` with `onLater = onBack` (`:303`); `acct_no_account` = "Nie mam konta?" / "No account?" / "Нет аккаунта?" / "Немає акаунта?" (`strings_screens.xml:207`, `values-en:196`, `values-ru:198`, `values-uk:198`). Next to it the screen already has a dedicated "Utwórz konto" (register) button (`:407-413`).

**Trigger + consequence:** signed-out user taps "Nie mam konta?" expecting a register/skip-account path → it behaves as "back" and returns to Settings (the account screen closes). The label asks a question but performs navigation; the register action is the separate button above, so the link is redundant and misleading.

**Suggested fix:** relabel to an explicit action ("Pomiń / Wróć do ustawień" / "Skip for now", new resource key ×4 locales) or make it focus/scroll to the register button or switch a `registerMode` flag. If it is meant as "continue without account", the current behaviour is right and only the copy is wrong.
**Regression check:** emulator tap; no code path test needed.

## Checked clean (no bug found)

- **G-V9 not regressed:** Calendar day rows are clickable (`Calendar.kt:131-138`) and day cells clickable (`ScreenKit.kt:479-482`); `DayCell` click handler is on the full cell.
- **G-V10 not regressed:** `MainActivity.kt:34-37` requests `POST_NOTIFICATIONS` on launch when missing; manifest declares it (`AndroidManifest.xml:5`); `ReminderReceiver` guards `checkSelfPermission` (`notify/Reminder.kt:52-55`); `Reminder.ensureScheduled` re-creates the channel on every launch so a locale change updates its name/description.
- **G-V11 not regressed on Home:** `AppNav.kt:102-107` keeps the thrown `CalcError`, `Home.kt:50-56` shows it. (The other screens are AU-8, not a regression of G-V11.)
- **Locale key parity:** key sets are identical across `values`, `values-en`, `values-uk`, `values-ru` — per locale: 231 shared `<string>` keys + the 1 `<plurals>` + 5 `<string-array>`s; **missing keys per locale: en = none, uk = none, ru = none** (only `app_name`, `values/strings.xml:3`, is default-only, and it is the brand name; `values-*/strings.xml` does not exist and falls back). No empty values, no duplicate keys, no untranslated copies left in en/uk/ru apart from proper names ("MultiSport", "E-mail" in en, "Weekend" in en). Appendix A has the counts and method.
- **Placeholders / formats:** every `<string>`/`<plurals>` format specifier is identical in all four locales (`%1$s`, `%2$d`, `%3$s` positional; `%d` in `plan_apply`); every `stringResource`/`pluralStringResource` call site passes the matching number of args; array lengths are 12 / 12 / 7 / 4 / 2 in all locales; `plurals shifts_count` has `one/other` in EN (valid for English) and `one/few/many/other` in pl/uk/ru.
- **Resource reference integrity:** every `R.string.*`, `R.plurals.*`, `R.array.*` referenced in `app/src/main` (220 strings, 1 plural, 5 arrays) exists in the default resources; no `R.string` points at an array or vice versa. 12 defined keys are unused (`add_break_paid`, `add_break_unpaid`, `add_planned`, `app_name`, `plan_select_hint`, `set_break_paid`, `set_ot_beyond`, `set_ot_first`, `time_hours`, `time_minutes`, `w_caption`, `w_name`); of these `add_planned`, `time_hours`, `time_minutes` are evidence for AU-6/AU-9, `w_caption`/`w_name`/`app_name` are used from XML/manifest (not Kotlin).
- **Manifest / permissions / exported:** only `INTERNET`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` (`AndroidManifest.xml:4-6`); no camera/storage permission needed (system photo picker, `PayslipOcr.kt:26-27`); `MainActivity` exported=true is required by the launcher intent filter (`:17-25`); `ReminderReceiver`, `BootReceiver`, `MonthWidget` receivers are exported=false and only receive system/protected broadcasts (BOOT_COMPLETED, APPWIDGET_UPDATE) or app-internal PendingIntents — allowed for non-exported receivers; `LOCALE_CONFIG` lists exactly pl/en/uk/ru (`res/xml/locales_config.xml:3-6`); no `allowBackup` leak: both backup rules exclude `sharedpref` `gw_auth.xml`, which matches `TokenStore`'s prefs name `"gw_auth"` (`auth/TokenStore.kt:30`); shifts/settings backup is intended (comment in `data_extraction_rules.xml:2`).
- **Cleartext / network config:** `res/xml/network_security_config.xml:5-9` allows cleartext only for `10.0.2.2`, `localhost`, `192.168.0.109`; base-config default is TLS-only for targetSdk 34; production host `https://godziny.nazarii.space` (PROGRESS.md:45) is HTTPS and not listed; debug default is the emulator host `http://10.0.2.2:8081` and release builds require `-PauthBaseUrl` (`app/build.gradle:17-25`). The release cleartext exception for `192.168.0.109` is an owner decision already recorded as by-design in `docs/audit-2026-12-29/build-docs.md` BD-17 — not re-reported.
- **Widget layout/config:** `widget_month.xml` uses only defined colors/strings; shadow-slab + border structure matches the comment; `w_amount` 0 dp + weight inside a match_parent LinearLayout is valid; `widget_info.xml` min/target sizes and `resizeMode` are consistent; `InitialLayout` exists; `MonthWidget.onReceive` handles `ACTION_DATE_CHANGED` after `super`, reschedules the midnight alarm, and `onDisabled` cancels it with the same PendingIntent (requestCode 2, `FLAG_UPDATE_CURRENT|IMMUTABLE`). Missing `previewImage`/`description` is lint-only.
- **Calendar date math (Dec→Jan):** `MonthGrid` uses `YearMonth.minusMonths(1)` / `plusMonths(1)` (`ScreenKit.kt:400,402`) — year rollover handled by java.time; `calMonthStr` round-trips `YearMonth.toString()` / `parse` (`AppNav.kt:173,175`); month titles index `month_nominative[monthValue-1]` with 12 entries in all locales (`AppNav.kt:117-119`, `ScreenKit.kt:388-393`); grid rows formula `(lead + days + 6) / 7` (`ScreenKit.kt:394-396`) is correct for every month/leap year (max 6 rows); emulator run recorded "Month nav prev/next incl. year flip PASS" (`docs/test-report-emulator.md:37`).
- **Calendar range-drag gesture:** `MonthGrid`'s `pointerInput(month, onRangeStart)` keys do not restart the drag on state changes because the lambdas passed from `CalendarScreen` capture only `MutableState` delegates (stable), which Compose compiler 1.5.14 memoizes (Kotlin 1.9.24, no strong skipping needed for stable captures); the drag→`onRangeExtend`→`onDragEnd`→PlanSheet path is also recorded PASS on the emulator (`test-report-emulator.md:35`). Row-hit math in `dateAt` matches layout (`rowH = 50.dp = 46.dp cell + 4.dp gap`, 6 gaps of 4 dp, `ScreenKit.kt:422-431` vs `:443-456`). Left as a note, not a finding: if the Compose compiler configuration ever changes memoization, this key would need `rememberUpdatedState`.
- **WheelTimePicker bounds/geometry:** `safe = value.coerceIn(0, 1439)` (`:86`), drums `count = 24`/`60`, `contentPadding = RowHeight`, `DrumHeight = 3 * RowHeight`, snap fling, `centredIndex` fallback `0` before layout, programmatic sync via `scrollToItem` in `LaunchedEffect(safe)` (`:114-120`) — no index-out-of-bounds or out-of-range emit path found; `formatTime` therefore never sees 1440.
- **`Shift` duration consistency:** `shiftMinutes` (`ScreenKit.kt:123-124`) and Rust `MonthRequest` overnight split (`MonthRequest.kt:87-101`) both treat `endMin <= startMin` as crossing midnight (end == start = 24 h); no mismatch.
- **Crash-risk scan:** no unguarded `!!`/index/`first()` in the UI scope; `Calendar.kt:177-178` `rangeFrom!!`/`rangeTo!!` are inside the `rangeFrom != null && rangeTo != null` guard; array indexing (`presetLabels[index]` 4/4, `langs[index]` 5/5, `month_nominative` 12/12 in all locales) is bounded; `shifts.minOf` in the delete sheet is guarded by `shifts.isNotEmpty()` (`AccountScreen.kt:339-340`); `LocalDate.parse`/`YearMonth.parse` only read values produced by `toString()` of the same types in saveable state; `Reconcile` deltas are always numeric (`Reconcile.kt:121-124`) so `BigDecimal(line.delta)` (`PayslipScreen.kt:300`) cannot throw.
- **Saveable state that does survive rotation:** `AppNav` route/returnTo/editId/addDate/calMonthStr (`AppNav.kt:80-84`), `AddShift` all fields keyed by shift id/date (`AddShift.kt:50-60`), `DateSheet.monthStr` / `TimeSheet.value`, `Calendar` selected/range/planOpen (`Calendar.kt:56-59`), `Settings`/`Month`/`Calendar` scroll positions, `ValidatedInput` text (`ScreenKit.kt:263-264`), `AccountScreen` email/resetStep/pendingEmail.
- **Dialogs:** `PickerSheet` uses `Dialog(onDismissRequest = onDismiss)` (`ScreenKit.kt:338-339`) so system Back closes sheets instead of leaving the app; `DateSheet`/`TimeSheet`/`PlanSheet`/delete confirmation all pass `onDismiss`.
- **Theme tokens:** `Paper` is a state-backed singleton; palette getters read `mutableStateOf` so `PaperTheme`'s `SideEffect` recomposes readers; `PaperBackground` dot grid uses `Paper.Cream/Ink`; dark palette has no pure white. MainActivity seeds the palette and system bars before `setContent` (`MainActivity.kt:40-42`).
- **Language switch mechanism:** `AppLocale.apply` uses `LocaleManager.setApplicationLocales` with `LocaleList.forLanguageTags(tag)` for pl/en/uk/ru and clears for `"system"` (`AppLocale.kt:10-18`); `MainActivity.kt:65-68` saves settings and applies the locale; system recreates the activity so every `stringResource` re-resolves (errors are stored as `Int` resource ids, not resolved strings — `AccountScreen.kt:93-94,574-587`); emulator run records EN/UK/RU/PL re-label PASS (`test-report-emulator.md:40`). Widget staleness after a language switch is AU-11.
- **Input validation:** `Money.parseInput` rejects empty/negative/non-numeric (`Models.kt:111-117`); `PercentField` additionally caps at 100 (`ScreenKit.kt:304`); `MinutesField` 0..480 (`:317`); `TimeField` uses `parseTime` with HH:MM and HHMM (`:98-114,330`); `AddShift` times come from the clamped wheel; `AccountScreen` email (`:116`), password length ≥ 10 (`:131,:162`) and 6-digit numeric code filters (`:438,:506`) checked. Invalid entries show inline error text (`ScreenKit.kt:280`) and are not committed. Minor UX note: pressing "Zapisz" in AddShift while the Break field shows an invalid value saves the last valid `breakMin` silently (same for Settings) — listed under notes, not a separate finding.

## Notes / not reported as bugs

- `app_name` has no en/uk/ru override (brand name, intentional).
- `network_security_config.xml:8` cleartext to `192.168.0.109` in release: by design, owner decision — see `build-docs.md` BD-17 (not duplicated here).
- Widget dark mode (always light paper, hardcoded `#565A50` at `widget_month.xml:72`): explicitly deferred (`docs/plan-ui-v2.md:71`).
- Plural grammar: `plan_apply` "Zaplanuj %d zmian" and `acct_delete_receipt` "… %1$d zmian …" do not inflect for 1 / 2–4 ("Zaplanuj 1 zmian", "Usuniemy konto… 2 zmian") in all locales; copy polish, S3 at most.
- `formatTime` (`ScreenKit.kt:94`), `DateFmt` (`:90`), `Home.kt:142,148`, `MonthWidget.kt:56` use `Locale.getDefault()` rather than `Locale.ROOT`/app locale; on a phone whose system locale uses non-Latin digits or a non-ISO calendar (Thai, Arabic) and app language = Auto, times/dates could render non-ASCII digits or a Buddhist year. No effect for pl/en/uk/ru.
- `Settings.kt:111` puts the art. 151¹ overtime helper text (`set_ot_helper`) under the Night section instead of the Overtime section — copy/layout, folded into AU-1's fix.
- AddShift/Settings: invalid typed-but-uncommitted value does not block Save (see checked-clean input validation note).
- Doc/code mismatches outside scope observed while cross-checking: `PlanMath.kt:57` KDoc claims deterministic ids (AU-4); `SwipeToAddRow.kt:53` (AU-16); `docs/engine.md:62-64` line-order note is consistent with `payroll.rs`.

## Appendix A — Locale key comparison (evidence)

Method: parsed every `res/values*/strings*.xml` (`strings.xml`, `strings_data.xml`, `strings_payslip.xml`, `strings_screens.xml`, `strings_swipe.xml`, `strings_wire.xml`) with regex over `<string name=…>`, `<plurals name=…>` (+ `<item quantity=…>`) and `<string-array name=…>` (+ `<item>`), then compared key sets per file against `values` (PL) and compared `%`-specifiers per key/quantity and array lengths.

| Locale | `<string>` | `<plurals>` | `<string-array>` | Total names | Missing vs PL |
|---|---:|---:|---:|---:|---|
| `values` (PL, default) | 232 | 1 | 5 | 238 | — |
| `values-en` | 231 | 1 | 5 | 237 | 0 keys (only `app_name` absent → default) |
| `values-uk` | 231 | 1 | 5 | 237 | 0 keys (only `app_name` absent → default) |
| `values-ru` | 231 | 1 | 5 | 237 | 0 keys (only `app_name` absent → default) |

- Missing keys per locale: en = none, uk = none, ru = none.
- Extra keys per locale: none.
- Array lengths: `month_locative` 12, `month_nominative` 12, `cal_weekdays` 7, `add_preset_labels` 4, `set_night_base_options` 2 — identical in all four locales.
- Plurals: `shifts_count` = one/few/many/other in pl, uk, ru; one/other in en (correct English categories); `%d` specifier identical in all.
- Format specifiers: zero mismatches across all shared keys and plural quantities.
- Empty values: none. Duplicate names: none. Apostrophes/raw `&`/leading `@`/`?`: none.
- Values identical to PL in en/uk/ru (after stripping format specifiers): only proper names — `MultiSport` (all), `E-mail` (en), `Weekend` (en).
- Code-vs-resource gaps (not missing XML keys, but missing translations in practice): hardcoded `"włączone"/"wyłączone"` (`Paper.kt:452`), `"Godzina"/"Minuty"` and `" +1"/" -1"` action names (`WheelTimePicker.kt:180,196,222,225,229`) while translated `time_hours`/`time_minutes` (`strings_screens.xml:74-75`) are unused; hardcoded `"Auto"` (`Settings.kt:205`) while `set_lang_auto` exists; core label strings in `Month` (AU-10) have no resource keys at all. Unused translated keys: `add_planned` (AU-6), `time_hours`, `time_minutes` (AU-9), `add_break_paid`, `add_break_unpaid`, `set_break_paid`, `set_ot_first`, `set_ot_beyond`, `plan_select_hint`.
