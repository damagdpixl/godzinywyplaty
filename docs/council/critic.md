# Critic — UX / product, judged from her side of the table

Council voice: **Critic**. Lens: what makes her stop using it.
Read: `app/src/main/java/pl/godzinywyplaty/MainActivity.kt`, `NativeCalc.kt`,
`app/src/main/AndroidManifest.xml`, `app/src/main/res/values/{strings,themes}.xml`,
`app/build.gradle`, `core/src/lib.rs`.
Build state at the time of writing: scaffold. `app_name` is `GodzinyWyplaty`, the only screen prints
`"GodzinyWyplaty — ${NativeCalc.add(2, 3)}"`, `summary()` in the Rust core returns `"{}"`. There is no
UI to review yet, so this document is a critique of the *design* plus a list of the scaffold's
user-visible defects (S-xx).

## Position

Build the whole app around one sentence she can say out loud: **"W tym miesiącu dostanę około 4 287 zł."**
Everything that does not serve that sentence, the 3-tap entry that keeps it true, or the monthly proof
that it was true, is scope I would cut. The app is not a payroll calculator with a UI; it is a
reassurance device that must survive contact with a paper payslip.

## 0. The person I am defending

She is mid-20s, works a warehouse shift, gets home around 22:00, has one free hand and about forty
seconds. She uses this app in exactly three situations:

1. **20 seconds, evening, on the sofa** — log today's shift.
2. **2 minutes, once a month, paper slip in the other hand** — check whether the app and the slip agree.
3. **4 seconds, on the home screen** — decide whether she can afford something.

Nothing else is a use case. Anything that adds a fourth situation (settings, onboarding tours,
dashboards, "insights") is a tax on the first three. She is not stupid, but she is tired, and she has
no patience for software that makes her feel like the slow one. She will not read a tooltip. She will
not fill a form twice. She will delete an app that is wrong once and does not explain itself.

The killer is not ugliness. It is **a number she cannot reconcile**.

---

## 1. UX risk table

Ranked by damage to continued use, worst first. "Desktop test" means: what a developer sees on an
emulator with clean data, in one sitting, in daylight.

| ID | what she experiences | why a dev test misses it | the fix | the check |
|---|---|---|---|---|
| **X-01** | The month total is off by a few złoty versus the slip, and the app offers no explanation and no way to make them agree. Trust does not degrade — it ends. Measured on her real numbers: a textbook 2026 model (ZUS 13,71 % = 762,88; zdrowotna 9 % = 432,14; PIT 0 under the under-26 relief) yields **4 369,41** against her slip's **4 394,40** — 24,99 zł out. Her netto is not derivable from published rules. | Dev tests use a synthetic 5 000 brutto and a hand-written expectation that matches the engine by construction. | Never compute netto from tax tables. Mirror the slip's own lines: store `brutto`, `netto`, `do wypłaty` per month as facts; derive only *current* month from a calibrated profile (netto/brutto factor + the deduction list read from her last slip). When a slip exists for the month, the slip wins and the label changes from *szacunkowo* to *z paska*. | Unit test on the real triple 5 564,43 / 4 394,40 / 4 287,67: profile recalibrated from that slip reproduces all three to the grosz for the *next* month with the same lines. |
| **X-02** | Reality does not fit the model: `urlop`, `L4`, a shift that crosses midnight, a 4-hours-early start, a month where the slip carries an advance. She cannot record it, the month is wrong, so the app becomes a diary she abandons and a paper note comes back. | The fixture is 20 identical 8 h day shifts. | Five day types, first-class from day one: `Zmiana`, `Urlop`, `L4`, `Święto`, `Nadgodziny` as a modifier, not a type. Shift crossing midnight is legal input (`end < start` ⇒ next day) and splits night hours across the boundary. A `korekta` line lets any slip total be forced true without her hunting a wrong day. | Test: 22:00–06:00 counts 8 h with 6 h nocnych; 04:00–12:00 counts 8 h with 2 h nocnych; `urlop` adds 8 h at base rate, 0 dodatków; `korekta` of −12,40 makes the month total match. |
| **X-03** | Logging costs more than three taps, or asks a payroll question ("czy to nadgodziny?", "jaki typ umowy?"). She does not know, guesses, gets a wrong number, blames the app. | The dev types into every field happily, once. | Three taps for the common case (§3). Everything that is a *fact about the calendar* is derived, never asked: Saturday ⇒ DWS, 22:00–06:00 ⇒ dodatek nocny, over 8 h ⇒ nadgodziny. Rate, break and multipliers live in settings, set once. | Instrumented test: from cold start to saved shift, `Espresso` counts ≤ 3 taps on the "6–14 today" path. Any new field on that path fails the test. |
| **X-04** | First launch shows `0,00 zł` (or worse, a wrong number) because no rates are configured. A money app that starts at zero reads as broken. | Dev has a seeded DB. | First run offers the payslip as the settings screen: "Zeskanuj pasek, żeby ustawić stawki" / "Wpiszę ręcznie" / "Pomiń". With nothing configured the hero degrades honestly to hours only: **"152 h w listopadzie"** plus one quiet line "Dodaj stawki, żeby zobaczyć kwoty". Never 0,00. | Cold install with an empty DB → no `0,00 zł` anywhere in the tree; hero shows hours; one tap from there to the rates screen. |
| **X-05** | Privacy smell: an account, a login, an upload, or a permission she cannot explain — for her salary. Immediate no. Her payslip also carries PESEL, employer NIP and often an account number. | Sideloaded dev build asks for nothing. | No account, no network, no analytics. OCR with bundled ML Kit only (on-device). Store the *numbers* she confirmed, not the photo; delete the photo after parse by default. Add `Zablokuj aplikację` (BiometricPrompt) — a salary app that a partner or a coworker can open is a problem she will solve by uninstalling. | Manifest has no `INTERNET` permission in the release variant; after a successful parse the image file no longer exists; app lock prompt appears on cold start when enabled. |
| **X-06** | The reminder lands mid-shift, or at 23:10, or nags on her day off. She mutes the channel — and with it, the only thing that keeps the data alive. | The dev triggers the notification by running the worker. | Time is derived, not fixed: base 20:30; if today's logged/expected shift ends ≥ 21:30, move to **next day 09:00** and word it as *wczoraj*. Skip days with no shift and nothing to log. One notification per day, maximum. Wording never scolds (§9). | Robolectric/time-travel test over 30 days incl. a 22:00 finish, a day off and a two-day gap: exactly one fire per unfinished shift day, none at 23:00, none on days off. |
| **X-07** | The widget shows **last** month's number on the 1st, or an empty box. She stops trusting the one surface she looks at most. | Widget is inspected 10 minutes after install, mid-month. | Refresh on write, on app open, at local midnight, and on `ACTION_DATE_CHANGED`/`ACTION_TIMEZONE_CHANGED`. Never a spinner (widgets cannot animate one) — show the last known value. Month name is part of the widget, not implied. | Instrumented: set the clock to 23:59 on the last day, wait for the midnight tick, assert the widget text now carries the new month name and 0 h. |
| **X-08** | Her hours are wrong by 30 min/day because the paid break was modelled the other way round. 2,5 h/week is 10 h/month — she will find this in week one. | The fixture assumes one convention and the engine enforces it silently. | One explicit setting, `Przerwa płatna (wliczona w czas pracy)` **on** by default, and the shift sheet *shows* the paid total it derived (`8,5 h płatne`) so the convention is visible without a settings visit. Changing the toggle re-derives past months with a visible "przeliczono" note. | 08:00–16:00 with break on = 8,5 h; off = 8 h. Toggle flip on an existing month changes the total and the UI says so. |
| **X-09** | A mis-tap on a preset chip writes a wrong shift, silently. The number moves, she does not notice, the month is quietly 8 h too big. | Dev taps deliberately. | Every save ends in a snackbar with `Cofnij` (5 s): `Dodano: 8 h · +268,40 zł`. Undo restores the previous state exactly, including a delete. | Save → undo → month total identical to before; save → background the app immediately → undo still available on return (persist the last op, not just the snackbar). |
| **X-10** | She cannot find how to fix a wrong day. Swipe-to-delete is undiscoverable; long-press is a secret handshake. | The dev knows the gesture, having written it. | Tap row → edit sheet; `Usuń zmianę` lives at the bottom of that sheet in red with a confirm. Swipe may exist as a shortcut but must never be the only path. | TalkBack traversal reaches edit and delete on every row without a gesture. |
| **X-11** | Polish looks machine-written or formal: `w listopad`, `Państwo`, `Shift`, `Bonus`, `Payout`, `Payslip`, or missing diacritics (`wyplata`). She cannot say why, but the app feels cheap and foreign. | The dev does not speak Polish and the strings are placeholders that ship. | §13 vocabulary table is binding. All UI strings in `values-pl/` (the default locale), written by a Polish speaker, reviewed against the slip's own words. Never concatenate `"w " + month`. | `grep` for a banned anglicism list in `strings.xml`; lint fails the build on a hardcoded string; a native review pass before the first device build. |
| **X-12** | 200 % font scale (Android 13+ per-app scaling, and she may set it) clips the hero to `4 287…`, or a row overlaps its neighbour. | Dev tests at 1.0. | Hero picks a smaller style at `fontScale ≥ 1,5` instead of ellipsising; no fixed `height()` on any row containing text; every tappable ≥ 48 dp. | Screenshot test at 1.0 / 1.3 / 1.5 / 2.0 on a 412 dp-wide device; assert the full amount string is laid out (no `maxLines` ellipsis) at 2.0. |
| **X-13** | Plurals are wrong: `5 zmiana`, `2 godzin`, `1 zmian`. In Polish this is the loudest possible "written by a foreigner" signal. | English dev sees `count + " shifts"` work. | ICU plurals with `one/few/many/other` for every counted noun (§13). Quantity strings in `res/values/plurals.xml`. | Unit test: 1, 2, 5, 12, 22, 25, 102 → `zmiana, zmiany, zmian, zmian, zmiany, zmian, zmiany`. |
| **X-14** | Amounts formatted differently in different places — `4287,67 zł` in the app, `4 287,67` on the slip, `4,287.67` after switching the UI to English. On the reconciliation screen she reads two different numbers. | `NumberFormat` default "looks fine" to the dev. | One formatter, from `Long` grosze, pinned to `pl-PL` **regardless of UI language** (§13). Grouping from 4 digits so the app matches the printed slip. | Golden test: `4287,67 → "4 287,67 zł"`, `5564,43 → "5 564,43 zł"`, `12345,00 → "12 345,00 zł"`, and the same three with UI locale `en`. |
| **X-15** | Calendar starts on Sunday (US default) and hours show as `2:00 PM`. Two small wrongnesses that together say "not made for me". | The dev's emulator is en-US. | Week starts Monday, 24 h clock, `Locale("pl","PL")` forced for date/time formatting, not just for translation. | Test: first column is `pon.`; a 14:00 shift renders `14:00`, never `2:00 PM`, in all four UI languages. |
| **X-16** | Controls she uses daily sit in the top third, out of thumb reach; the destructive item is in the top-right overflow. | The dev taps with a mouse. | Hero may sit high (it is read, not tapped). Every daily action lives in the bottom 20 %: `+`, `Zapisz`, month arrows, sheet buttons. Delete is never in a top bar. Sheets, not dialogs — they land in the thumb zone. | One-handed walkthrough on a Pixel 7: every daily action reachable with the right thumb without regripping. |
| **X-17** | Dark mode is broken or absent, so the app flashes `#FFF8F6` at 22:30 in a dark room, or (worse) inherits the dark platform theme and paints white status-bar icons on a near-white window. | Dev tests in daylight, system theme light. | Compose `MaterialTheme` + a real `Theme.Material3.*` parent; `values-night`; system default + three explicit choices; semantic money colours hardcoded, not dynamic (§10). | Cold start in system dark mode: no white flash, status-bar icons dark on light / light on dark, hero contrast ≥ 7:1. |
| **X-18** | A month with no data shows a sad illustration and `Brak danych`, or a grey skeleton that never resolves. | Dev always has data. | Polish, specific, actionable empty states (§6). Skeletons under 300 ms, no spinner copy for local reads. Errors keep her input. | Test: empty DB, airplane mode, corrupted last row — all three show the specified copy and none loses typed values. |

### Scaffold defects visible to her, today

| ID | file | what she sees | fix |
|---|---|---|---|
| **S-01** | `res/values/strings.xml:3` | Launcher label `GodzinyWyplaty` — camelCase, no `ł`, truncated to `GodzinyWyp…` on Pixel. It reads as a code identifier, not an app. | `app_name` = `Wypłata`. Wordmark inside: `Wypłata`. Never strip diacritics, in any surface incl. notification channel names. |
| **S-02** | `AndroidManifest.xml` | No `android:icon` at all → the default Android robot among her apps. This alone says "unfinished build". | Adaptive icon before the first device install; a simple `zł` monogram, Material You themed icon. |
| **S-03** | `res/values/themes.xml:3-6` | Parent is `android:Theme.Material` (the **dark** platform theme) with `statusBarColor=#00000000` over `windowBackground=#FFF8F6` ⇒ light status-bar icons (white clock, white battery) on a near-white bar. Also no `values-night`, so dark mode is a full-screen white flash. | `Theme.Material3.DayNight.NoActionBar` + `values-night`; `windowLightStatusBar=true` in light; `enableEdgeToEdge()` with insets consumed by the Compose scaffold. |
| **S-04** | `app/build.gradle:8,14` | `compileSdk 34 / targetSdk 34` on an Android 17 phone: no predictive back, no platform edge-to-edge behaviour, no new adaptive-layout APIs. The app looks a generation old next to her other apps. | `compileSdk`/`targetSdk` to the current platform (≥ 36), `android:enableOnBackInvokedCallback="true"`, back gesture closes the sheet with the predictive animation. |
| **S-05** | `res/values/strings.xml` (only file) | Zero `values-pl`, zero `plurals.xml`, no `locales_config.xml`. The app is Polish only by accident and structurally untranslatable. | Default locale = `pl`; `plurals.xml` from day one; `android:localeConfig` + in-app language switch when the second language lands. |
| **S-06** | `core/src/lib.rs:40-42` | `summary()` returns `"{}"` — there is no number behind the hero. Any UI built against it now shows a fabricated or zero amount. | Do not build the hero until the engine returns a typed month summary; until then the screen shows hours (X-04). |

---

## 2. Hero screen — hierarchy

One number, one sentence, one provenance line, one action.

```
┌──────────────────────────────────────────┐
│  ‹   Listopad 2026   ›          ⋮        │   ← month switcher, tap or swipe
│                                          │
│  Do wypłaty w listopadzie                │   ← label, 15 sp, secondary colour
│  ≈ 4 287,67 zł                           │   ← HERO 48–56 sp, 700, tabular figures
│  szacunkowo · 18 zmian                   │   ← provenance, 13 sp
│                                          │
│  brutto 5 564,43 zł   netto 4 394,40 zł   │   ← secondary row, one line, 14 sp
│  152 h · 14 h nocnych · 8 h nadgodzin     │   ← hours row, 14 sp
│                                          │
│  Wypłata 10 grudnia · za 12 dni           │   ← payday, 13 sp, quiet
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  Ostatnie zmiany                   │  │
│  │  wt 12.11 · 06:00–14:00 · 8 h      │  │   ← 3 latest rows, tap → edit
│  │  pon 11.11 · 14:00–22:00 · 8 h     │  │
│  │  sob 09.11 · 06:00–14:00 · 8 h     │  │
│  └────────────────────────────────────┘  │
│                                          │
│                        ( + Dodaj zmianę ) │   ← FAB, bottom-right, 56 dp
└──────────────────────────────────────────┘
```

Rules, in priority order:

1. **Hero = `Do wypłaty` (estimated), not brutto.** She opens the app to answer "ile mi wpadnie".
   Brutto above the fold is an accounting answer to a cash question. Brutto and netto stay, one line,
   half the type size.
2. **`≈` and the word `szacunkowo` are part of the value.** Not a tooltip, not a footnote. They must
   survive at 200 % font scale — if they don't fit, drop the secondary row, never the `≈`.
3. **Provenance on the hero line**: `szacunkowo · 18 zmian`. A number with no stated source is a rumour.
   When the month has a payslip, this line changes to `z paska · 10.12` and the `≈` disappears. Never
   both registers at once.
4. **No target, no progress ring, no streak, no "cel: 5 000 zł".** A salary is not a game; a ring that
   does not fill makes her feel behind. Cut (see §16).
5. **Nothing on this screen requires a decision.** It is read-only except `+` and tapping a row.
6. Tabular figures (`FontFeature "tnum"`) so digits do not dance when the number updates.
7. The number animates up on save only if animations are enabled system-wide, ≤ 350 ms, and never
   counts through intermediate values as if it were a slot machine — cross-fade to the new value.

---

## 3. The 3-tap flow, tap by tap

Cold app → saved shift, on the common path. Tap targets in the bottom 40 % of the screen.

**Tap 1 — `+ Dodaj zmianę` (FAB, bottom-right).**
A bottom sheet rises (60 % height, rest dimmed).
State on open:

- title `Nowa zmiana`
- day chips: `Dziś` · `Wczoraj` · `Inny dzień` — preselected: *today* if today has no shift, else the
  most recent day without a shift within 7 days. This is the subtle one: defaulting to *today* when
  Tuesday was skipped silently hides the gap; defaulting to the gap fixes the month without a second
  thought.
- `Godziny` row: `06:00 – 14:00`, two large steppers (start/end), 15-min step, 56 dp tall, long-press
  to snap to the hour. **No time picker dialog, no numeric keyboard.**
- preset chips: `6–14` · `4–12` · `14–22` · `10–18` — her four real patterns, ordered by frequency,
  derived from her own history after two weeks rather than hardcoded.
- derived, read-only, small: `8,5 h płatne · sobota: +250,00 DWS · 2 h nocne` — proof the app understood.
- primary button `Zapisz` (full width, 56 dp, bottom).
- Nothing else. No date picker, no "typ zmiany", no "stawka", no notes, no "czy nadgodziny".

**Tap 2 — a preset chip (`6–14`) or one stepper press.**
The derived line updates immediately. This is the only required interaction for ~⅔ of her shifts.

**Tap 3 — `Zapisz`.**
Sheet closes, hero cross-fades, snackbar: `Dodano: 8 h · +268,40 zł` + `Cofnij` (5 s).

Variants and their cost:

| situation | taps | path |
|---|---|---|
| standard shift, today | **3** | `+` → `6–14` → `Zapisz` |
| started 4 h early | **3** | `+` → `4–12` (preset exists, no stepper needed) |
| standard shift, yesterday | **4** | `+` → `Wczoraj` → `6–14` → `Zapisz` |
| night 22:00–06:00 | **4** | `+` → `14–22` → adjust end to `06:00` (one stepper press past midnight; the sheet shows `nocna, +6 h nocnych`) → `Zapisz` |
| a full forgotten week | 7–9 | week view → `Uzupełnij tydzień`, one row per day; this is the only multi-entry surface and it is **not** on the happy path |
| undo a mis-tap | **1** | `Cofnij` on the snackbar |

Hard rules:

- Three taps, counted by an instrumented test, is the acceptance criterion. A fourth field on this path
  is a regression, not a feature.
- The sheet never blocks on validation. `end < start` is legal (crosses midnight). `end == start` is
  rejected with `Godzina zakończenia musi być inna niż rozpoczęcia.`
- The date defaults must never overwrite an existing shift silently; if the chosen day already has one,
  the sheet opens **on that shift** with title `Edytuj zmianę` instead of creating a second.
- No "Zapisz i dodaj kolejną" — it turns a 20-second habit into a batch chore she will postpone. The
  week view exists for batching.
- Break convention is not a field here; it is a setting, and the derived `8,5 h płatne` line makes it
  visible (§1 X-08).

---

## 4. Month breakdown — content and order

The order is not a design preference. It is the order of the paper slip, so her eye can walk both
columns in the same direction. Numbers are her real totals; the per-line split is what the first OCR
run has to fill in.

1. **Total** — `Do wypłaty 4 287,67 zł` (state: `z paska` or `szacunkowo`)
2. **Hours** — `152 h · 14 h nocnych · 8 h nadgodzin` — hours before money, always. Hours are the only
   number she can verify from memory, so they come first as the anchor.
3. **Składniki** (earning lines, in the slip's order):
   `Podstawa` · `DWS (soboty)` · `Premia jakościowa` · `Premia frekwencyjna` · `Dodatek nocny` ·
   `Nadgodziny 50%` · `Nadgodziny 100%` · `Korekta z paska` (only when present)
4. **Potrącenia** (collapsed by default, minus signs, one summary line when collapsed):
   `ZUS` · `Zaliczka na PIT` · `PPK` · `MultiSport` · `Inne potrącenia`
5. **Suma kontrolna**: `brutto 5 564,43 · netto 4 394,40 · do wypłaty 4 287,67` — the three numbers from
   the slip, so the mapping is explicit.
6. **Zmiany** — per-day list, newest first: `wt 12.11 · 06:00–14:00 · 8 h · 268,40 zł`; day-type rows
   read `urlop · 8 h · 268,40 zł`, `L4 · 8 h`.
7. **CTA** — `Porównaj z paskiem` (or `Pasek dodany 10.12 · zobacz różnice`).

Rules:

- Section headers are exactly the slip's words: `Składniki`, `Potrącenia` — not `Wpływy`, not `Deductions`.
- Every line has one value, right-aligned, tabular. No percentages in the list (that is settings).
- `Do wypłaty` is a stored fact when a slip exists. The app must never present
  `brutto − netto` arithmetic as the explanation of the gap: measured, her gap is 106,73 zł = 1,92 % of
  brutto, which matches no clean PPK rate plus a 25 zł MultiSport — the composition is only knowable from
  the slip (§6).
- An empty section is omitted, not shown with `0,00 zł`. Six zeroes is noise that hides the one line that matters.
- Collapsed `Potrącenia` shows `−106,73 zł` on the header row so the gap between netto and do wypłaty is
  never a mystery.

---

## 5. Empty, loading and error states

| situation | copy | rule |
|---|---|---|
| month with no shifts | `Nie ma jeszcze żadnych zmian w listopadzie.` + button `Dodaj pierwszą zmianę` | no illustration, no `Brak danych`, no sad face |
| first run, no rates | `Najpierw stawki. Możesz je odczytać z paska.` + `Zeskanuj pasek` / `Wpiszę ręcznie` / `Pomiń` | skipping is allowed and never blocks entry |
| local read in flight | skeleton blocks, no text | local reads are < 50 ms; a spinner that flashes is worse than nothing |
| slow read (> 300 ms) | `Wczytuję zmiany…` | one line, no percentage |
| save failed | `Nie udało się zapisać zmiany. Spróbuj jeszcze raz.` | **the sheet stays open with her values intact**; never clear a form on failure |
| load failed | `Nie udało się wczytać zmian.` + `Odśwież` | never an empty state that pretends the month is empty |
| OCR failed | see §6 | three distinct causes, three distinct sentences |
| no rates but has hours | hero = `152 h w listopadzie`, subline `Dodaj stawki, żeby zobaczyć kwoty` | never `0,00 zł` |
| offline | nothing shown — the app is local | one line in settings: `Wszystko działa bez internetu.` as reassurance, not as an error |
| empty week/day list | `Brak zmian w tym tygodniu.` | short, factual, no exclamation |

Tone rule for all of the above: the app states the situation and offers the next action in the same
breath. It never apologises (`Przepraszamy`), never blames (`Błędne dane`), never uses `!`.

---

## 6. Payslip OCR — the three screens

Entry point: `Zeskanuj pasek` inside the month view (§4 CTA). Never on the home hero — the hero is a
glance surface, and a camera button next to a number she reads in a shop queue is wrong.

**Screen 1 — camera.**
`Ustaw pasek w ramce` + frame overlay + `Zrób zdjęcie` / `Wybierz z galerii` / torch toggle. Auto-capture
when the frame is full and steady. She takes this photo at the kitchen table at night, so: torch
prefilled **on** when ambient light is low, and a hint `Bez cienia — najlepiej na płasko`.

**Screen 2 — `Sprawdź, co odczytałam`.**
A form, one row per slip line, values prefilled. Confidence is not a percentage, it is a state:
amber dot + the row label only for the ones to check (`Sprawdź: Dodatek nocny`). Everything else is
plain. Buttons: `Zapisz pasek` (primary), `Wpisz kwoty ręcznie` (always available — this is the escape
hatch that keeps the feature usable when OCR is bad), and per-row edit.
**Nothing is written to the month until she taps `Zapisz pasek`.** An OCR value that saves itself is how
a wrong number gets into a month she will not re-open.

**Screen 3 — `Porównanie z paskiem`.**
Two columns, `Pasek` and `Moje wyliczenia`, one delta column. Matching lines are quiet with a small `✓`;
mismatches are amber with a one-sentence cause hint, not a red error:

- `Różnica 12,40 zł w podstawie. Możliwe, że brakuje jednej zmiany.`
- `Nadgodziny: pasek 6 h, u Ciebie 8 h.`
- `Dodatek nocny: pasek 96,00 zł, u Ciebie 76,80 zł. Sprawdź stawkę nocną.`

Then two actions, and their hierarchy matters more than their wording:

1. `Popraw zmiany` — jumps to the day list **filtered to the mismatching days**, not to the whole month.
2. `Zapisz różnicę jako korektę` — writes one `Korekta z paska` line so the month matches the slip
   without her finding the wrong shift.

Action 2 is the single most important affordance in this app. The alternative — "find which of 22 shifts
is off by 12,40" — is a chore nobody does, and an app that cannot be made to agree with reality gets
deleted, not debugged.

**Failure branches, verbatim:**

| cause | copy | next |
|---|---|---|
| photo unreadable | `Nie udało się odczytać paska. Spróbuj jeszcze raz przy lepszym świetle, bez cienia.` | back to camera with torch on |
| not a payslip | `To nie wygląda na pasek wypłaty.` | `Zrób inne zdjęcie` / `Wpisz ręcznie` |
| partial parse | `Odczytano 4 z 7 kwot. Uzupełnij brakujące.` | screen 2 with the blanks focused, still saving nothing |
| slip for another month | `Ten pasek jest z października. Zapisujemy do października?` | explicit choice, never a silent guess |

**Privacy wording** — only if the implementation makes it true:

- `Zdjęcie zostaje na telefonie. Nie wysyłamy go nigdzie.` — true with bundled ML Kit text recognition
  (on-device). It becomes a lie the day anyone adds a cloud fallback, so the string and the dependency
  must be reviewed together.
- `Usuń zdjęcie po odczytaniu` — default **on**; only the confirmed numbers persist.
- `Twoje zarobki są tylko na tym telefonie.` — settings, under `Prywatność`, together with
  `Kopia zapasowa` and `Zablokuj aplikację`.
- Never `Anonimowe dane pomagają ulepszać aplikację` — there is no such feature and the sentence alone
  costs trust.

---

## 7. Widget

| size | content | why nothing more |
|---|---|---|
| 2×1 | `Do wypłaty` / `≈ 4 287,67 zł` | at 200 % font scale this is already two long lines |
| 4×2 | `Do wypłaty w listopadzie` / `≈ 4 287,67 zł` / `18 zmian · 152 h` / small `+` | the `+` opens the sheet directly — one tap from the home screen to a saved shift |

Hard limits: no chart, no per-day rows, no settings, no scroll, no second tap target besides `+`, no
money in the lock-screen variant. Zero state: `Dodaj pierwszą zmianę`. Refreshed on write, app open,
midnight and date/timezone change (§1 X-07). One setting: `Ukryj kwoty w widżecie` → shows hours only,
for anyone whose phone shows widgets on the lock screen. That is the entire widget.

---

## 8. Reminder — wording and time

Channel: `Przypomnienia o zmianach`, description `Jedno przypomnienie wieczorem, gdy nie ma jeszcze
dzisiejszej zmiany.` One channel only, so muting it does not kill anything else.

Timing, derived per day:

- base **20:30** — after dinner, before bed, and late enough that a 14–22 shift is over… which it is not,
  hence the branch below.
- if today's shift ends ≥ 21:30 → fire **next day 09:00**, worded as *wczoraj*.
- skip days with no shift and nothing to log. Skip a day already logged.
- one notification per day maximum; no streaks, no badge counts, no "3 dni z rzędu!".

Copy (title / body / action):

- `Dodaj dzisiejszą zmianę` / `6:00–14:00 · 8 h. Zapisać?` / `Zapisz` + `Zmień`
- after a 22:00 finish: `Dodaj wczorajszą zmianę` / `14:00–22:00 · 8 h. Zapisać?` / `Zapisz` + `Zmień`
- Sunday 19:00, only if gaps: `W tym tygodniu brakuje 2 zmian` / `Uzupełnij, żeby listopad się zgadzał.`

Rules: the notification body carries **hours, never złoty** — a lock screen is public. The action button
writes only on an explicit tap (never on dismissal), and the write is undoable from the snackbar on next
open. No `Nie zapomnij!`, no `Hej!`, no emoji in the title, no second reminder in the same evening.

---

## 9. Dark mode and Material You

- `Theme.Material3.DayNight` with `values-night`; theme choice: `Jak w systemie` (default) · `Jasny` ·
  `Ciemny` · `Czarny`. Four options, no more. `Czarny` is `#000` background — on her AMOLED it is the
  one people actually pick.
- Dynamic colour (`dynamicLightColorScheme` / `dynamicDarkColorScheme`, API 31+, minSdk is 33) for
  **surfaces and chrome only**.
- **Money colours are fixed tokens, never dynamic.** A wallpaper must not be able to turn `dodatek nocny`
  pink or `potrącenia` into a colour that reads as an error. Positive lines use the same neutral ink as
  the rest; only `−` lines get a muted red, and the sign is always there, so colour is never the only
  carrier.
- Hero card: `surfaceContainerHigh`, not a saturated brand fill. A full-bleed colour behind the number
  steals contrast exactly where it must be highest.
- Contrast: hero ≥ 7:1 against its card in both themes; secondary text ≥ 4.5:1. Do not use
  `colorScheme.outline` for any amount — it sits near 3:1.
- No pure white `#FFF8F6` window background in dark mode: the current scaffold's `#FFF8F6`
  (`themes.xml:4`) is a flashbang at 22:30 and, with the transparent status bar, renders white icons on
  off-white (S-03).
- Splash: same background as the first frame; a white splash into a dark app is the classic "cheap" tell.

---

## 10. One-hand reachability (Pixel 7, 412 × 915 dp)

- Reading zone: top 45 % — the hero lives here; it is read, never tapped.
- Action zone: bottom 25 % — `+`, `Zapisz`, sheet buttons, month arrows, `Cofnij`.
- Nothing destructive in a top bar. `⋯` holds at most `Ustawienia`, `Pomoc`, `O aplikacji`.
- Bottom sheets, not centred dialogs (a centred dialog puts its buttons at mid-screen, the worst reach).
- No horizontal carousel for primary content: swiping sideways one-handed while holding a bag is
  unreliable, and a half-visible next card looks like clipped content.
- Month switching: `‹ Listopad 2026 ›` at the top **and** horizontal swipe on the content, so either
  hand works. Never a dropdown — a dropdown's list opens under the finger and hides the value.
- Rows 56 dp; the FAB 56 dp; steppers 56 dp tall with 48 dp targets. The `Cofnij` snackbar must not sit
  under the FAB.
- Gesture navigation: the bottom 24 dp is reserved by the system; keep the FAB 16 dp above it.

---

## 11. What goes behind `Zaawansowane`

Behind `Ustawienia → Zaawansowane`, and nowhere else:

- the rate model: `Stawka godzinowa`, `Dodatek nocny za godzinę`, `DWS za sobotę`, `Premia jakościowa`,
  `Premia frekwencyjna` (fixed amount vs per-hour — one segmented control, no formulas in the UI)
- `Przerwa płatna (wliczona w czas pracy)`
- `Dzień wypłaty` (default 10), `Miesiąc rozliczeniowy` (calendar month, changeable but discouraged)
- tax/PPK parameters — **only** as "override the profile", never as the primary model
- `Kopia zapasowa` / `Przywróć`, `Eksport CSV`, `Usuń wszystkie dane` (double confirm, typed)
- `Zablokuj aplikację`, `Język`, `Wygląd`, `Ukryj kwoty w widżecie`

Never behind advanced: anything she touches weekly (day types, break visibility, undo, month nav).
The settings root shows at most six rows; `Zaawansowane` is the seventh. A settings screen with 25 rows
in a two-screen app is a smell that the app has no opinion.

First run is the exception: rates are asked up front, once, with `Pomiń` — because the hero is a lie
without them (X-04). After that, settings are a place she visits twice a year.

---

## 12. Accessibility

- **Font scale to 200 %** (per-app scaling exists since Android 13 and she may use it): `sp` everywhere,
  no fixed `height()` on text rows, hero steps down 56 → 40 sp at `fontScale ≥ 1,5` instead of
  ellipsising. Nothing may be clipped at 2.0 — the amount is the content.
- **Contrast**: hero ≥ 7:1, body ≥ 4.5:1, in both themes and on the dynamic-colour surfaces.
- **Touch targets** ≥ 48 dp, 8 dp apart. The steppers get 56 dp because they are pressed repeatedly.
- **TalkBack**: the hero is one node with a spoken sentence —
  `Do wypłaty w listopadzie, szacunkowo, cztery tysiące dwieście osiemdziesiąt siedem złotych
  sześćdziesiąt siedem groszy. Osiemnaście zmian, sto pięćdziesiąt dwie godziny.`
  Never `4 287,67`. Each day row: `wtorek, dwunasty listopada, od szóstej do czternastej, osiem godzin,
  dwieście sześćdziesiąt osiem złotych czterdzieści groszy.` Decorative `≈` reads as `około`.
- **Colour is never the only signal**: every deduction carries `−`, every mismatch carries the word
  `różnica` plus a sentence.
- **Reduce motion**: if system animations are off, cross-fade instantly and skip the number animation.
  Haptics on save (`Confirm`) are the one piece of feedback that works with the screen off.
- **Dyslexia/reading**: short sentences, no all-caps, no italic amounts, line length under ~40 chars in
  sheets.
- **No time-limited interactions**: the snackbar's undo is 5 s, but the same action is reachable from the
  edit sheet — the snackbar is a convenience, not the only door.

---

## 13. i18n — the four locales

Polish is the source language and the domain language. EN/UA/RU are translations of the chrome, never of
the payroll vocabulary.

**Plurals.** Polish needs `one / few / many / other`: `few` for 2–4 and 22–24, `many` for 5–21, 25–31,
`one` only for 1. Measured with `Intl.PluralRules("pl-PL")`: 1→one, 2→few, 5→many, 12→many, 22→few,
25→many, 102→few, 112→many. Ukrainian and Russian need the same four categories; English needs two.
So: ICU plural messages / `res/values/plurals.xml`, one entry per counted noun — `zmiana`, `godzina`,
`dzień`, `złoty`, `nocna godzina`, `potrącenie`. Never `"$count zmian"` string concatenation.

**Money.** One formatter, input `Long` grosze, output `"4 287,67 zł"`:
grouping separator **NBSP**, decimal **comma**, `zł` after a NBSP, always two decimals for money and
none for hours. Pinned to `pl-PL` **regardless of UI language** — switching the app to English must not
turn `4 287,67` into `4,287.67`, because the number is compared against a Polish payslip, not read as
English prose.

Measured trap: CLDR for `pl-PL` does not group four-digit numbers.
`Intl.NumberFormat("pl-PL",{style:"currency",currency:"PLN"}).format(4287.67)` → `"4287,67 zł"` while
`format(12345.67)` → `"12 345,67 zł"`. Her slip prints `5 564,43` with a space. Use a `DecimalFormat`
with pattern `#,##0.00` and `DecimalFormatSymbols(Locale("pl","PL"))` (it groups from four digits), not
a locale default, and golden-test 4- and 5-digit values. On the reconciliation screen the two numbers
must look like the same number or she will read a formatting difference as a money difference.

**Dates and time.** 24-hour clock only, week starts **Monday**, `pon. wt. śr. czw. pt. sob. nd.`,
`12 listopada`, `listopad 2026`. Force `Locale("pl","PL")` for date/time formatting, not only for
translation — an en-US emulator otherwise renders `2:00 PM` and a Sunday-first week (X-15).

**Month cases.** `Listopad 2026` (nominative, header) vs `w listopadzie` (locative, hero label) vs
`10 grudnia` (genitive, payday). Do not build these by concatenation: `"w " + month` yields
`w wrzesień` / `w listopad`. Keep a 12-entry locative table (`w styczniu, w lutym, w marcu, w kwietniu,
w maju, w czerwcu, w lipcu, w sierpniu, we wrześniu, w październiku, w listopadzie, w grudniu`) — note
`we wrześniu` — and golden-test all twelve. Android's `LLLL` gives the nominative, `d MMMM` the genitive;
neither gives the locative, so the table is the fix.

**Domain terms are data, not UI text.** `DWS`, `PPK`, `ZUS`, `brutto`, `netto`, `do wypłaty`,
`nadgodziny`, `dodatek nocny`, `premia jakościowa`, `premia frekwencyjna` stay Polish in every locale —
optionally with a translated subtitle in parentheses on first sight. A translated payslip line makes
reconciliation impossible: she is holding a Polish document, and the app's job is to match it.

**Currency in export**: `PLN` in CSV (machine-readable), `zł` on screen. Never `zl`, never `PL`, never a
dot decimal.

**Locale plumbing**: `android:localeConfig` + `res/xml/locales_config.xml`; `values-pl` is the default
resource set (not `values`), so the Polish strings are the source of truth and missing translations fall
back to Polish, never to English. In-app switch: `Język` → `Polski / English / Українська / Русский`,
`Jak w systemie` first.

**UA/RU specifics**: same four plural categories, Cyrillic throughout (the system font covers it — no
bundled font), and `грн` must never appear; the currency is `zł` in all four locales because the money is
earned in Poland. A UA translation that says `зарплата` is fine; one that says `виплата` next to a
Polish slip line is confusing — keep the slip lines Polish.

---

## 14. Vocabulary — what she says vs what the app must not say

| must appear (PL) | where | never |
|---|---|---|
| `Do wypłaty` | hero, widget, month total | `Payout`, `Wypłata netto`, `Na konto` (only as a subtitle once) |
| `brutto` / `netto` | secondary row, reconciliation | `Gross` / `Net` |
| `Podstawa` (subtitle `Wynagrodzenie zasadnicze` when matching the slip) | breakdown | `Wynagrodzenie` alone, `Salary`, `Base pay` |
| `DWS (soboty)` | breakdown line | `Dodatek weekendowy` (her slip says DWS), `Saturday bonus` |
| `Premia jakościowa` / `Premia frekwencyjna` | breakdown | `Quality bonus` / `Attendance bonus`, `Premia` unqualified |
| `Dodatek nocny` | breakdown | `Night bonus`, `Dodatek za pracę w nocy` on the row (subtitle ok) |
| `Nadgodziny 50%` / `Nadgodziny 100%` | breakdown | `Overtime`, `Godziny dodatkowe` (different legal thing) |
| `Potrącenia` | section | `Deductions`, `Odliczenia` |
| `ZUS`, `PPK`, `MultiSport`, `Zaliczka na PIT` | deductions | `Ubezpieczenia`, `Social security`, `Podatek` alone |
| `pasek` / `pasek wypłaty` | OCR, reconciliation | `Payslip`, `lista płac` (that is the employer's document) |
| `zmiana` | everywhere | `Shift`, `szychta` (regional, may not be her word) |
| `grafik` | future-shift calendar | `Kalendarz zmian`, `Schedule` |
| `umowa o pracę` | settings only, in the rates block, with no type picker | `Employment contract`, `Typ umowy`, `Kontrakt` |
| `urlop`, `L4`, `święto` | day types | `Vacation`, `Sick leave` |
| `Wypłata 10 grudnia` | payday line | `Payday` |

Also banned in every surface: `Państwo`, `Użytkownik`, `proszę`, `!` in body copy, `Brak danych`,
`Wystąpił błąd`, `Operacja zakończona pomyślnie`, anything in `SCREAMING CAPS`, and any string with a
stripped diacritic. Tone: short, warm, second person only where it helps (`Twoje zarobki`), imperative
for actions (`Dodaj`, `Zapisz`, `Popraw`) — not for scolding.

**Grammatical gender of the app's voice — decide once.** Polish past tense forces a gender
(`odczytałam` / `odczytałem`), so one warm sentence in `Sprawdź, co odczytałam` quietly commits every
future string and all three translations to a feminine persona. Rule: keep the persona in that one
title (it reads like a person helping, which is the point of this app) and use impersonal or
second-person forms everywhere else — `Zapisano pasek`, `Usunięto zmianę`, `Nie udało się zapisać`.
Otherwise the builders will write `Dodałam zmianę` in a notification and the app will sound like it is
talking about itself.


---

## 15. Top 5 things that would make her delete the app

1. **A wrong number with no explanation.** One month where the app says 4 310 and the slip says 4 287,67,
   and the app cannot be made to agree, and it is over. Measured: the textbook model misses her real
   netto by 24,99 zł, so this is not hypothetical — a hardcoded tax engine ships wrong. Prevention: the
   slip is the source of truth, the `korekta` line exists, and the reconciliation screen names the cause
   in one sentence (§4, §6).
2. **Reality does not fit.** She takes `urlop` in July, gets `L4` in February, works a 22:00–06:00 night,
   and the app cannot hold it. Then it is a diary, and a diary is not worth opening. Five day types and
   a midnight-crossing shift must exist before the first release (X-02).
3. **The entry costs more than three taps or asks her a payroll question.** She does not know whether
   Saturday counts as `nadgodziny`, and she should not have to. Three taps, everything derived (X-03).
4. **A privacy smell.** An account, a login, an upload, a permission she cannot explain, or no way to lock
   the app. For salary data the tolerance is zero. Local-only, no `INTERNET`, biometric lock, photo
   deleted after parse (X-05).
5. **A surface that is stale or nagging, in an app that looks like a demo.** Widget showing last month on
   the 1st, a reminder at 23:10 during her shift, `GodzinyWyplaty` as the launcher name, the default
   Android robot icon, `Shift` in a menu. Each is small; together they say "nobody finished this" (S-01,
   S-02, X-06, X-07).

Runner-up, and the one I would fix first because it is cheapest: **Polish that looks machine-written.**
`w listopad`, `5 zmiana`, `Brak danych`, `Państwo` — she cannot articulate why, but she will feel it on
the first screen and it colours everything after.

---

## 16. Copy list (Polish) — shippable strings

Formatting: `{kwota}` is a pre-formatted money string, `{n}` an integer, `{miesiąc}` from the locative
table. Every `{n}` string is a plural resource, not concatenation.

### Home

| key | string | note |
|---|---|---|
| `app_name` | `Wypłata` | launcher label; max 9 chars before truncation |
| `hero_label` | `Do wypłaty w {miesiąc}` | locative from the table |
| `hero_estimate` | `≈ {kwota}` | `≈` is part of the value |
| `hero_provenance_est` | `szacunkowo · {n} zmian` | plural |
| `hero_provenance_slip` | `z paska · {data}` | replaces `szacunkowo` |
| `hero_secondary` | `brutto {kwota} · netto {kwota}` | one line |
| `hero_hours` | `{h} · {n} h nocnych · {n} h nadgodzin` | plural on `godzina` |
| `payday` | `Wypłata {data} · za {n} dni` | plural on `dzień` |
| `fab_add` | `Dodaj zmianę` | extended FAB first 3 launches, then icon |
| `month_prev` / `month_next` | `Poprzedni miesiąc` / `Następny miesiąc` | content descriptions |
| `latest_shifts` | `Ostatnie zmiany` | |
| `undo_saved` | `Dodano: {h} · +{kwota}` | + action `Cofnij` |

### Add / edit shift

| key | string | note |
|---|---|---|
| `shift_new` | `Nowa zmiana` | sheet title |
| `shift_edit` | `Edytuj zmianę` | when the day already has one |
| `day_today` / `day_yesterday` / `day_other` | `Dziś` / `Wczoraj` / `Inny dzień` | |
| `time_range` | `{start} – {end}` | 24 h |
| `presets_label` | `Twoje godziny` | chips below |
| `derived_paid` | `{h} płatne` | e.g. `8,5 h płatne` |
| `derived_night` | `{n} h nocne` | plural |
| `derived_dws` | `sobota · +{kwota} DWS` | |
| `save` | `Zapisz` | |
| `delete_shift` | `Usuń zmianę` | red, in the sheet |
| `delete_confirm` | `Usunąć tę zmianę?` / `Usuń` / `Anuluj` | |
| `err_same_time` | `Godzina zakończenia musi być inna niż rozpoczęcia.` | |
| `err_save` | `Nie udało się zapisać zmiany. Spróbuj jeszcze raz.` | sheet stays open |
| `undo_delete` | `Usunięto zmianę` | + `Cofnij` |

### Month

| key | string | note |
|---|---|---|
| `month_header` | `{Miesiąc} {rok}` | e.g. `Listopad 2026` |
| `total_to_pay` | `Do wypłaty` | |
| `section_hours` | `Godziny` | |
| `section_components` | `Składniki` | |
| `section_deductions` | `Potrącenia` | collapsed shows `−{kwota}` |
| `line_base` | `Podstawa` | |
| `line_dws` | `DWS (soboty)` | |
| `line_quality` | `Premia jakościowa` | |
| `line_attendance` | `Premia frekwencyjna` | |
| `line_night` | `Dodatek nocny` | |
| `line_ot50` / `line_ot100` | `Nadgodziny 50%` / `Nadgodziny 100%` | |
| `line_correction` | `Korekta z paska` | only when present |
| `line_zus` | `ZUS` | |
| `line_pit` | `Zaliczka na PIT` | |
| `line_ppk` | `PPK` | |
| `line_multisport` | `MultiSport` | |
| `check_sum` | `brutto {kwota} · netto {kwota} · do wypłaty {kwota}` | |
| `section_shifts` | `Zmiany` | |
| `cta_compare` | `Porównaj z paskiem` | |
| `cta_compare_done` | `Pasek dodany {data} · zobacz różnice` | |
| `empty_month` | `Nie ma jeszcze żadnych zmian w {miesiąc}.` | locative |
| `empty_month_cta` | `Dodaj pierwszą zmianę` | |
| `empty_week` | `Brak zmian w tym tygodniu.` | |

### Payslip OCR

| key | string | note |
|---|---|---|
| `scan_title` | `Zeskanuj pasek` | |
| `scan_frame_hint` | `Ustaw pasek w ramce` | |
| `scan_hint_light` | `Bez cienia — najlepiej na płasko` | |
| `scan_shoot` / `scan_gallery` | `Zrób zdjęcie` / `Wybierz z galerii` | |
| `scan_processing` | `Odczytuję pasek…` | < 3 s |
| `scan_confirm_title` | `Sprawdź, co odczytałam` | |
| `scan_check_field` | `Sprawdź: {pole}` | amber, low confidence |
| `scan_save` | `Zapisz pasek` | |
| `scan_manual` | `Wpisz kwoty ręcznie` | always present |
| `scan_err_blurry` | `Nie udało się odczytać paska. Spróbuj jeszcze raz przy lepszym świetle, bez cienia.` | |
| `scan_err_not_slip` | `To nie wygląda na pasek wypłaty.` | |
| `scan_err_partial` | `Odczytano {a} z {b} kwot. Uzupełnij brakujące.` | |
| `scan_wrong_month` | `Ten pasek jest z {miesiąc}. Zapisujemy do {miesiąc}?` | genitive |
| `privacy_photo` | `Zdjęcie zostaje na telefonie. Nie wysyłamy go nigdzie.` | must stay true |
| `privacy_delete_photo` | `Usuń zdjęcie po odczytaniu` | default on |

### Reconciliation

| key | string | note |
|---|---|---|
| `cmp_title` | `Porównanie z paskiem` | |
| `cmp_slip` / `cmp_mine` / `cmp_diff` | `Pasek` / `Moje wyliczenia` / `Różnica` | column heads |
| `cmp_match` | `Zgadza się` | ✓ |
| `cmp_missing_shift` | `Różnica {kwota} w podstawie. Możliwe, że brakuje jednej zmiany.` | |
| `cmp_overtime` | `Nadgodziny: pasek {h}, u Ciebie {h}.` | |
| `cmp_night_rate` | `Dodatek nocny: pasek {kwota}, u Ciebie {kwota}. Sprawdź stawkę nocną.` | |
| `cmp_fix_shifts` | `Popraw zmiany` | filtered to mismatches |
| `cmp_as_correction` | `Zapisz różnicę jako korektę` | the escape hatch |

### Reminder, widget, settings

| key | string | note |
|---|---|---|
| `notif_channel` | `Przypomnienia o zmianach` | channel name |
| `notif_channel_desc` | `Jedno przypomnienie wieczorem, gdy nie ma jeszcze dzisiejszej zmiany.` | |
| `notif_title` | `Dodaj dzisiejszą zmianę` | |
| `notif_body` | `{start}–{end} · {h}. Zapisać?` | hours, never złoty |
| `notif_action_save` / `notif_action_edit` | `Zapisz` / `Zmień` | |
| `notif_week_title` | `W tym tygodniu brakuje {n} zmian` | plural |
| `notif_week_body` | `Uzupełnij, żeby {miesiąc} się zgadzał.` | locative |
| `widget_label` | `Do wypłaty w {miesiąc}` | 4×2 only |
| `widget_hours` | `{n} zmian · {h}` | plural |
| `widget_empty` | `Dodaj pierwszą zmianę` | |
| `settings_title` | `Ustawienia` | |
| `settings_rates` | `Stawki i dodatki` | |
| `settings_break` | `Przerwa płatna (wliczona w czas pracy)` | |
| `settings_payday` | `Dzień wypłaty` | |
| `settings_advanced` | `Zaawansowane` | |
| `settings_backup` | `Kopia zapasowa` | |
| `settings_lock` | `Zablokuj aplikację` | |
| `settings_language` | `Język` | `Jak w systemie` first |
| `settings_theme` | `Wygląd` | `Jak w systemie` / `Jasny` / `Ciemny` / `Czarny` |
| `settings_privacy` | `Prywatność` | `Twoje zarobki są tylko na tym telefonie.` |
| `settings_offline` | `Wszystko działa bez internetu.` | reassurance, not an error |
| `daytype_holiday` | `Urlop` | |
| `daytype_sick` | `L4` | |
| `daytype_public` | `Święto` | |

---

## 17. What I would cut (ponytail)

- **The 4-voice council's most tempting feature: a "cel miesięczny" / progress ring.** Salary is not a
  game and a ring at 80 % makes her feel behind. Cut.
- **Charts.** A bar chart of 12 months answers no question she asks; the month list answers all of them.
- **A second "statistics" tab.** One screen, one month, scrollable. Everything else is settings.
- **"Zapisz i dodaj kolejną".** Turns a habit into a batch chore.
- **Notes per shift, tags, categories.** She has no taxonomy and will not build one.
- **Cloud sync / account / multi-device.** It is her phone, one user, no network. The backup/restore
  button is the honest 20 % of sync that costs 2 % of the work.
- **Animated onboarding tour.** Three screens with real choices beat five with pictures.
- **A contract-type picker.** She has one `umowa o pracę`; modelling `zlecenie`, `B2B` and student statuses
  would put a dropdown on the rates screen and invite her to pick wrong. One line in settings, no choice.
- **A separate "grafik" editor.** The future-shift calendar is a read-only list of upcoming days she can
  add one at a time — not a drag-and-drop planner.

What I would *not* cut, even though it looks like scope: the `korekta` line, the five day types, the
midnight-crossing shift, the app lock, the plural resources, and the 200 %-font-scale test. Each one is
the difference between an app she keeps and an app she deletes.

---

## 18. Verdict

She will keep this app if, and only if, it is faster than her memory and never disagrees with her
payslip. That means: one hero number she understands at a glance (`Do wypłaty`, with `≈` and
`szacunkowo` welded to it), three taps to log the shift she just worked, every allowance derived rather
than asked, and once a month a comparison screen that either proves the app right or lets her make it
right with one line. Everything in the brief that does not serve those three moments is scope I would
cut. The five things that kill it: a wrong number with no explanation, a month reality does not fit
(`urlop`, `L4`, a 22:00–06:00 night), an entry that costs four taps or asks a payroll question, a
privacy smell, and a stale widget or a nagging reminder in an app that still looks like the scaffold —
`GodzinyWyplaty` on the launcher, the default Android robot, `Shift` in a menu, `w listopad`, `5 zmiana`.
The cheapest of those to fix is also the one she will feel first: Polish that sounds written by a person,
not generated. Fix the copy, the icon and the status bar before the payroll engine, because the engine
can be wrong and forgiven once; the first screen cannot.
