# Deferred-fixes review — CORE CC-1/2/3/6..9 + BD-10 + `.so`, SERVER SV-7/8/11/14, APP AU-8..16 / AC-10 / RF-2..4

- Reviewer: `gw-deferred-1230/review` (read-only; no source edits, no commits, no Gradle/cargo/Docker/emulator runs).
- Repo: `D:/Ai/projects/godzinywyplaty`, base `0ac4fa2` (`release(1.3.2)`), working tree + untracked files.
- Inputs: `git diff 0ac4fa2` (41 tracked files, +1038/−286, CRLF warnings only) + 13 untracked files; handoffs `gw-deferred-1230/{core-hardening,server-hardening,app-polish}.md`; reports `docs/audit-2026-12-29/{core,server,app}-deferred.md`; audit sources `core.md`, `server.md`, `app-ui.md`, `app-core.md`, `triage.md`, `review-followup.md`; all changed Rust/Kotlin files and their callers read in full.
- Base note: the CORE runtime fixes CC-1/2/3/6..9 were committed in `0b71c03` / `0ac4fa2` (already part of 1.3.2); the working tree changes no `core/src` or `core/tests` file. The core items were therefore reviewed against `git diff 6d573b5..0ac4fa2 -- core/` plus the current source; the only core diff on top of `0ac4fa2` is BD-10 (`core/.cargo/*`, `.gitignore`, `docs/BUILD.md`) and the report.

Severity: **S1** release blocker, **S2** must fix before merge, **S3** non-blocking — except where an S3 item is cited against a run criterion.

## 1. Findings

### RF2-1 — S2 — the new server code `invalid_email` is not mapped by the app; `email_invalid` is dead

Changed line (`app/src/main/java/pl/godzinywyplaty/ui/screens/account/AccountScreen.kt:648`):

```kotlin
        "email_invalid" -> R.string.acct_err_email
```

and the server's added code (`server/src/error.rs:52`), returned by `handlers.rs:105` (`register`) and `handlers.rs:409` (`reset/request`):

```rust
            Self::InvalidEmail => "invalid_email",
```

Why: SV-11 added the documented wire code `invalid_email` (`docs/auth-contract.md:14`, `:29`, `:72`) on `POST /auth/register` and `POST /auth/reset/request`; AU-14 rewrote `errorRes` but kept the pre-existing, never-sent `"email_invalid"` arm, so neither the 1.3.2 app nor the new app recognises the code its own server now emits. A malformed address that passes the client's loose pre-check (`emailOk` = contains `@` and `.`, `AccountScreen.kt:139` — e.g. `jan@exa mple.com`, `a@b.`) gets `400 invalid_email` and the screen shows `acct_err_generic` ("something went wrong") instead of `acct_err_email` ("Enter an e-mail address"). This is also a coherence break between two parts landed in the same run (`server-hardened` + `app-polished`); `AccountAuthUiTest.wireCodesMapToCopy` does not cover it.

Suggested fix: add `"invalid_email"` to the `acct_err_email` arm (keep `"email_invalid"` as a legacy alias), add the assertion to `AccountAuthUiTest.kt:31-45`, and optionally add `"bad_request"` to the generic/fallback documentation.

### RF2-2 — S2 — RF-3's off-main settings save can drop or revert edits (stale snapshots + unordered writes)

Changed lines (`app/src/main/java/pl/godzinywyplaty/MainActivity.kt:90-95`):

```kotlin
                            onSaveSettings = { s ->
                                val app = applicationContext
                                ioScope.launch {
                                    repo.saveSettings(s)
                                    withContext(Dispatchers.Main) { AppLocale.apply(app, s.appLanguage) }
                                }
                            },
```

Why: before RF-3 the `commit()` ran synchronously on Main, so `repo.settings` (the `StateFlow` the Settings screen is composed from) was up to date before the next event. Now each callback launches an independent `Dispatchers.IO` coroutine (`MainActivity.kt:40` `CoroutineScope(SupervisorJob() + Dispatchers.IO)`), while:

- `ValidatedInput` commits on every valid keystroke (`ScreenKit.kt:293-297`) and each commit builds the full `Settings` snapshot from the composition's `settings` parameter (`Settings.kt:111,119,125,133`, `SettingsScreen(settings, ...)`). While a save is in flight the composition still holds the old `settings`, so an edit to another field inside that window writes a snapshot that reverts the first edit, even when the coroutines execute in order.
- Two launches can enter `Repo.saveSettings`'s `synchronized(lock)` out of order (Dispatchers.IO has many workers); the older snapshot can be written last and win on disk and in `_settings`.
- `ValidatedInput`'s `LaunchedEffect(initial)` (`ScreenKit.kt:283-290`) resets the field text to the incoming `initial` when `canonical(text) != initial`; as soon as an earlier intermediate save (e.g. `"3"`) lands while the user has typed `"31.5"`, `syncedFieldText` returns `"3"` and the typed text is visibly snapped back.

The commit is small so the window is usually short, but on slow flash / under load a fast typist or a quick second toggle silently loses a setting change — a data-correctness regression introduced by the RF-3 fix. `RepoSettingsTest`/`SettingsStoreTest` cover storage only, not the UI scheduling.

Suggested fix: keep one sequential writer and make the UI state optimistic. E.g. hold a pending `Settings` value in MainActivity, update the UI-visible flow on Main in `onSaveSettings`, and have a single conflated coroutine (`Dispatchers.IO.limitedParallelism(1)` + `Channel(CONFLATED)` or a single collected `MutableStateFlow`) call `repo.saveSettings(latest)` in order; on failure roll back the optimistic value. Alternatively pass field-level deltas merged into `repo.settings.value` inside the save path instead of whole snapshots captured in composition.

### RF2-3 — S3 — `values-night` fixes system dark only; the in-app `themeMode` override still flashes the wrong background

New changed lines (`app/src/main/res/values-night/themes.xml:4-8`):

```xml
        <item name="android:windowBackground">#17181C</item>
        ...
        <item name="android:windowLightStatusBar">false</item>
```

Why: `values-night` is selected by the **system** `uiMode`. The app has its own override (`Settings.kt:52-58` `themeMode` = `auto | light | dark`; `MainActivity.kt:53-55` `resolveDark(repo.settings.value.themeMode, nightMode())` then `Paper.applyPalette` + `applySystemBars`). With `themeMode = "dark"` on a light system the starting window still uses the day theme (`values/themes.xml` cream) before `onCreate` paints dark — the AU-15 flash remains for that user; with `themeMode = "light"` on a dark system it flashes dark. Triage `AU-15` explicitly accepted `values-night` *or* setting the window background from `themeMode` before `super.onCreate`, so the item is fixed as specified; this is the residual case.

Suggested fix (optional): before `super.onCreate`, read `themeMode` from `godziny_settings` and apply the matching window background/`setTheme` (or document the override limitation in `app-deferred.md`).

### RF2-4 — S3 — boot re-arm does not repaint the widget

Changed lines (`app/src/main/java/pl/godzinywyplaty/notify/Reminder.kt:84-88`):

```kotlin
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminder.ensureScheduled(context)
        MonthWidget.scheduleMidnight(context)
    }
}
```

Why: `scheduleMidnight` (`MonthWidget.kt:60-67`) only sets the **next** midnight alarm; it does not call `MonthWidget.refresh(context)` (`MonthWidget.kt:50-57`). If the device was off across midnight/month rollover and the launcher does not send an `APPWIDGET_UPDATE` after boot, the widget keeps showing the pre-reboot month caption and amount until the next midnight alarm fires (up to ~24 h). AC-10/AU-11 asks for "widget refresh triggers + boot re-arm"; adding refresh at boot is the missing half and is cheap/best-effort (`refresh` is already `runCatching`).

Suggested fix: call `MonthWidget.refresh(context)` after `MonthWidget.scheduleMidnight(context)` in `BootReceiver.onReceive`.

### RF2-5 — S3 — tightened `valid_email` rejects existing IDN/Unicode-domain accounts on reset

Changed lines (`server/src/auth/handlers.rs:685-687`):

```rust
            && label
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'-')
```

Why: the 1.3.2 server accepted any address of length 3..254 containing `@`, so an account such as `user@пример.рф` could exist (and still logs in — `login` does not call `valid_email`). After this change `/auth/reset/request` returns `400 invalid_email` for that address, so the account cannot reset its password; re-register also fails. The same applies to non-ASCII local parts. Tightening itself is the SV-11 intent and is documented, so non-blocking, but it is a compatibility edge for the UA/RU/PL audience.

Suggested fix: validate the domain after IDNA/punycode conversion (or allow non-ASCII alphanumeric labels with length checks and a leading/trailing-hyphen check), or explicitly document the ASCII-only restriction and grandfather existing addresses in reset.

## 2. Per-item verdict table

| item | verdict | changed lines (quoted) | test — would it fail without the fix? |
|---|---|---|---|
| CC-1 Rust half (`nightBase: "own"`) | fixed-correctly | `core/src/rules.rs:61` `use_night_min_rate: !matches!(self.night_base.as_str(), "own" \| "rate"),` | `core/src/rules.rs:137-140` asserts `"own"` → own rate; `core/tests/fixture.rs:339` `"own"` leg 50.40 vs minimum 43.69. Pre-fix scratch reproduction reported `left: 43.69 right: 50.40`. |
| CC-2 negative/overflow `breakMin` | fixed-correctly | `core/src/schedule.rs:35-37` `if self.break_min < 0 { return Err(format!("bad breakMin {} (dow {})", ...)); }`; `:53` `let mut left = self.break_min.min(total);` | `schedule.rs:212` (`-1`, `i64::MIN`, `i64::MAX` → 0); `fixture.rs:449` expects `bad breakMin` and `i64::MAX` → `0.00`. Pre-fix returned a payslip (no error). |
| CC-3 `breakMin` in `night()`/`overtime()` | fixed-correctly | `core/src/schedule.rs:31` `fn worked_segments(&self) -> Result<Vec<(i64, i64)>, String> {`; `:76` / `:108` call it from `overtime` / `night` | `schedule.rs:228,247`; `fixture.rs:376` worked/night 7.00 (was 8.00), `:397` ot50 1.00 (was 0.50). Pre-fix reproduced. |
| CC-6 negative/over-100 settings & amounts | fixed-correctly | `core/src/rules.rs:79-81` `if units < 0 { return Err(format!("negative {name}: {s}")); }`; `:88-93`; `core/src/payroll.rs:288-290` `negative amount for {name}` | `rules.rs:144` (negative rate/min/percent, >100 %, negative flat/relief); `fixture.rs:421`. Pre-fix returned a negative payslip. |
| CC-7 `dow` 1..=7 | fixed-correctly | `core/src/schedule.rs:32-34` `if !(1..=7).contains(&self.dow) { return Err(format!("bad dow {} (expected 1..=7)", self.dow)); }` | `schedule.rs:199` (0/8/-1 fail, 1..=7 pass); `fixture.rs:449`. Pre-fix returned a normal payslip. |
| CC-8 overflow/truncation | fixed-correctly | `core/src/money.rs:22-25` `checked_mul(10)...ok_or("number too long")?`; `:84` `pub fn round_div(n: i128, d: i128) -> Result<i64, String>`; `:93` `i64::try_from(q).map_err(|_| "amount out of range".to_string())`; `payroll.rs:212` `i64::try_from(brutto_sum)...` | `money.rs:141` (`922337203685477.5807` ok, `.5808`/`.9999` error), `:188`; `fixture.rs:474`. Pre-fix panicked at old `src/money.rs:32` or truncated. |
| CC-9 single rounding in `parse_percent` | fixed-correctly | `core/src/money.rs:46` `pub fn parse_percent(s: &str) -> Result<i64, String> {`; `:70-74` only `i == 2` rounds half-up | `money.rs:168` (`9.76495` → 976, `9.765` → 977, `-9.76495` → -976); `fixture.rs:575` 21.32 (was 21.34). Pre-fix reproduced. |
| BD-10 hardcoded NDK path | fixed-correctly | `core/.cargo/config.toml.example:22` `linker = "<NDK>/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"`; `.gitignore:5` `core/.cargo/config.toml`; `docs/BUILD.md:24-43` copy+fill step | no Rust test (build-config item). Observed: `git ls-files core/.cargo` empty, `git check-ignore -v core/.cargo/config.toml` → `.gitignore:5`, `core/.cargo/config.toml` staged-deleted and still on disk; both cross-builds used it (handoff). |
| rebuilt `.so` | fixed-correctly | `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so`, `app/src/main/jniLibs/x86_64/libgodziny_core.so` (git-ignored, replaced in place) | observed sha256 `4af60eb760b38205d13dc8224af46765443e9bf04f0939cf064a252cccc8d8af` (454024 B) / `79fd2453a2aaad0f0402b399682bd80325ee8f182354064290ad0d969dc4227f` (500472 B) = report + handoff; `grep -a` finds `bad dow`, `expected 1..=7`, `bad breakMin`, `negative `, `above 100 %`, `negative amount for`, `amount out of range`, `overtimeDayPercent`, `overtimeNightPercent`, `nightBase` in both; `number too long` is a contiguous literal on arm64 and only `too long` on x86_64 as the report explains. Not rebuilt here. |
| SV-7 peer trust boundary (code part) | fixed-correctly (owner infra recorded) | `server/src/main.rs:41` `app(state).into_make_service_with_connect_info::<SocketAddr>(),`; `server/src/extract.rs:87` `pub fn client_ip(peer: Option<SocketAddr>, headers: &HeaderMap, trust_proxy: bool) -> String {`; `server/src/config.rs:21` `trust_proxy: var("GW_TRUST_PROXY", "0") == "1",`; `server/src/auth/handlers.rs:110` peer-keyed IP rule; `:421` `max: RESET_IP_MAX,`; `ratelimit.rs:45` advisory lock, `:86-88` global sweep | `extract.rs:117-167` (7 unit: untrusted ignores XFF, trusted rightmost, invalid/absent fallback, `local`, IPv4/IPv6); `tests/auth.rs:838` rotating XFF still 429 on 6th, `:870` trusted rightmost, `:915` reset per-IP 10/h; `tests/ratelimit.rs:88` pruning. Pre-fix: XFF rotation minted new buckets (no 429); no reset IP rule; no prune. Owner-infra remaining (bind loopback + Caddy) is recorded in `server/README.md:87-97` and compose comments. |
| SV-8 rate-limit race | fixed-correctly | `server/src/auth/ratelimit.rs:40` `let mut tx = pool.begin().await?;`; `:45` `sqlx::query("select pg_advisory_xact_lock(hashtextextended($1, 0::bigint))")`; `:59` `tx.rollback().await?;` | `tests/ratelimit.rs:11` 24 barrier-synchronized `allow()` calls, cap 3 → exactly 3 allowed and 3 rows; `:51` blocked multi-rule records no partial hits. Pre-fix count-then-insert overshoots the cap under 10 pool connections. |
| SV-11 JSON error contract + e-mail | fixed-correctly (app mapping gap RF2-1; IDN edge RF2-5) | `server/src/extract.rs:35` `Err(rejection) => Err(ApiError::BadRequest(rejection.body_text())),`; `server/src/error.rs:52-53` `invalid_email` / `bad_request`; `server/src/auth/handlers.rs:655` `fn valid_email(email: &str) -> bool {`; `:104-106` register invalid_email; `:408-410` reset invalid_email | `tests/auth.rs:735` malformed addresses → 400 `invalid_email`, short password → `weak_password`, valid → 202; `:789` malformed/missing content-type/missing field/wrong type → 400 `bad_request` JSON; `tests/sync.rs:402` `?since=abc` → 400 `bad_request`; unit `handlers.rs:754,766,792`. Pre-fix: plain-text rejections, weak `valid_email` (only len + `@`), `weak_password` for bad e-mail. Every `/auth/*` body and `/sync` body/query extractor uses `ApiJson`/`ApiQuery` (grep). |
| SV-14 fail-loud DB tests | fixed-correctly | `server/tests/sync.rs:51-58` `fn database_url() -> String { ... panic!("DATABASE_URL is not set: ...") }`; `server/tests/health.rs:13-20` same; `server/README.md:101-103` "56 tests ... fails loudly ... none silently pass or skip" | no-DB probe (handoff): exit 101, auth 15 fail, health 1 fail, ratelimit 3 fail, sync 17 fail, panic text names start-DB + rerun command. Pre-fix `setup()`/`health` returned early → green with 0 integration coverage. |
| AU-8 calc-error banner + widget dash | fixed-correctly | `ui/screens/AppNav.kt:193,236` `calcError = calcError,`; `ui/screens/Month.kt:63-69` banner; `payslip/PayslipScreen.kt:100-110` banner + `val compare = calcError == null`, `:270` `if (!draft.isEmpty && compare)`; `widget/MonthWidget.kt:24` `internal fun widgetAmount(result: MonthResult?): String = result?.let { Money.zl(it.netto) } ?: "—"` | `widget/MonthWidgetTest.kt:11` failed calculation → `—`, `:16` 0.00 stays 0,00 zł. Banner/compare wiring is static-only (no Compose test infra; noted in report). `widgetAmount(null)` path did not exist pre-fix (old code showed `Money.zl("0.00")`). |
| AU-9 hardcoded TalkBack/UI strings | fixed-correctly | `ui/components/Paper.kt:450` `val stateText = stringResource(if (checked) R.string.set_switch_on else R.string.set_switch_off)`; `WheelTimePicker.kt:182,198` `stringResource(R.string.time_hours)` / `time_minutes`; `ui/screens/Settings.kt:208` `listOf(stringResource(R.string.set_lang_auto), "PL", ...)` | `ResourceParityTest.kt:72` fails if `"włączone"`/`"wyłączone"`, `"Godzina"`/`"Minuty"` or `listOf("Auto"` remain; `:39` requires keys ×4 locales. Pre-fix literals present and `set_switch_*` absent. |
| AU-10 core line labels | fixed-correctly | `ui/screens/Month.kt:111` `val labelRes = monthLineLabelRes(line.kind, line.label)`; `:198` `internal fun monthLineLabelRes(kind: String, label: String): Int? = when (kind) {`; 8 `month_line_*` keys ×4 locales | `MonthLineLabelTest.kt:11` every kind → its resource, `:21` overtimeBonus 50 % vs mixed, `:33` bonus/unknown → null fallback. Pre-fix function absent; non-PL labels were Polish-only. |
| AU-12 Account rotation state | fixed-correctly | `AccountScreen.kt:103` `var code by rememberSaveable { mutableStateOf("") }`; `:110-114` error/info/deleteOpen `rememberSaveable`; `:115-120` `rememberSaveable(stateSaver = Saver<SyncUi, String>(...))`; `:78-89` `encodeSyncUi`/`decodeSyncUi` (Running → idle) | `AccountStateCodecTest.kt:9,17,23,29` round-trip Done/Failed, Running→Idle, garbage→Idle. Fields are statically `rememberSaveable`; `password`/`newPassword`/`busy` stay `remember` (`:102,105,113`). Compose saved-state rotation itself is device-only. |
| AU-14 account error copy | fixed-correctly (finding RF2-1) | `AccountScreen.kt:645-649` `"token_invalid", "invalid_token", "invalid_code" -> R.string.acct_err_code`; `"server_error"`/`"http_404"` → `acct_err_server`; `else -> if (...startsWith("http_5")) ...`; new strings `acct_err_code`/`acct_err_server` ×4 | `AccountAuthUiTest.kt:31-45` asserts every new mapping incl. `http_503`. Pre-fix `token_invalid` → `acct_err_link`, `server_error`/`http_404` → `acct_err_offline`, `http_503` → fallback. Missing `invalid_email` mapping is RF2-1. |
| AU-15 dark cold start | fixed-as-specified (residual RF2-3) | `res/values-night/themes.xml:4-8` `windowBackground`/`statusBarColor`/`navigationBarColor` `#17181C`, `windowLightStatusBar`/`windowLightNavigationBar` `false` | `ResourceParityTest.kt:82` requires `values-night/themes.xml` with `#17181C` + light-bar false. Pre-fix file absent → light `@color/ic_launcher_background` on system-dark cold start. Forced `themeMode` override not covered (RF2-3); device flash not verified. |
| AU-16 SwipeToAddRow tap | fixed-correctly (device unverified) | `ui/components/SwipeToAddRow.kt:123-128` `.clickable(interactionSource = ..., indication = null, enabled = enabled, role = Role.Button) { commit() }`; `:139-141` semantics keeps only `contentDescription` (duplicate role/onClick removed) | no JVM test; static wiring matches KDoc (`:52-54` "A plain tap also fires it"). Drag `pointerInput` retained (`:129-138`). Gesture arbitration tap vs drag needs a device check (noted in report). |
| AC-10 / AU-11 widget refresh + boot re-arm | fixed-correctly (boot repaint gap RF2-4) | `widget/MonthWidget.kt:50-57` `fun refresh(context: Context)` (ids non-empty, `runCatching`, `updateAppWidget`); `data/Repo.kt:34` `{ MonthWidget.refresh(context.applicationContext) }`; `:57,89,106,112-114` `notifyWrite()`; `AppLocale.kt:19` `MonthWidget.refresh(context)`; `Reminder.kt:87` `MonthWidget.scheduleMidnight(context)` | `RepoSettingsTest.kt:51,79,90,105,118` hook fires on settings/shift/delete/additions only when disk succeeds, skipped on failed commit, exception swallowed. Refresh/boot wiring static-only; launcher/reboot not verified. Pre-fix no `refresh`/hook and no boot re-arm. |
| RF-2 Auth loading state | fixed-correctly | `auth/AuthClient.kt:19` `object Loading : AuthState()`; `:71` `private val _state = MutableStateFlow<AuthState>(AuthState.Loading)`; `:96-98` settle to `SignedIn(saved.email)` / `SignedOut` only if `epoch == 0L`; `AccountScreen.kt:257-259` `auth is AuthState.Loading -> SectionCard(...)` `acct_loading` | `AuthClientTest.kt:311-347` both directions (loading first, then SignedIn / SignedOut after release); existing `failedTokenSaveDoesNotExposeAccess` now awaits settle (`:247-248`). Pre-fix initial state was `SignedOut` → first assertion fails. |
| RF-3 settings commit off UI thread | fixed-correctly (finding RF2-2) | `MainActivity.kt:40` `private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`; `:92-94` `ioScope.launch { repo.saveSettings(s); withContext(Dispatchers.Main) { AppLocale.apply(app, s.appLanguage) } }` | `SettingsStoreTest`/`RepoSettingsTest` cover commit/flow/hook; no test asserts the MainActivity dispatch itself (static-only; `assembleDebug` observed). Pre-fix `repo.saveSettings` ran synchronously on Main inside the callback. The scheduling race is RF2-2. |
| RF-4 tests for Repo.saveSettings / SettingsStore | fixed-correctly | `data/SettingsStore.kt:11-18` `internal interface SettingsPrefs { ... }`; `:36-43` `class SettingsStore internal constructor(private val prefs: SettingsPrefs)` + `constructor(context: Context)`; `data/Repo.kt:23-38` `class Repo internal constructor(...)` + `constructor(context: Context)` | `SettingsStoreTest` 7 tests (defaults, full round-trip, unknown/missing keys, legacy aliases, unstamped seed, corrupt JSON, failed commit) and `RepoSettingsTest` 6 tests (stamp, failed commit, shift/delete/additions hook, hook exception). Seams did not exist pre-fix → tests fail to compile/run. |

Coverage: 24 rows = 23 listed items + the `.so` rebuild; every listed item is covered.

## 3. Compatibility, FFI/schema, scope, hygiene

- **Old app (1.3.2) ↔ new server: PASS (static), with the documented SV-11 tightening.** Routes, success bodies and status codes are unchanged; `/sync` query handling is unchanged (`PullQuery.since` already `i64` + `#[serde(default)]`, clamped `q.since.max(0)`). The old client sends `Content-Type: application/json; charset=utf-8` (`AuthApi.kt:35`), so `ApiJson` does not reject it. New error codes are tolerated by the old client's `else -> fallback` (`0ac4fa2` `AccountScreen.kt:619`). Behaviour change, documented in `docs/auth-contract.md:13-16,71-72`: a malformed `reset/request` now returns `400 invalid_email` instead of `202` (the old server silently did nothing); syntax-only, valid addresses still get identical 202 bodies (`register_and_reset_do_not_reveal_accounts`). New per-IP limits map to the old `rate_limited` copy. No contract regression found.
- **New app ↔ old server: PASS (static).** The new app requires no new server behaviour or field; old plain-text extractor rejections still become `http_400` via `AuthClient.failure()` (`AuthClient.kt:260-266`) and fall through `errorRes`; old `weak_password`/`token_invalid` codes map to the existing arms; `MonthRequest.kt:146` still sends `nightBase: "rate"` for stored `"own"`.
- **FFI / schema: unchanged, documented.** `git diff 0ac4fa2 -- core/src core/tests` is empty; `git diff 6d573b5..0ac4fa2 -- core/src` changes no `Request`/`Response`/`Line`/`Hours` field or serde rename/alias (`overtimeDayPercent` / `overtimeNightPercent` + aliases intact, `rules.rs:26-30`). Wire acceptance widened only for `nightBase` `"own"` (documented `docs/contracts.md:62-64`, `docs/engine.md:67-69`); new validation limits documented `docs/engine.md:125-133` and `docs/contracts.md:75-78`; error shape stays `{"error": "..."}` (`core/src/lib.rs:45-49`). Note: `core-deferred.md` / the core handoff still say `docs/engine.md` / `docs/contracts.md` drift is open; that note is stale — the docs already match the code (landed in `0b71c03`, confirmed `review-followup.md:75`), no action needed.
- **`.so` shas:** observed `sha256sum` of both `app/src/main/jniLibs/*/libgodziny_core.so` equals the "after" values in `core-deferred.md:58-61` and `core-hardening.md:27-28`; sizes and validation/serde strings match. Binary↔source correspondence rests on the reported cross-build record plus the matching sha (not rebuilt in this review).
- **Scope: no creep.** The 41 tracked + 13 untracked files all map to the three declared scopes and their reports (`core`: `core/.cargo/config.toml.example`, index deletion of `core/.cargo/config.toml`, `.gitignore`, `docs/BUILD.md`, `.so`; `server`: `server/**`, `docs/{auth,sync}-contract.md`; `app`: `app/src/**`; reports). No `app/build.gradle`, `scripts/`, root README, `core/src` or manifest changes besides existing ones.
- **Debug leftovers: none.** Added lines and untracked files contain no `println|dbg!|Log\.[dveiw]|console\.|printStackTrace|TODO|FIXME|XXX|HACK|debugger` (grep 0 hits; `dev_mail` in server is pre-existing); `git diff --check 0ac4fa2` exit 0 (CRLF warnings only).
- **Test counts from source (cross-check):** app 104 `@Test` (baseline 75), core 43 `#[test]` (`core/src` 22 + `fixture.rs` 21; baseline 43), server 56 (unit 20 + integration 36: auth 15, health 1, ratelimit 3, sync 17; baseline 37). No test-count drop; existing tests were not weakened (only setup/Option boilerplate and one async-settle wait changed).
- **Suites not re-executed here** (read-only review); the pass counts above are quoted from the three handoffs and cross-checked by counting test attributes from source.

## 4. Final verdict

**NEEDS-FIX** — two S2 findings:

1. **RF2-1**: the new app does not map the new server code `invalid_email` (`AccountScreen.kt:648` maps the dead `email_invalid`), so a malformed e-mail on register/reset shows the generic fallback; one-line mapping + test.
2. **RF2-2**: RF-3's fire-and-forget `Dispatchers.IO` launch can reorder or apply stale full-`Settings` snapshots, silently reverting a just-made setting (and snapping the text field back while typing); needs a serialized/conflated writer with optimistic UI state.

Everything else is **APPROVE**: all listed CORE/SERVER/APP items are fixed as specified with regression tests that fail on the pre-fix code (or evidence for build/test-harness/UI-only items), no FFI/schema break, no 1.3.2 client↔server compatibility break, no scope creep, no debug leftovers, `.so` shas match the reports. RF2-3, RF2-4 and RF2-5 are non-blocking S3 observations. Once RF2-1 and RF2-2 are addressed, the deferred-fix set is APPROVE.

## 5. Not checked here

- Android / Rust core / Rust server suites were not re-executed by this node; results are quoted from `gw-deferred-1230/{core-hardening,server-hardening,app-polish}.md` and test counts were cross-checked from source.
- Device/emulator-only behaviours: AU-8 banner with a forced stale `.so`; AU-15 cold-start flash (including the RF2-3 override case); AU-16 tap-vs-drag; AU-12 Compose saved-state rotation; AC-10/AU-11 launcher repaint + reboot re-arm (and RF2-4); RF-3 StrictMode main-thread check; RF2-2 timing under slow `commit()`.
- The `.so` files were not rebuilt from source here; correspondence relies on the reported build record and matching sha256/strings. APK repackaging is outside this review.
- `release-built` / signing / `dist/` artifacts are owned by other parts.
