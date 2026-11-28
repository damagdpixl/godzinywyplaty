# Design — Compose port of the Cooker paper/sticker system

Source of truth: `D:\Ai\projects\cooker\HANDOFF-design.md` (verified in Chromium at 390×844).
The app is Android-only; translate the surface, not the DOM.

## Look in one line

Warm cream paper with a dotted grid; every block is a cut paper sticker: 2 dp ink border, 3 dp radius,
hard offset ink shadow (10 dp), hand tilt −1.2° (every second card +0.8°). Terracotta accent, sage
secondary, near-black ink. No blur, no glass, no gradients (except none), no purple.

## Tokens (exact)

| token | value |
|---|---|
| cream / background | `#F6F1E7` |
| paper (cards, buttons, inputs) | `#FFFAF0` |
| sand (chips, pill, disabled) | `#E8DFCC` |
| ink (borders, text, shadows) | `#22252A` |
| muted text | `#565A50` |
| dim (≥14 sp only) | `#6B6F63` |
| sage | `#6B7F5E` |
| sage dark (selected, tab active) | `#4F6044` |
| terra | `#C4643F` |
| terra ink (primary button bg, links) | `#A9502C` |
| danger | `#A33A24` |

Contrast (measured in the source, do not "improve"): muted 6.0:1, dim 4.6:1, focus ring 4.82:1.
Dim is forbidden on tinted rows — use muted there.

## Type

- Body: system sans (`FontFamily.SansSerif`), 17 sp, line-height 1.5 (26 sp).
- Display: `FontFamily.SansSerif` with `FontWeight.Black` (900), tight tracking −0.025 em.
  Page title 33 sp, card title 17 sp, big money 36 sp, sheet title 22 sp, button 16 sp / 900.
- Eyebrow: 13 sp, uppercase, letter-spacing 0.1 em, muted.
- Meta: 12.5–13 sp, muted/regular.
- Do not use `FontFamily.Serif` or `FontFamily.Cursive` anywhere.

## Components

**PaperBackground** — cream fill + dot grid: ink at 7.5 % alpha, radius 1.2 dp, pitch 22 dp.
Draw with `Canvas`/`drawBehind`; 600–700 dots per screen is fine, do not cache bitmaps.

**PaperCard** — `background(paper)`, `border(2.dp, ink)`, `RoundedCornerShape(3.dp)`,
shadow = a sibling `Box` filled with ink offset by `(10.dp, 10.dp)` drawn *behind* the card
(not `Modifier.shadow`, which is soft). Tilt via `graphicsLayer(rotationZ = tilt)`; alternate +0.8 on
even indices; **tilt off when `fontScale > 1.2`** (accessibility beats decoration).

**PaperButton** — min 48 dp, 2 dp ink border, radius 3 dp, hard shadow 5 dp.
Primary: `terra-ink` fill, paper text. Ghost: paper fill, ink text. Danger: `danger` fill, paper text.
Press: whole slab translates by `(2.dp, 2.dp)` and the shadow collapses to 3 dp; 90 ms,
`FastOutSlowInEasing`. Disabled: sand fill, dim border, muted text, **no shadow** (survives contrast).

**IconSticker** — 44×44 dp, paper, 2 dp ink, radius 3 dp, hard shadow 3 dp.

**PaperInput** — 50 dp min height, 2 dp ink border, 3 dp radius, cream fill,
inset shadow via inner `Box` with `ink.copy(alpha = .08f)` offset 3 dp (Compose has no inset shadow:
draw a 3 dp offset ink slab clipped inside the rounded rect). Focus: 3 dp terra ring outside the border.

**Pill** — sand fill, 2 dp ink, radius 2 dp, 800/13 sp; `accent` variant = terra-ink fill + paper text.

**PaperChip** — 44 dp min height, 2 dp ink, radius 2 dp, paper fill, 3 dp shadow;
selected = sage-dark fill, paper text, 2 dp shadow.

**Segmented** — sand tray with 2 dp ink border + 4 dp shadow; each option 44 dp; selected = ink fill,
paper text.

**EmptyState** — 34 sp emoji, display 17 sp title, one muted line, ghost button.

**Bottom tabs** — cream bar, `border-top: 2 dp ink`, a 7 dp sand slab above it; each tab is a 52 dp
paper card with 2 dp ink border and 3 dp bottom shadow; active = sage-dark fill, paper text,
translateY −3 dp, 6 dp shadow. Reserve `96 dp + navigationBars` at the bottom of scroll content.

**Sheet** — bottom sheet, paper, 2 dp ink border top + sides, 6 dp top radius; scrim flat
`ink.copy(alpha = .45f)` (no blur). Handle 44×4 dp ink.

## Motion contract

Tokens: press 90 ms, quick 120 ms, base 180 ms, sheet 340 ms, toast 180 ms in / 2600 ms hold.
Easings: press `cubic-bezier(.2,.8,.2,1)`, enter `(.22,1,.36,1)`, exit `(.3,0,1,1)`.
Transitions animate **only** `translation/scale/alpha` — never size, color or elevation per frame.

1. Screen enter: alpha 0→1 + 8 dp rise, 180 ms, stagger 18 ms over max 6 children.
2. Card press: 90 ms translate (2,2) + shadow 10→8 dp.
3. Sheet: 340 ms slide + scrim fade, parallel.
4. Number change on the hero: 180 ms cross-fade + 4 dp rise (never count-up animation).
5. `Settings > Reduce motion` switch and the system `prefers-reduced-motion` equivalent
   (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`) turn every animation to a hard cut.

Do not animate list rebuilds: key enter animations to a per-navigation marker, not to recomposition.

## Copy rules (PL)

Hero = **„Do wypłaty w listopadzie”** with `≈` and the word „szacunkowo” welded to the value;
brutto/netto on one secondary line below. Month breakdown order mirrors the payslip:
total → hours → Składniki → Potrącenia → brutto / netto / do wypłaty → days.
Polish plurals: 1 godzina / 2–4 godziny / 5+ godzin; 1 dzień / 2–4 dni / 5+ dni.
Money: `pl-PL`, always two decimals and a non-breaking space thousands separator: `5 564,43 zł`.
Dates: `dd.MM.yyyy`, week starts Monday, 24-hour clock.
Never show English UI words (no "OK", "Save", "Settings"): Zapisz, Ustawienia, Dodaj zmianę.

## What not to do

- No Material purple, no dynamic color, no elevation shadows, no 28 dp rounded corners.
- No blur/glass, no gradients, no dark theme in v1 (the paper language is light).
- No tilt on text fields, sheets, tab bar or anything the user types into.
- Do not copy cooker's business logic, demo mode, or mock data.
