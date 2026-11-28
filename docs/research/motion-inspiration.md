# Button motion research — „Dodaj zmianę" (paper/sticker)

Scouted 2026-11-29 from uiverse.io (`/buttons`, `/ui/button-hover-effects`, `/tags/click`,
`/tags/brutalist`, `/tags/click effect`, plus 6 element pages) and freefrontend.com
(`/css-buttons/`, `/css-button-hover-effects/`, plus 6 `/code/…/` pages with full source).
Every pattern below cites a page that was actually opened; adapted values are marked.

**Scope:** accent motion for the existing primary `PaperButton` (terra-ink slab, paper label,
5 dp hard ink shadow). Not a new component — an added press gesture.

---

## Hard rules (apply to every pattern, verified per pattern below)

| Rule | How it is met |
|---|---|
| Works offline | No network, no `<img>`, no inline SVG files. Pseudo-elements + system font only. |
| No external assets/fonts | `font: 900 16px system-ui` — the app's existing 900-weight sans. |
| 44 dp+ target | Slab stays 48 dp min. **Hit area lives on the wrapper, not the animating slab** — see Implementation notes. |
| No per-frame box-shadow/width/height | The hard shadow is a *sibling slab* that never changes. Press translates the top slab over it; the gap closes geometrically. Zero shadow interpolation. |
| Reduced motion = hard cut | One shared rule at the end; no per-pattern handling needed. |
| Label contrast kept | Fill and label colour never change on press: `#FFFAF0` on `#A9502C` = **5.21:1** at every frame. Sources that darken the fill on `:active` are deliberately not copied. |

Two structural notes that make the whole set legal:

1. **Static shadow slab.** `box-shadow` is not animated anywhere. The ink slab sits at `(5,5)`;
   the paper slab translates to `(3,3)` and the visible gap shrinks 5 → 2 dp. Same read as the
   sources' `box-shadow: 5px → 2px`, with zero paint cost.
2. **One clock.** Press 90 ms `cubic-bezier(.2,.8,.2,1)`, release/settle 180 ms
   `cubic-bezier(.34,1.56,.64,1)` (the overshoot curve the sticker sources use). Everything below
   runs on that clock, so the layers compose into one gesture instead of five.

---

## Patterns

### P1 — Press into the shadow, spring back
**Source:** https://freefrontend.com/code/2026-11-18-hand-drawn-doodle-button-with-swinging-svg-icons/
(verbatim: `box-shadow: 6px 8px 0 #1e1e24`, `:active { transform: translate(4px,6px); box-shadow: 2px 2px 0 }`,
`cubic-bezier(.34,1.56,.64,1)`)
**On tap:** the slab drops 3 dp into its own shadow and springs back with a 1.5 % overshoot.
**Technique:** `translate` + `scale` transition, overshoot bezier. No keyframes.
**Why paper:** a cut sticker lying on paper has exactly one degree of freedom — down. Nothing else
in the design system moves in Z, so this never looks like Material elevation.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ · contrast 5.21:1 ✔

```css
.add-wrap { position: relative; display: inline-block; padding: 0 5px 5px 0; }
.add-wrap::before {            /* the shadow: a slab, never a box-shadow */
  content: ""; position: absolute; inset: 0; translate: 5px 5px;
  background: #22252A; border-radius: 3px;
}
.add {
  position: relative; min-height: 48px; padding: 0 22px;
  background: #A9502C; color: #FFFAF0;
  border: 2px solid #22252A; border-radius: 3px;
  font: 900 16px/1 system-ui, sans-serif;
  translate: 0 0; scale: 1;
  transition: translate 180ms cubic-bezier(.34,1.56,.64,1),
              scale     180ms cubic-bezier(.34,1.56,.64,1);
}
.add:active {                   /* 90 ms in on the press curve */
  translate: 3px 3px; scale: .985;
  transition-duration: 90ms;
  transition-timing-function: cubic-bezier(.2,.8,.2,1);
}
```
`Compose:` shadow `Box(Modifier.offset(5.dp,5.dp))` behind; `graphicsLayer { translationX/Y, scaleX/Y }`
on the slab.

---

### P2 — Counter-tilt slap
**Source:** same page (verbatim: hover `rotate(-1deg)`, `:active … rotate(1deg)` — the tilt flips sign on press).
**On tap:** the sticker rotates 1.2° the other way while it drops.
**Technique:** `rotate` in the same transition block as `translate`; no separate animation.
**Why paper:** the design already tilts cards −1.2°/+0.8°. A button that rotates *into* the card
angle on press reads as the sticker being smoothed flat by a thumb — the cheapest possible "alive"
that adds no new visual vocabulary.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ · contrast unaffected ✔

```css
.add { rotate: 0deg; transition: translate 90ms cubic-bezier(.2,.8,.2,1),
                               rotate    90ms cubic-bezier(.2,.8,.2,1),
                               scale     90ms cubic-bezier(.2,.8,.2,1); }
.add:active { translate: 3px 3px; rotate: -1.2deg; scale: .985; }
```
Keep the magnitude ≤1.5° and the duration ≤90 ms, or it reads as a wobble (P8's failure mode).
`Compose:` `rotationZ = -1.2f` in the same `graphicsLayer`, driven by `animateFloatAsState`.

---

### P3 — Double-print inset rule
**Source:** same page (verbatim: `::before { inset: 4px; border: 2px dashed rgba(30,30,36,.35);
border-radius: inherit }` — described there as the "notebook sticker" line).
**On tap:** the thin inner ink rule shifts 1 dp toward the bottom-right border, tightening the print.
**Technique:** static 1 dp rule at `inset: 4px`; on press only `translate: 1px 1px`.
(Adapted from dashed 2 px to solid 1 px ink @ 30 % — dashed at 48 dp height looks like a form field,
and 30 % keeps it under the 2 dp border without competing.)
**Why paper:** printed stickers are printed twice — a hairline inside the cut edge is the tell of
real sticker stock, and it costs one extra rect.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only (never `inset`) ✔ · reduced-motion ✔ ·
inner rule at 30 % ink is decorative, label untouched ✔

```css
.add::before {
  content: ""; position: absolute; inset: 4px; border-radius: 1px;
  border: 1px solid rgb(34 37 42 / .30);
  translate: 0 0; transition: translate 90ms cubic-bezier(.2,.8,.2,1);
}
.add:active::before { translate: 1px 1px; }
```
`Compose:` draw with `drawBehind` two `drawRoundRect` calls (stroke 1.dp) — cheaper than a nested layout.

---

### P4 — Glyph slip (label stays, icon swaps)
**Source:** https://freefrontend.com/code/2026-11-19-css-arrow-swap-button-with-expanding-circle-hover/
(verbatim: `.arr-1 { right: 16px }` → `right: -25%`, `.arr-2 { left: -25% }` → `left: 16px`,
`.text { translateX(-12px) }` → `translateX(12px)`).
Second confirmation of the swap idea: https://uiverse.io/cssbuttons-io/stupid-impala-51 — markup is
`<span class="text">Delete</span><span class="icon"><svg/></span>`, label and icon trade places.
**On tap:** the `+` slides down 8 dp and fades while a second `+` (rotated to `×`-ward 45°) slides in
from above; the word „Dodaj zmianę" does not move.
**Technique:** two absolutely-stacked glyphs, opposite `translate` + `opacity`. Overlap is only 120 ms.
The source animates `left`/`right` (layout) — re-implemented as `translate` only.
**Why paper:** it's a stamped mark replaced by a second stamped mark; no colour change, no wipe.
**Constraints:** offline ✔ · no assets (glyph is text, not SVG) ✔ · 48 dp ✔ · transform+opacity ✔ ·
reduced-motion ✔ · label untouched ✔

```css
.glyph { position: relative; width: 16px; height: 16px; display: inline-block; }
.glyph span {
  position: absolute; inset: 0; line-height: 16px; text-align: center;
  transition: translate 120ms cubic-bezier(.2,.8,.2,1), opacity 120ms linear;
}
.glyph .b { translate: 0 -8px; opacity: 0; }
.add:active .glyph .a { translate: 0 8px; opacity: 0; }
.add:active .glyph .b { translate: 0 0;    opacity: 1; }
```
`Compose:` `AnimatedContent` is overkill — two `Text`s in a `Box` with `animateFloatAsState`.

---

### P5 — Ink-gives squash
**Source:** https://freefrontend.com/code/2026-11-18-comic-pop-art-doodle-button-in-css/
(verbatim `:active { transform: scale(0.92) translateY(6px) }`) and
`/css-buttons/` "Gummy Squish Buttons with Border-Radius Morph" (`@keyframes gummy-btn-press` →
`scale(0.85)`).
**On tap:** 1.5 % scale-down on the press, 1.5 % overshoot on the way back.
**Technique:** `scale` only. The sources also morph `border-radius` — **not copied**: radius is paint,
and a 3 dp radius has nowhere to morph to.
**Why paper:** paper has no bounce, but ink pressed into stock does compress; at 1.5 % it is felt, not seen.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ · no radius change ✔

```css
.add { scale: 1; transition: scale 180ms cubic-bezier(.34,1.56,.64,1); }
.add:active { scale: .985; transition: scale 90ms cubic-bezier(.2,.8,.2,1); }
```
Cap at 3 %. The source's `scale(0.85)` on a 48 dp slab would look like a broken hit target.
`Compose:` same `animateFloatAsState` pair as P1 — one spring, two targets.

---

### P6 — Stamp ring
**Source:** https://freefrontend.com/css-buttons/ "Collapsing Button with Staggered Color Ripples"
(verbatim: `.color { width:0; height:0; transform: translate(-50%,-50%); transition: .8s }`,
`.expanded { width: 200%; padding-bottom: 200% }`).
**On tap:** a 1.5 dp ink ring grows from the touch point (scale .6 → 1.4) while fading out, 260 ms.
**Technique:** `scale` + `opacity` only. The source animates `width/height` — that is the part that
must not be copied; scaling a fixed 48 dp ring looks identical and costs nothing.
**Why paper:** a rubber-stamp impression spreading on paper — the ring is ink, not light, so it fits
better here than a Material ripple does.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · scale+opacity ✔ (source's width/height rejected) ·
reduced-motion ✔ · ring is ink @ 35 %, under the label, contrast unaffected ✔
**Caveat:** needs a one-shot trigger (a class set on tap), because `:active` ends on lift.

```css
.ring {
  position: absolute; left: var(--x); top: var(--y); width: 48px; height: 48px;
  margin: -24px 0 0 -24px; border-radius: 50%;
  border: 1.5px solid rgb(34 37 42 / .35);
  scale: .6; opacity: 0; pointer-events: none;
}
.add.is-tapped .ring { animation: stamp 260ms cubic-bezier(.22,1,.36,1) forwards; }
@keyframes stamp {
  from { scale: .6; opacity: .9; }
  to   { scale: 1.4; opacity: 0; }
}
```
`Compose:` `Animatable` on scale/alpha, one `LaunchedEffect` per tap. Do **not** use
`rememberRipple()` — it is Material's colour, not ink.

---

### P7 — Mis-registered second impression
**Source:** https://freefrontend.com/code/2026-11-18-comic-pop-art-doodle-button-in-css/
(verbatim triple hard shadow: `box-shadow: 4px 4px 0 #ff007f, 8px 8px 0 #00d4ff, 12px 12px 0 #111`).
**On tap:** a second ink slab, offset `(-2,-2)` and normally hidden behind the button, slides to `(0,0)`
so the press looks like a double-struck print falling into register.
**Technique:** two static slabs + `translate` on the rear one. No new colours — both are `ink`.
**Why paper:** exactly the visual grammar of the system (the source's colourful triple stack is not
usable here, only the *mechanism* is).
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ ·
no new colours (ink only, so the source's pink/cyan stack is dropped) ✔
**Risk:** two ink slabs can read as a 7 dp shadow at glance, i.e. just "heavier". Test before shipping.

```css
.add-wrap::after {                     /* rear impression */
  content: ""; position: absolute; inset: 0; background: #22252A;
  border-radius: 3px; translate: -2px -2px;
  transition: translate 90ms cubic-bezier(.2,.8,.2,1);
}
.add-wrap:active::after { translate: 0 0; }
```
`Compose:` three stacked `Box`es, rear one in the same `graphicsLayer` animation.

---

### P8 — Per-glyph settle
**Source:** https://freefrontend.com/code/2026-11-18-comic-pop-art-doodle-button-in-css/
(verbatim: `<span data-label="S" style="--i: 3">L</span>` and the page's own note "staggered letter
bounce via inline `--i` delays").
**On tap:** each letter of the label dips 1 dp, 8 ms after the one before.
**Technique:** per-glyph `translate` with `transition-delay: calc(var(--i) * 8ms)`.
**Why paper:** it reads as a line of type being pressed into paper — but only at 1 dp; anything more
becomes a cartoon logo.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ · label contrast ✔
**Why it is not top 5:** 11 glyphs × 8 ms = 88 ms tail, on a button tapped once a day it reads as a
party trick the second time. Keep it in the drawer for the empty state or onboarding only.

```css
.add span { display: inline-block; translate: 0 0;
  transition: translate 90ms cubic-bezier(.2,.8,.2,1);
  transition-delay: calc(var(--i) * 8ms); }
.add:active span { translate: 0 1px; }
@media (prefers-reduced-motion: reduce) { .add span { transition-delay: 0ms; } }
```
`Compose:` `Row` of `Text` per glyph is a layout smell for 11 glyphs — only worth it if used.

---

### P9 — Drawn border (four rules)
**Source:** https://freefrontend.com/css-buttons/ "Animated Border Drawing Button"
(verbatim: `.line.bottom { transform: rotate(5deg) scaleX(0) }` → `@keyframes draw-bottom { 100% { transform: rotate(0) scaleX(1) } }`,
staggered `animation-delay` × 0.8/1.4/2/2.4, plus four `dots` translating in from centre).
**On tap:** four 2 dp ink rules scale out from the edges and the corners close.
**Technique:** `scaleX`/`scaleY` on four pseudo-elements with staggered delays — legal, but the
sequence runs ~850 ms, 9× the press clock.
**Why paper:** a border being redrawn is a print-registration idea, so it *fits* conceptually; it just
does not fit the 90/180 ms contract or a once-a-day tap.
**Constraints:** offline ✔ · no assets ✔ · 48 dp ✔ · transform only ✔ · reduced-motion ✔ · contrast ✔
**Why it is not top 5:** too slow to finish before the sheet opens; the user never sees it complete.

```css
.rule { position: absolute; background: #22252A; scale: 0 1; transform-origin: left center; }
.rule.top    { inset: 0 0 auto 0; height: 2px; }
.rule.bottom { inset: auto 0 0 0; height: 2px; transform-origin: right center; }
.add:active .rule { animation: draw 180ms cubic-bezier(.22,1,.36,1) forwards; }
.add:active .rule.bottom { animation-delay: 40ms; }
@keyframes draw { to { scale: 1 1; } }
```
`Compose:` four `Box`es with `scaleX`; only if you accept a 220 ms total.

---

## Rejected (and why)

| Pattern | Source opened | Rejected because |
|---|---|---|
| Keycap actuation (`top: 4px`→`12px`, `transition: bottom 140ms linear`) | freefrontend `/css-buttons/` "Mechanical Keycap Actuation Toolbar" | Animates layout (`top`/`bottom`) — reflow every frame, forbidden. |
| Circle-expand fill (`.circle` `20px` → `220px`, radius `100px`→`12px`) | freefrontend `/code/2026-11-19-css-arrow-swap-…/` | Animates `width`/`height`/`border-radius` — the exact properties the contract bans. |
| Gloss / shine sweep, gradient cycle | freefrontend "Hand-Drawn Doodle Button" (`background-size: 300%`, `doodle-wind`), "Split-Screen Soft vs Sharp" (specular bar), "Isometric 3D SignUp" (highlight beam) | Gradients are banned by design.md; a moving highlight also implies a light source the paper language does not have. |
| 3D tilt / isometric / `preserve-3d` / `skewX` | freefrontend "# 3D Isometric Neon", "Skewed Neobrutalist Unfolding Arrow" | 3D and skew are explicitly out; also breaks the fixed 2 dp top border read. |
| Blur / glass / glow | freefrontend "Glowing Neon Glassmorphism" (`backdrop-filter: blur(15px)`), "Dual Theme Neumorphic Blurred Halo" (`filter: blur(7px)`) | No blur, no glass, no WebGL — and blur is expensive on low-end Android. |
| Neumorphic inset shadows | uiverse `/buttons` neumorphism filter, freefrontend "Neumorphic Command Button" | Soft double shadows contradict hard 2 dp border + flat ink shadow. |
| Infinite wobble / rage shake / jiggle | freefrontend `/code/css-button-hover-mp4/` (verbatim `@keyframes rotate` ±3°, `@keyframes storm` ±4 px, 0.7 s, infinite) | A button that keeps shaking after a tap reads as an error state; also 7× the motion budget. |
| Hover-only lifts (`translateY(-4px)` + shadow grow) | freefrontend "Hand-Drawn Doodle Button" hover block | There is no hover on Android. On touch this either never fires or fires as a stuck state. |
| `clip-path` wipes / masked borders | uiverse `radio … clip-path: polygon(...)`, freefrontend "Glow Button with Masked Corner Brackets" | `clip-path` is a paint property — no compositor-only path. Any wipe must be a `translate` inside a clipped parent instead. |

---

## Ranked top 5 — "alive but not gimmicky"

Scored for a non-technical Polish user tapping this once or twice a day: does it reward the tap,
can it be understood without words, and does it still feel right on the 40th tap.

| # | Pattern | Why it wins |
|---|---|---|
| 1 | **P1 Press into shadow + spring** | It is the only motion the object physically permits, and the overshoot on release is what makes it feel alive rather than merely animated. |
| 2 | **P2 Counter-tilt slap** | Rotating 1.2° into the press collapses the gap between "button" and "sticker" without adding a single new colour or element. |
| 3 | **P5 Ink-gives squash** | A 1.5 % scale is felt and not seen — it fills the tactile gap P1 leaves on a fast tap. |
| 4 | **P4 Glyph slip** | Gives the tap a small semantic payoff (the `+` is replaced by a stamped mark) while the word „Dodaj zmianę" stays rock-steady for readability. |
| 5 | **P3 Double-print inset rule** | The hairline inner rule is the cheapest "real sticker stock" cue and it moves 1 dp — pure craft, zero attention cost. |

**Ship one gesture, not five.** P1 + P2 + P5 are the *same* 90 ms press and the *same* 180 ms release;
implement them as one `graphicsLayer` with three animated values and the button reads as a single
physical event. Add P4 only if the `+` is already in the layout (it is, in the current button).
P3 is a static draw plus a 1 dp translate — keep it permanently, it is not motion, it is stock.
P6–P9 stay in the drawer.

**Verdict (≈200 words).** The thing that separates these sources is that the good ones animate a
*direction*, not a *decoration*: the sticker sources move the slab toward its shadow and rotate a
degree, the bad ones draw borders, sweep gradients and shake. For „Dodaj zmianę" the whole win is
one composite press — 3 dp down, −1.2°, 1.5 % squash, 90 ms in, 180 ms spring back — over a shadow
slab that never moves. That is 3 animated floats in one `graphicsLayer`, no keyframes, no new
colours, and it survives `ANIMATOR_DURATION_SCALE == 0` by cutting to the pressed state with no
interpolator. Everything imaginative in the sources (circle fills, border drawing, glyph stagger)
costs 300–850 ms, which is longer than the sheet animation that follows the tap, so the user would
never see it finish. Rank 4 is the only optional layer worth the code: the `+` swapping for a
stamped mark gives the tap a meaning, and the label never moves. Rank 5 is not motion at all — it is
a 1 dp inner rule that makes the button look like sticker stock, and it is the cheapest credibility
in the whole set. Stop at rank 3 for v1.

---

## Implementation notes (Compose)

- **Hit target:** put `Modifier.clickable` on the *wrapper*, not the animating slab. In Compose
  `offset`/`graphicsLayer` translation moves pointer input with the visual, so a 3 dp press at the
  bottom edge of a finger-sized tap can drop the last event. Wrapper = fixed 48 dp + 5 dp shadow
  reserve; `semantics { role = Role.Button }` and the label live there.
- **Shadow is never clipped:** reserve `5.dp` right/bottom in the wrapper, or the shadow slab gets
  cut at `clipToBounds` boundaries (bottom bar, sheet).
- **Reduced motion:** one helper — if `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` or the in-app
  switch is off, snap `translation/rotation/scale` to the target with `snap()`. No per-pattern branches.
- **Do not animate the fill.** Several sources darken `background` on `:active`; that would drop the
  label below 5.21:1 mid-press for no gain.
- **Tilt is allowed here:** design.md forbids tilt on inputs, sheets and the tab bar, not on a primary
  CTA. Cap at 1.5° and skip it when `fontScale > 1.2`, same rule as `PaperCard`.

---

## Shared reduced-motion + fallback

```css
@media (prefers-reduced-motion: reduce) {
  .add, .add::before, .add::after, .add-wrap::before, .add-wrap::after {
    transition: none !important; animation: none !important;
  }
  .add:active { translate: 3px 3px; }   /* hard cut to the pressed state, no easing */
}
```
