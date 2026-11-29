# UI v2 — plan (before code)

Decisions taken from `docs/preview/ui-lab.html`:

| # | element | choice |
|---|---|---|
| 1 | time picker | wheel drum, paper frame with hard shadow (variant A) |
| 2 | switch | pixel style (variant B), centred in its row |
| 3 | radio / multi-choice | sliding island (variant A) |
| 4 | buttons | Voxybuns slab, **square corners**, primary/ghost/small/icon |
| 5 | bottom tabs | island selection, **text only, no icons** |
| 6 | input font | Black 17 sp (same family as values) |
| 7 | batch plan sheet | accepted as mocked |
| — | paid break | row `Przerwa 30 min` + pixel switch (kills the off-sized chip) |
| — | dark theme | Auto / Jasny / Ciemny, warm charcoal `#17181C` / `#23252B`; text `#D9D2C3` (ok), **borders must not glow** — card border `#4F4A41`, hairlines `#3A362F`, shadow `#0A0B0D`, accent borders keep terra `#C4643F` |

## Workstreams (disjoint write zones)

**W1 — theme tokens + mode.** `ui/theme/**`, `core/Settings`, `data/SettingsStore`, `AppLocale`-style
mode handling. Add `themeMode: "auto"|"light"|"dark"`. Provide dark palette. Keep the existing
`Paper.*` call sites working: `Paper` becomes theme-aware (either a CompositionLocal-backed holder or
a state-backed singleton — decide in council), so ~200 usages do not need a rename pass.
`PaperBackground` dot grid adapts (ink 8 % on charcoal).

**W2 — components.** `ui/components/**` only. Rewrite `PaperSwitch` (pixel, 34 dp tall, knob 26 dp,
terra/sage track, centred), `Segmented` (island, 220 ms overshoot), `PaperButton` (Voxybuns slab:
ink chassis, inner plate that translates 2 dp, square corners, 4 variants), `PaperInput` (Black 17 sp,
same family), tab bar (island behind the active label, no icons, text 14 sp).

**W3 — wheel time picker.** New `ui/components/WheelTimePicker.kt`: two `LazyColumn`s with snap
(46 dp rows, 3 visible), paper frame, selection band, 5-minute step, `value: Int` + `onChange`.
Replace `TimeField` in `AddShift` and reuse in the batch sheet.

**W4 — batch planning.** `ui/screens/Calendar.kt` + a new `PlanSheet.kt`: drag across days selects a
range (painted sand), release opens a sheet with weekday chips (preselected from the range), two wheel
pickers, "powtórz tygodni" stepper 1–8, live count (`= 12 zmian`), `Zaplanuj` writes planned shifts.
Conflict rule: never touch worked days, overwrite existing *planned* entries.

**W5 — integration.** Parent: wire the sheet into `AppNav`, paid-break row, remove dead chips,
fonts, dark-mode switch in Settings, build, emulator pass, release 1.2.0.

## Risks to settle in council

1. `object Paper` is a static singleton; dark theme needs runtime colours. Rename pass across ~15
   files vs. a state-backed singleton: which is less risky for a one-session change?
2. Wheel on Compose: `LazyColumn` + `rememberLazyListState` snap (`snapFlingBehavior`) vs.
   `verticalScroll` + manual snap. 24 items × 2 wheels × 2 instances (add + plan sheet) — cost?
3. Tab bar with 4 Polish labels and an island: does the island fit at font scale 1.3? Fallback?
4. Batch plan semantics: timezone-free local dates, weeks = 7-day steps from the selected Monday?
   What happens on holidays and existing worked shifts on the same date?
5. Dark theme and the payslip screen: ML Kit photo preview + diff colours (red/green) need dark-safe
   values that keep ≥4.5:1.
6. Scope: ship all five in one release, or land theme+components first (1.2.0) and the planner in
   1.3.0?

## Status — shipped in 1.2.0

Done and verified on the emulator (API 34, 1080×2400, ru locale):
- runtime palette (`object Paper` getters over `mutableStateOf(PaperPalette)`), Auto/Jasny/Ciemny in
  Settings, system bars follow, no pure white, borders on `Paper.Border` (`#4F4A41`);
- wheel time picker (1-minute steps, snap, readout, TalkBack custom actions) in Add-shift;
- pixel switch (48 dp target) for paid break, PIT under 26, reduce motion;
- island segmented for theme, night base, language;
- square Voxybuns buttons;
- island tab bar, text only, 14 sp shrinking to 11 sp;
- Black 17 sp input text;
- batch planner: long-press + drag in the calendar, Mon–Sat preselected from the range, two wheels,
  1–8 weeks, "overwrite planned" switch, worked days skipped, one atomic write; start clamped to today;
- `Shift.paidBreak` is per shift, seeded from Settings; older files read as paid.

Deferred on purpose: holidays inside a batch, tabs at fontScale ≥ 1.5, iOS-style wheel inertia,
widget dark mode, planner conflicts *preview* list (only counts are shown).
