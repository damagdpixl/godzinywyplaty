# Council verdict — GodzinyWyplaty (2026-11-28)

Inputs: `architect.md`, `skeptic.md`, `pragmatist.md`, `critic.md` in this folder.

## Adjudication

**Accepted — Architect.**
- One Rust crate (`wyplata_core`, cdylib + rlib), one stateless JNI surface, rules as JSON string,
  shifts as flat `LongArray`, result as fixed `LongArray`; money as i64 in 10^-4 PLN.
- Kotlin splits shifts at local midnight (`java.time`) and passes day flags — Rust never sees dates,
  clocks, timezones or f64.
- Room is the only schema owner and writer; the core owns nothing durable, so `cargo test` runs the
  payslip fixture without Android.
- Build: per-target NDK linker in `.cargo/config.toml` (already scaffolded, plus
  `-Wl,-z,max-page-size=16384` for 16 KB-page devices — the Skeptic's catch is real and already applied).

**Rejected — Skeptic's arithmetic.** The payslip closes exactly:
`5564.43 − 762.89 (ZUS) − 432.14 (zdrowotna) = 4369.40`, `+25.00` clothing = **4394.40 netto**,
`−106.73` MultiSport = **4287.67 do wypłaty**. The 131.73 gap does not exist; the Skeptic dropped
the 25.00 (inside netto, outside brutto) and mis-ordered MultiSport.
Also rejected: "implies a 100.57 zł minimum wage" — night allowance is 262.15 / 48 h = 5.4615 zł,
i.e. 20% of 27.3073 zł (minimum rate derived as monthly/176 h), not of 31.50.

**Accepted — Skeptic's engineering risks.** R8 must keep the JNI method names (`-keepclasseswithmembernames`),
Compose + Glance + ML Kit have never built on this host (expect a 300–500 MB first download), OCR cannot
be trusted to the grosz, exact-time alarms are restricted on the Pixel. Cut order stands: OCR, widget,
UA/RU, calendar grid, then reminder.

**Accepted — Pragmatist.** v1 = a calculator with a memory: log shift → month `≈ do wypłaty` → history →
manual payslip audit → future shifts → settings → evening reminder. Honest `≈` + "szacunkowo", CSV export.
Payslip, not the tax model, is the source of truth.

**Accepted — Critic.** Hero number is **"Do wypłaty w listopadzie"**, brutto/netto demoted to one line;
3 taps (FAB → preset chip 6–14 / 4–12 / 14–22 / 10–18 → Zapisz); month mirrors the slip's order;
Polish vocabulary everywhere; fix icon/theme/status bar and the app name before shipping.

## Open
- Visual design comes from the owner's builder-session handoff (cooker `web/DESIGN.md` is stale, ignored).
- The real payslip and any personal data stay out of the public MIT repo; fixture is anonymised.
- Toolchain: build the core with `cargo +stable-x86_64-pc-windows-gnu` (the standalone Rust in
  `Program Files` has no android std); JDK17 at `.../Android/jdk17`, Gradle 8.7 at `D:/tools/gradle-8.7`.
