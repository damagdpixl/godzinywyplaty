# Architect — GodzinyWyplaty

**Position.** One Rust crate with one stateless function, one Kotlin bridge object, Room as the only
durable store. The payslip fixture is the specification: I reproduced it to the grosz in fixed point
(§4.3), which fixes the unit, the rounding points and the three line kinds — and it disproves
"night = 20% of 27.31" (that value is 3 grosze off; the real input is 27.3073).

Scope is deliberately smaller than the brief in four places, each named where it appears: no
`cargo-ndk`, no JSON on the hot path, no per-day money, no configurable ZUS rates.

---

## 1. Module and package boundaries

```
D:/Ai/projects/godzinywyplaty/
  settings.gradle.kts            # include(":app")   — Rust is not a Gradle module
  build.gradle.kts
  gradle/libs.versions.toml
  gradle.properties              # cargoPath, keystore props pointer
  core/                          # Rust crate, built by Gradle, not a Gradle module
    Cargo.toml                   # name = "wyplata_core", crate-type = ["cdylib","rlib"]
    .cargo/config.toml           # per-target NDK linker (proven on niagara_re)
    src/lib.rs                   # pub mod money, rules, calc; mod jni
    src/money.rs                 # Money(i64) in 10^-4 PLN
    src/rules.rs                 # serde Rules
    src/calc.rs                  # compute_month — pure, no I/O, no clock
    src/jni.rs                   # extern "system" fn Java_pl_..._NativeBridge_*
    tests/fixture_2026_10.rs     # THE acceptance test
  app/src/main/java/pl/godzinywyplaty/
    MainActivity.kt
    core/NativeBridge.kt         # object: loadLibrary + 2 external funs + ResultLayout
    core/MonthResult.kt          # LongArray -> data class, one place that knows indices
    data/db/{AppDatabase,ShiftEntity,RuleRow,BonusEntity,HolidayEntity}.kt
    data/{ShiftRepository,MonthRepository}.kt
    domain/CalculateMonth.kt     # the ONLY caller of NativeBridge
    ui/{day,month,calendar,settings,payslip,theme}/...
    widget/{MonthWidget,MonthWidgetReceiver,WidgetRefresh}.kt
    ocr/{PayslipOcr,PayslipDraft}.kt
  app/src/main/res/values{,-en,-uk,-ru}/strings.xml
  app/src/main/jniLibs/arm64-v8a/libwyplata_core.so   # build output, gitignored
  keystore/                      # gitignored
  docs/
```

Rules of the boundary, enforced by review:

| Layer | Owns | Must not |
|---|---|---|
| Rust `calc` | money arithmetic, night/overtime/sunday/saturday, ZUS/health/PIT/PPK | dates, weekdays, holidays, text, DB, clock, `f64` |
| Kotlin `domain` | calendar (`java.time`), segment splitting, rounding-free pass-through | its own payroll arithmetic |
| Room | shifts, rules blob, bonuses, holidays | derived money columns |

Only one module: `:app`. `:core` as a Gradle Android library buys nothing at this size and costs a
second manifest, a second namespace and an ABI surface. Extract it only if the widget must ship
separately.

### 1.1 Rust API surface

```rust
// src/lib.rs
pub mod calc;  pub mod money;  pub mod rules;
pub const LAYOUT_VERSION: i64 = 1;

// src/money.rs — 1 unit = 10^-4 PLN (0.01 grosz). i64 range: 9.2e14 PLN.
#[derive(Copy, Clone, PartialEq, Eq, PartialOrd, Ord, Debug, Default)]
pub struct Money(pub i64);
impl Money {
    pub const ZERO: Money = Money(0);
    pub fn from_grosze(g: i64) -> Self;         // 4394.40 zł -> 4_394_400
    pub fn grosze(self) -> i64;                 // rounds half-up, .0 exact
    pub fn pct(self, bp: u32) -> Self;          // self * bp / 10_000, i128 intermediate
    pub fn mul_min(self, minutes: u32) -> Self; // self * minutes / 60
}

// src/rules.rs — every field #[serde(default)]; additive schema, no version gates
#[derive(Clone, Debug, serde::Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Rules {
    pub base_rate: Money,              // per hour, 3150.00 -> 31_500_000
    pub min_hourly_rate: Money,        // 27.3073 -> 273_073   (4 decimals, user-visible)
    pub night_percent_bp: u32,         // 2000
    pub night_start_min: u16,          // 1320 = 22:00
    pub night_end_min: u16,            //  360 = 06:00
    pub overtime_threshold_min: u16,   //  480
    pub overtime_tier1_min: u16,       //  120
    pub overtime_tier1_bp: u32,        // 5000
    pub overtime_tier2_bp: u32,        // 10000
    pub sunday_bp: u32,                // 10000
    pub holiday_bp: u32,               // 10000
    pub saturday_flat: Money,          // 250.00 -> 2_500_000
    pub break_min: u16,  pub break_paid: bool,
    pub ppk_bp: u32,                   // 200
    pub under_26: bool,
    pub costs_monthly: Money,          // 250.00
    pub extras: Vec<Extra>,            // DWS, bonuses, clothing, meals, MultiSport
}
#[derive(Clone, Debug, serde::Deserialize, Default)]
pub struct Extra { pub label: String, pub amount: Money, pub kind: ExtraKind }
#[derive(Clone, Copy, Debug, serde::Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ExtraKind { #[default] Wage, NonWagePaid, NonWageSeparate, Deduction }
// Wage            -> in brutto and in ZUS/health/PIT base
// NonWagePaid     -> added to netto, NOT in brutto  (clothing 25.00)
// NonWageSeparate -> never reaches netto            (meals 182.07)
// Deduction       -> subtracted after tax           (MultiSport 106.73, PPK handled separately)

// src/calc.rs
pub struct Segment { pub day_key: i32, pub start_min: u16, pub end_min: u16, pub flags: u8 }
pub const F_SUNDAY: u8 = 1; pub const F_HOLIDAY: u8 = 2; pub const F_SATURDAY: u8 = 4;

pub fn compute_month(rules: &Rules, segs: &[Segment]) -> MonthResult;
pub struct MonthResult { /* 26 named fields, all i64/ i32 minutes */ }
impl MonthResult { pub fn to_array(self) -> [i64; 26]; }
```

`compute_month` is total: no `unwrap`, no indexing, no panic path, no allocation after the input
slice. `day_key` is `yyyyMMdd` used **only as a grouping key** — Rust does no date math, so no
`chrono`, no timezone, no DST.

### 1.2 JNI contract

Raw types only. Nothing is allocated per segment; nothing is serialised per frame.

```kotlin
// app/src/main/java/pl/godzinywyplaty/core/NativeBridge.kt
package pl.godzinywyplaty.core

object NativeBridge {
    init { System.loadLibrary("wyplata_core") }
    external fun nativeVersion(): Int                          // -> LAYOUT_VERSION
    external fun nativeComputeMonth(rulesJson: String, segs: LongArray): LongArray
}
```

```rust
// src/jni.rs
#[no_mangle]
pub extern "system" fn Java_pl_godzinywyplaty_core_NativeBridge_nativeComputeMonth<'l>(
    mut env: jni::JNIEnv<'l>, _c: jni::objects::JClass<'l>,
    rules_json: jni::objects::JString<'l>, segs: jni::objects::JLongArray<'l>,
) -> jni::sys::jlongArray {
    match run(&mut env, rules_json, segs) {
        Ok(a) => a.into_raw(),
        Err(e) => { let _ = env.throw_new("java/lang/IllegalArgumentException", e.to_string());
                    std::ptr::null_mut() }
    }
}
```

| Direction | Type | Size | Frequency |
|---|---|---|---|
| rules in | `String` (JSON, ~600 B, serde) | 1 alloc | per compute (user action) |
| shifts in | `LongArray`, 4 × i64 per segment: `dayKey, startMin, endMin, flags` | 1 alloc | per compute |
| result out | `LongArray`, fixed 26 × i64 | 1 alloc | per compute |

Why not the alternatives:

- **Object marshalling** (call `getfield` 26 times): ~80 lines of `jni` boilerplate per struct, and
  every new field is a silent `NoSuchMethodError` at runtime. Rejected.
- **JSON for results**: needs `kotlinx.serialization` on the hot path and a second schema to version.
  The array + one `ResultLayout` object + `MonthResult.from(array)` is less code and fails loudly
  (length assert) instead of silently dropping a field.
- **JSON for segments**: 30 segments × ~60 B per keystroke in a live preview. `LongArray` costs
  nothing to encode — `longs[i*4] = date.toEpochDay()` style packing is a 6-line Kotlin loop.

Rules JSON and its Rust `struct` are the *same* artifact: Room stores the JSON text in one row, the
settings screen edits the Kotlin `data class`, the string goes verbatim to Rust. One schema, two
readers, `#[serde(default)]` makes it additive. No column-per-rule migration ever.

### 1.3 Result layout (both sides must agree)

```
0 version   1 brutto       2 zus_emerytalna  3 zus_rentowa    4 zus_chorobowa  5 zus_total
6 zdrowotna 7 pit          8 netto          9 do_wyplaty     10 worked_min     11 night_min
12 ot50_min 13 ot100_min  14 sunday_min    15 holiday_min    16 saturday_count 17 base
18 night_allow 19 ot_allow 20 sunday_allow 21 sat_flat       22 extras_wage    23 extras_paid
24 ppk      25 deductions
```
Money in grosze; minutes in minutes. Guard: `MonthResult.from` asserts `size == 26 &&
a[0] == BuildConfig.CORE_LAYOUT_VERSION`, else throws (loud, not silent).

---

## 2. Data ownership — Room in Kotlin, and Rust owns nothing

**Decision: Room (SQLite) in Kotlin. Rust is a pure function with no DB, no file, no clock.**

Justification, in order of weight:

1. **The widget and OCR both live on the Kotlin side.** A Glance widget refreshing at 00:00 needs a
   query without crossing JNI into a thread-unsafe `sqlite3*`; ML Kit callbacks are Kotlin. A Rust DB
   would need a second, parallel access path for the two features that must work when the UI is not
   running.
2. **One writer.** Two owners of the same file is the classic corruption story. Room owns writes,
   migrations, WAL, and `Flow` invalidation; the UI recomputes on invalidation.
3. **Reuse is zero.** One app, one platform, one profile. There is no second consumer that would
   justify SQL in Rust.
4. **Testability improves.** `cargo test` runs the payslip fixture on the host with no Android, no
   Gradle, no device — which is the only test that matters for precision.

Schema (Room 2.6.1, KSP):

```sql
shifts(id INTEGER PK, date TEXT NOT NULL, start_min INTEGER, end_min INTEGER,
       break_min INTEGER, note TEXT)                        -- date = "2026-10-05", local civil date
rules(id INTEGER PK CHECK(id=1), json TEXT NOT NULL)         -- the single Rules blob
bonuses(id INTEGER PK, month TEXT, label TEXT, amount_grosze INTEGER, kind TEXT)  -- projected into extras
holidays(date TEXT PK)                                       -- fixed + user-added
```
No `earnings`/`month_total` table. Derived money is recomputed (it is microseconds); a cache table is
an invalidation bug waiting for the 1st of the month. `planned` shifts are rows with `start_min`
set and a `planned` flag — same table, same path, so the calendar needs no second model.

---

## 3. Calendar ownership and segment splitting

Kotlin (`domain/CalculateMonth.kt`) is the only place that knows about days:

1. read shifts in `[first, last]` for the month,
2. for each shift, split at local midnight into 1–2 `Segment`s (`22:00–02:00` → two rows, the second
   with the **next** day's key so a Saturday-night shift correctly lands hours on Sunday),
3. flags per segment: `F_SUNDAY`, `F_HOLIDAY` (from `holidays`), `F_SATURDAY` — computed with
   `java.time.DayOfWeek` and the app locale-independent `LocalDate`,
4. subtract the unpaid break on the *first* segment only (config), never below 0,
5. pack and call `NativeBridge.nativeComputeMonth(rulesJson, longs)`.

Consequence: Rust never sees a weekday, so the Sunday/holiday rule cannot disagree with the phone's
calendar, and DST is handled once by `java.time`.

---

## 4. Calc engine

### 4.1 Shape

```
segments ──group by day_key──► DayAgg { worked_min, night_min, ot50_min, ot100_min }
                                        │
        base = rate.mul_min(worked) ────┤
        night_allow = night_rate.mul_min(night_min)
        ot_allow    = rate.pct(50|100).mul_min(ot_min)
        day_allow   = rate.pct(sunday|holiday).mul_min(flagged_min)
        sat_flat    = saturday_count * rules.saturday_flat
                                        ▼
                      extra_wage (DWS, quality, attendance)
                                        ▼
              brutto = Σ wage (line-rounded to grosz once, at the end of each line)
                                        ▼
   ZUS per line 9.76 / 1.5 / 2.45  ──each rounded to grosz──► zus_total
   health = (brutto − zus_total).pct(9%) rounded to grosz
   PIT    = base rounded DOWN to whole zł, 12%, minus relief; under_26 ⇒ 0
   netto  = brutto − zus_total − health − pit + extras_paid
   wyplata= netto − ppk(brutto×2%) − deductions
```

### 4.2 Rounding policy — three rules, written down once

1. **Unit**: `i64` in `10^-4 PLN`. Never `f64` in the crate (`#![deny(clippy::float_arithmetic)]`).
2. **Line-level, half-up (away from zero)**: every money line is rounded to a whole grosz exactly
   once, *after* all multiplication, *before* it feeds a base. ZUS lines are rounded **individually**
   and then summed — the fixture proves it (543.09 + 83.47 + 136.33 = 762.89; rounding the sum gives
   762.89 too, but 9.76% of the sum in one step gives 762.88 — do not do that).
3. **Bases**: health base uses the **rounded** ZUS total; PIT base is rounded down to whole złote
   (statutory). No re-rounding of an already-rounded value.

### 4.3 Fixture reproduced (this is the design's proof)

```
base      = 31.50 × 144         = 4536.0000
night/hr  = 27.3073 × 20%       =    5.46146 → 5.4615   (round to 10^-4 BEFORE × hours)
night     = 5.4615 × 48         = 262.1520  → 262.15    ← matches the payslip
wage sum  = 4536 + 250 + 163.64 + 163.64 + 126 + 262.15 + 63 = 5564.43  = brutto ✓
emeryt.   = 5564.43 × 9.76%     = 543.0884 → 543.09 ✓
rentowa   = 5564.43 × 1.5%      =  83.4665 →  83.47 ✓
chorob.   = 5564.43 × 2.45%     = 136.3285 → 136.33 ✓   (ZUS total 762.89)
health    = (5564.43 − 762.89) × 9% = 432.1386 → 432.14 ✓
pit       = 0 (under 26) ✓
netto     = 5564.43 − 762.89 − 432.14 − 0 = 4369.40  + 25.00 (NonWagePaid) = 4394.40 ✓
wyplata   = 4394.40 − 106.73 (Deduction) − 0 (ppk_bp=0) = 4287.67 ✓
```

Three facts fall out of this table and must be encoded, not "fixed later":

- **brutto ≠ sum of all lines.** 25.00 clothing and 182.07 meals are outside brutto; clothing is paid
  in the transfer, meals are not. Hence three `ExtraKind`s. A naive "sum everything" gives 5771.50.
- **The night rate needs 4 decimals.** `27.31 × 20% × 48 = 262.18` — 3 grosze wrong. The screen must
  accept `27.3073` (4 dp). `Money` in `10^-4 PLN` is what makes this expressible without `f64`.
- **PPK defaults to 2% but must be 0 for the fixture**, so the golden test sets `ppk_bp = 0`
  explicitly. Documented in the test, not in a comment.

`tests/fixture_2026_10.rs` asserts all eleven figures above with `assert_eq!` on `Money`, plus
`netto ≤ brutto`, `do_wyplaty ≤ netto`, and `zus_total == sum of the three lines`.

---

## 5. Screens and navigation (MVP)

Single `NavHost`, bottom bar on the first three, everything else pushed.

| Route | Screen | Content | Notes |
|---|---|---|---|
| `day` | Dziś | today's shift card, `+` → time pickers (start/end), break toggle, "started 4h earlier?" quick chips | land here always; one thumb |
| `month` | Miesiąc | month pager, brutto/netto/do wypłaty cards, component breakdown, per-day hours list | tap a day → `day` |
| `calendar` | Kalendarz | month grid: worked / planned / holiday / sunday; tap future day → plan a shift | same `shifts` table |
| `settings` | Ustawienia | rate, min hourly (4 dp), PPK %, break, Saturday/Sunday/holiday rules, holidays, language, export | JSON rules blob edited here |
| `payslip` | Zeskanuj pismo | camera / picker → OCR draft → confirm → diff vs computed month | modal, from `month` |

Five routes total. No onboarding wizard: first launch = `settings` prefilled with 31.50 and a single
"Zapisz" — the app is useless without a rate and a rate screen is where a user expects to type it.
No separate "add bonus" screen: bonuses are rows in `settings`. No history/archive screen: the month
pager is the history.

---

## 6. Build pipeline

`core/.cargo/config.toml` — proven pattern from `niagara_re/core`, no `cargo-ndk`:

```toml
[target.aarch64-linux-android]
ar      = "C:/Users/Admin/AppData/Local/Android/Sdk/ndk/26.3.11579264/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-ar.exe"
linker  = "C:/Users/Admin/AppData/Local/Android/Sdk/ndk/26.3.11579264/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
rustflags = ["-C", "link-arg=--target=aarch64-linux-android26"]
```

`Cargo.toml`:
```toml
[package] name = "wyplata_core" version = "1.0.0" edition = "2021"
[lib] name = "wyplata_core" crate-type = ["cdylib", "rlib"]   # rlib so `cargo test` runs
[dependencies] jni = "0.21"  serde = { version = "1", features = ["derive"] }
               serde_json = "1"
[profile.release] opt-level = "z" lto = true codegen-units = 1 panic = "abort" strip = true
```

`app/build.gradle.kts`:
```kotlin
val cargo = providers.gradleProperty("cargoPath").getOrElse("cargo")
val coreDir = rootProject.layout.projectDirectory.dir("core")
val jniDir  = layout.projectDirectory.dir("src/main/jniLibs")

val buildRust by tasks.registering(Exec::class) {
    workingDir = coreDir.asFile
    commandLine(cargo, "build", "--release", "--target", "aarch64-linux-android")
    inputs.dir(coreDir.dir("src")); inputs.file(coreDir.file("Cargo.toml"))
    outputs.file(jniDir.file("arm64-v8a/libwyplata_core.so"))
    doLast {   // copy after success, so a failed build never leaves a stale .so
        copy { from(coreDir.file("target/aarch64-linux-android/release/libwyplata_core.so"))
               into(jniDir.dir("arm64-v8a")) }
    }
}
tasks.named("mergeReleaseJniLibFolders") { dependsOn(buildRust) }
tasks.named("mergeDebugJniLibFolders")   { dependsOn(buildRust) }   // same .so, ABI filter decides

android {
    compileSdk = 34
    defaultConfig {
        applicationId = "pl.godzinywyplaty"; minSdk = 33; targetSdk = 34
        versionCode = 1; versionName = "1.0.0"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildTypes {
        release { isMinifyEnabled = true; isShrinkResources = true
                  proguardFiles("proguard-rules.pro"); signingConfig = signingConfigs["release"] }
        debug   { applicationIdSuffix = ".debug" }
    }
}
```

**ABI: `arm64-v8a` only.** Pixel 7 is arm64; the app is sideloaded to exactly one device; every extra
ABI is +~700 kB and a build that can silently ship the wrong `.so`. Emulator debugging, if ever
needed, adds `x86_64` in `debug` only (`ndk.abiFilters` inside `buildTypes.debug`).

`settings.gradle.kts` needs nothing for Rust; `gradle.properties` carries `cargoPath=D:/Users/.../cargo.exe`
if PATH is unreliable from Gradle's environment (it is, on this host).

Verify every build: `unzip -l app/build/outputs/apk/release/app-release.apk | grep arm64-v8a` must
show `lib/arm64-v8a/libwyplata_core.so` (~500–900 kB).

---

## 7. Signing and versioning

```kotlin
// app/build.gradle.kts — keystore.properties is gitignored, never committed
val ks = Properties().apply { rootProject.file("keystore/keystore.properties").inputStream().use(::load) }
signingConfigs.create("release") {
    storeFile = rootProject.file(ks.getProperty("storeFile"))
    storePassword = ks.getProperty("storePassword")
    keyAlias = ks.getProperty("keyAlias")
    keyPassword = ks.getProperty("keyPassword")
}
```

- Keystore: `D:/Ai/projects/godzinywyplaty/keystore/release.jks`, RSA 4096, validity 10000 days,
  alias `godzinywyplaty`. Backed up to the vault **and** printed fingerprint in `docs/RELEASE.md`.
  A lost keystore means the app can never be updated in place — only uninstalled and reinstalled,
  which wipes her shifts. This is the single most expensive mistake available in this project.
- `versionCode = 1`, `versionName = "1.0.0"`, git tag `v1.0.0`. Bump `versionCode` by hand on every
  APK handed over; sideload upgrades require a strictly greater `versionCode`.
- `assembleRelease` → `app/build/outputs/apk/release/app-release.apk`; rename on delivery to
  `godzinywyplaty-1.0.0.apk`. No AAB, no Play, no Play App Signing (it would replace this key).
- `minifyEnabled = true` requires the JNI keep rule (§11, failure mode 1) — do not ship release
  without first installing that exact APK.

---

## 8. ML Kit OCR — Kotlin side only

```
ui/payslip/PayslipScreen.kt  ──►  ocr/PayslipOcr.kt  ──►  TextRecognition (bundled Latin)
                                        │ raw String
                                        ▼
                             ocr/PayslipDraft.kt   (regex on PL labels)
                                        │ editable fields
                                        ▼
                     confirm ──► bonus/extra rows + MonthRepository.compare(month, draft)
```

```kotlin
// ocr/PayslipOcr.kt
private val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
suspend fun recognise(context: Context, uri: Uri): String =
    client.process(InputImage.fromFilePath(context, uri)).await().text
```

- Bundled model (`com.google.mlkit:text-recognition`, not `-play-services`): works offline, no
  `INTERNET` permission in the manifest at all. ~4 MB is a fair price for "works in a basement".
- OCR **never writes**. It produces a `PayslipDraft` with `String?` fields; the user confirms each
  one. The parser is 6 regexes (`Brutto`, `Netto`, `Do wypłaty`, `Emerytalna`, `Zdrowotna`, `Podatek`)
  and any miss stays `null` rather than guessing.
- The draft's job is the **diff**: `MonthResult` vs payslip. That is the OCR feature worth having
  (it answers "did they pay me right?"), and it needs no accuracy in amounts beyond 6 numbers.
- Returned draft values are parsed with `BigDecimal` → `Money` (never `Double`), same rounding rules.

---

## 9. Widget (Glance) boundaries

```
widget/MonthWidget.kt         : GlanceAppWidget   — renders brutto / netto / hours for "current month"
widget/MonthWidgetReceiver.kt : GlanceAppWidgetReceiver — manifest-registered
widget/WidgetRefresh.kt       : suspend fun refresh(context)  — MonthWidget().updateAll(context)
```

- Same process, same Room, same `CalculateMonth` use case. **No service, no Worker, no second data
  path.** The widget is a view, not a component.
- `updatePeriodMillis="0"` in `month_widget_info.xml`; refresh is pushed: after a shift save
  (`ShiftRepository` emits → `WidgetRefresh`), on app open, and from a tiny `BroadcastReceiver` on
  `ACTION_DATE_CHANGED` (that is the 00:00 / 1st-of-month rollover — without it the widget shows
  October on 1 November until the app is opened).
- Reads at most 3 numbers. It must not call JNI on a background thread while the app is dead in a
  way that needs the rules row — resolve rules first, then compute, then render; failure renders
  "—" instead of crashing (`GlanceAppWidget` exceptions kill the host process).
- No interactive controls in v1. Tap → `actionStartActivity<MainActivity>()`.

---

## 10. i18n

- Android resources only: `res/values/` = **PL (default)**, `values-en/`, `values-uk/`,
  `values-ru/`. No Compose-hardcoded strings, no `when(locale)` in code.
- **Rust returns no user-visible text, ever.** It returns enums/numbers; Kotlin maps codes to
  `R.string`. That keeps the widget, the notification-free design and the locale switch free, and
  keeps `cargo test` locale-independent.
- Polish plurals are a real trap: `godzina / godziny / godzin` and `złoty / złote / złotych` need
  `<plurals>` with `quantity="one|few|many|other"` — never `"$n godzin"`.
- Money formatting is **always** `pl-PL` (`NumberFormat.getCurrencyInstance(Locale("pl","PL"))` →
  `4 394,40 zł`) regardless of UI language: it is a Polish payslip, and "4,394.40 PLN" would read
  wrong to the only user. UI labels localize, numbers do not.
- `androidResources { localeFilters += listOf("pl","en","uk","ru") }` (AGP 8.x) to keep the APK thin.
  Note `uk` is Ukrainian, `ru` is Russian — do not use `uk` for a UK locale, none exists here.

---

## 11. Five most likely architectural failure modes

| # | Failure | Why it happens here | Mitigation |
|---|---|---|---|
| 1 | **`UnsatisfiedLinkError` in the release APK only** | R8 renames/strips `pl.godzinywyplaty.core.NativeBridge` or its `external fun`s; `System.loadLibrary` succeeds, the symbol lookup does not; debug works, release crashes on first compute | `@Keep object NativeBridge`, plus `-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }`; `nativeVersion()` called once at startup and compared to `CORE_LAYOUT_VERSION`, throwing a named error; install and open the **release** APK on the Pixel before delivery |
| 2 | **Stale or missing `.so`** | `jniLibs` is a build *output* that Gradle treats as source: a Rust change without a rebuild ships yesterday's math; a failed copy leaves the old file and the build "succeeds" | `Exec` task with declared `inputs.dir`/`outputs.file` (up-to-date checks), copy only in `doLast`, and a delivery check `unzip -l app-release.apk \| grep arm64-v8a`; `ndk.abiFilters` pinned to `arm64-v8a` so a wrong-ABI lib cannot be packaged silently |
| 3 | **Grosz drift** | One `Double` or `f64`, or rounding per hour instead of per line, or computing health on the unrounded ZUS total — each is invisible in the UI and permanent in the diff vs the payslip | `Money(i64)` only, `#![deny(clippy::float_arithmetic)]`, `tests/fixture_2026_10.rs` as a `cargo test` gate, plus a `Money` roundtrip property test; the three rounding rules in §4.2 are the review checklist |
| 4 | **Segment/date split wrong at midnight** | A `22:00–02:00` shift on Saturday produces hours on Sunday; splitting in Kotlin but keying in Rust on the start date double-counts Saturday and loses the Sunday multiplier; DST adds a third variant | single splitter in `CalculateMonth` (split at local midnight, next day's `day_key`), `end_min > start_min` asserted on the Rust side, `assert worked_min == Σ segments` and a unit test `21:30–06:30 saturday→sunday`; `java.time` only, never epoch arithmetic |
| 5 | **Widget shows last month after the 1st** (and crashes on a missing rules row) | `updatePeriodMillis` is not a clock, Glance work is deferred, and a date change is not an app event; a dead process waking into `updateAll` finds empty state | push refresh from repo writes and app start, `ACTION_DATE_CHANGED` receiver, and `provideGlance` wrapping the query+compute in `runCatching { }` with a "—" placeholder; assert on device by moving the clock to the 1st |

Honourable mention, because it is unrecoverable rather than merely broken: **lost keystore** →
no in-place update ever. Backed up in two places before the first APK is installed (§7).

---

## 12. Skipped on purpose (and what it costs)

- **Configurable ZUS/health/PIT rates** — they are statutory, not employment terms. Constants in
  `calc.rs`; a change needs an app update. Cost: one rebuild per legal change, ~yearly.
- **Per-day money in the UI** — not well-defined once ZUS/PIT are monthly. The day list shows hours,
  the month shows money.
- **`cargo-ndk`, `jniLibs` per-flavour, ABI splits** — one device, one ABI, one `.so`.
- **Multi-profile / multi-employer / tax-residency variants** — one profile, as briefed. The `Rules`
  blob is per-profile the day it is needed; nothing else changes.
- **Room cache of computed months** — invalidation bugs for microseconds of CPU.

## 13. What the other voices should attack

1. Is `arm64-v8a`-only acceptable if she ever changes phones or drops the app on a family device?
   (Cost of all 4 ABIs: ~2.8 MB, ~10 s build.)
2. `ExtraKind::NonWageSeparate` encodes the payslip's own quirk (meals not in the transfer). If a
   future payslip does transfer them, the fixture must be re-derived — is the fixture or the law the
   source of truth?
3. `panic = "abort"` + total function: any missed panic path in Rust kills the app with no message.
   A `catch_unwind` shim costs ~20 lines and a `panic = "unwind"` rebuild; is it worth it before v1?
