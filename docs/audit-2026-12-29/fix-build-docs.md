# Fix report — BUILD-DOCS (gw-bughunt-1229/fix-build-docs)

- Date: 2026-12-29 · harness: hermes · repo: `D:/Ai/projects/godzinywyplaty` (base HEAD `6d573b5` + parallel parts' uncommitted edits).
- Scope: BUILD-DOCS T-ids T-23..T-30 (docs, scripts, `app/build.gradle`, `PROGRESS.md`). No git commit / checkout / reset / stash; no Gradle run (fix-app owns the Gradle suite); no `.so` rebuild.

## T-id status

| T-id | status | files | verification |
|---|---|---|---|
| T-23 | DONE | `docs/engine.md`, `docs/contracts.md` | T-23 grep chain exits 0 (see below); `engine.md` formulas now match `core/src/payroll.rs:132-168` |
| T-24 | PARTIAL — in-scope file done; 3 files blocked by SCOPE | edited: `docs/HANDOFF-auth.md`; **not edited (outside SCOPE):** `docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md` | in-scope grep (`! grep 'shifts only (settings/additions ignored on pull)' docs/HANDOFF-auth.md`) exits 0; the 5 out-of-scope greps still fail (see "T-24 remainder") |
| T-25 | DONE | `README.md`, `README.pl.md`, `README.uk.md`, `docs/ROADMAP.md` | T-25 grep chain exits 0; stale-claims grep over the 4 files: 0 hits |
| T-26 | DONE | `docs/BUILD.md` | T-26 grep chain exits 0; no bare `gradle assembleRelease`/`gradle assembleDebug` left |
| T-27 | DONE | `scripts/build_all.sh`, `scripts/test_build_all.sh` (new) | `bash -n` exit 0; `bash scripts/test_build_all.sh` → 5/5 PASS; `AUTH_BASE_URL=` run exits 1 at the guard before cargo/gradle |
| T-28 | DONE | `scripts/release.sh`, `scripts/test_release.sh` (new) | `bash -n` exit 0; `bash scripts/test_release.sh` → 5/5 PASS (a, b, c, c2, d); no tag/push/publish in the real repo |
| T-29 | DONE (review only — Gradle not run here) | `app/build.gradle` | reviewed by reading; verify node must run the T-29 dry-run commands + `testDebugUnitTest` |
| T-30 | DONE | `PROGRESS.md` | frontmatter has no `a3da940` (`awk 'NR<=12' … grep` rc=1); `task: 2026-12-29 …`, `updated: 2026-12-29`, `commit: "unpinned …"`; 2 log lines appended |
| BD-13 | NOT-A-BUG (recorded) + file marked historical | `HANDOFF-miniapp-to-apk.md` (untracked, git-ignored `.gitignore:18`) | `git check-ignore -v` → `.gitignore:18:HANDOFF-*.md`; banner marks the 1.1.0-era handoff and §6 as obsolete |

## What changed

### T-23 — `docs/engine.md` + `docs/contracts.md`
- `engine.md` Formulas: removed `overtime50 = min(day overtime, 120)` / `overtime100 = day overtime - overtime50` and the old `Σ(min(ot,120) × p_50 + …)` bonus line. Replaced with the art. 151¹ model as `core/src/payroll.rs:147-168` implements it: ordinary-day/Saturday overtime tail split into `ot_night` (night window) and `ot50`; `ot_bonus_num += ot50 × p_ot_day + ot_night × p_ot_night`; Sunday/holiday overtime goes to `ot100` with no separate bonus; `overtime bonus = ot_bonus_num × rate / (60 × 10000 × 100)`; `m_ot = overtime50 + overtime100`. Added the `nightRate` rule (`nightBase == "rate"` → own rate, the value the app sends for "Własna"; anything else → `minRate`, including `"minimum"`).
- `engine.md` lines-order paragraph: "first-2h percent" → ordinary-day `overtimeDayPercent` wording.
- `engine.md` "Two readings" bullet 2: removed the non-existent `overtime_beyond_two_hours_is_paid_at_100_percent` / 2 h+2 h claim; now cites the existing `overtime_on_a_working_day_is_paid_at_50_percent` (12 h ordinary day → `overtime50 = 4.00`, `overtime100 = 0.00`, bonus 63.00) and states only night/Sunday/holiday overtime is 100 %.
- `contracts.md`: request fields → `overtimeDayPercent` / `overtimeNightPercent`; added `nightBase` rule bullet (`"minimum"` | `"own"`, sent as `"rate"` for `"own"`); break rule now says the client trims the break off the end of the shift (spilling into the preceding day segment, dropping empty segments — matches T-1's `MonthRequest.kt` change); fixture wording → "two days, 2 h each"; package table split: `pl.godzinywyplaty` owns `MainActivity`, `NativeCalc`; `pl.godzinywyplaty.core` owns `Money`, `Models` (`MonthResult`), `MonthRequest`, `PlanMath`.

### T-24 — `docs/HANDOFF-auth.md` (only in-scope file)
- Status header: "implemented, not shipped / no production host / `/api/v1` mismatch" → shipped 1.3.0 accounts + 1.3.1 public host (`https://godziny.nazarii.space`, routes at root, no mail delivery, export still missing).
- §1 table: payroll engine `24 tests` → `25+ tests`; server row `dev only` → `shipped`; Android row `JVM tests only; no emulator run` → `JVM tests + emulator smoke`.
- §9 table: Android client cell `shifts only (settings/additions ignored on pull)` → `syncs shifts, settings and month additions` (matches `SyncEngine.kt:90-131`).
- Code wire format: `AuthClient` rebuilds `<email>:<code>` from the e-mail passed by the screen (or the signed-in user).
- Known gap paragraph → known gaps as of 1.3.1: base-URL mismatch gone; bare-code reset/verify fixed (T-4 client passes e-mail); still missing export, mail delivery, in-app server setting.

**T-24 remainder (BLOCKED BY SCOPE — not edited by this part).** The task says "implement all BUILD-DOCS-area items" and triage T-24 names `docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md`, but this part's SCOPE line lists only `docs/HANDOFF-auth.md` among those docs ("write ONLY …"), and `fix-server.md` line 56 records `docs/auth-contract.md`/`docs/sync-contract.md` as BUILD-DOCS scope. That is a self-contradiction in the brief; these three files were left untouched:
- `docs/auth-contract.md` — replace the §Sync block (`GET /sync?since=<iso>` …) with a pointer to `docs/sync-contract.md` (`server_seq` cursor, id arrays, ms `updatedAt`, `next`, `settings`, `additions`) and document the 60 s refresh grace (rotated token replayed within 60 s while an unexpired live successor exists → 200 fresh pair; otherwise 401 `token_invalid` + whole family revoked).
- `docs/sync-contract.md` — add `400 too_many_shifts` (>500 shifts) and `400 too_many_additions` (>500 additions) to the Push rules (T-21 added the latter in `server/src/error.rs`).
- `docs/plan-auth.md` — rows 21/23/26: reset sends `<email>:<code>` (fixed), sync sends+applies settings and additions (done), public host + TLS via tunnel live (done).
- Remaining triage greps that fail today (all in those three files): `grep -q 'sync-contract.md' docs/auth-contract.md`, `! grep -q 'since=<iso>' docs/auth-contract.md`, `grep -q '60 s' docs/auth-contract.md`, `grep -q 'too_many_shifts' docs/sync-contract.md`, `grep -q 'too_many_additions' docs/sync-contract.md`, `! grep -q "app.s base URL is the emulator dev host" docs/plan-auth.md`.

### T-25 — root READMEs + `docs/ROADMAP.md`
- All three READMEs: overtime bullet now art. 151¹ (50 % ordinary working day, 100 % night/Sunday/holiday); privacy bullet lists shifts, settings and month additions; host paragraph now says releases are built with `-PauthBaseUrl=https://godziny.nazarii.space` (dialogue at root), debug defaults to `http://10.0.2.2:8081`, codes print in the server log, still no in-app server setting; `/api/v1` string removed entirely; build section notes `JAVA_HOME` + `AUTH_BASE_URL`; roadmap line now "v1.0–v1.3 shipped".
- PL/UK: sync bullet now "wszystkie trzy (zmiany, ustawienia, dodatki)" / "всі три (зміни, налаштування, доповнення)".
- `docs/ROADMAP.md`: status table = actual shipped releases from `git log`/tags (1.1 swipe-to-add/per-app language/straight cards; 1.2 UI v2 + 1.2.1 art. 151¹; 1.3 accounts + sync on public host); the 1.1/1.2 wish-lists (app lock, backup, L4, CSV…, none present in the tree) reframed as "Still open — polish and rules wish-list … not built yet"; heading "## 2.0 — accounts and sync (implemented in 1.3.0 — reference blueprint)" + note pointing to `docs/auth-contract.md`/`docs/sync-contract.md`; "axum 0.8" → "axum 0.7" (matches `server/Cargo.toml:7`).

### T-26 — `docs/BUILD.md`
- §2: `JAVA_HOME=/path/to/jdk17 ./gradlew assembleRelease -PauthBaseUrl=https://<your-host>`; debug `./gradlew assembleDebug`; describes the task-graph gate (missing/blank/non-http(s) rejected; covers `assembleRelease`, `bundleRelease`, `build`, `assemble`); debug URL from the `debug` build type.
- §1: `core/.cargo/config.toml` note that the checked-in file has absolute PC paths to edit on another machine.
- §3: `scripts/build_all.sh` refuses to start without `keystore.properties`.
- §4: `AUTH_BASE_URL=… JAVA_HOME=… ./scripts/build_all.sh` example; `./gradlew` default; keystore preflight; both-ABI schema guard incl. empty-field failure; Windows MSVC-linker limitation; `dist/SHA256SUMS` stale-for-1.3.1 note + regeneration command (`cp ../app/src/main/jniLibs/arm64-v8a/libgodziny_core.so libgodziny_core-arm64-1.3.1.so && sha256sum … > SHA256SUMS`).

### T-27 — `scripts/build_all.sh` + `scripts/test_build_all.sh`
- `build_all.sh`: `GRADLE="${GRADLE:-$ROOT/gradlew}"` (falls back to `gradle` only when `$ROOT/gradlew` is not executable); keystore preflight after the `JAVA_HOME`/`AUTH_BASE_URL` guards and before any cargo/gradle call; schema guard loops `arm64-v8a` and `x86_64`, fails on a missing `.so`, fails when `core/src/rules.rs` yields no `rename = "…"` fields, fails on any missing field (message names the `.so` and field).
- New `test_build_all.sh`: temp root + stub `cargo`/`gradlew`; checks (a) missing `keystore.properties` → non-zero, no cargo/gradle; (b) arm64 `.so` stale → non-zero; (c) only x86_64 `.so` stale → non-zero; (d) empty field list → non-zero; (e) happy path → exit 0, `dist/godzinywyplaty-1.3.1.apk` + `dist/SHA256SUMS`, gradlew stub invoked as `$ROOT/gradlew assembleRelease --no-daemon -PauthBaseUrl=…`.

### T-28 — `scripts/release.sh` + `scripts/test_release.sh`
- `release.sh`: `ROOT` converted to a native-style path (`pwd -W`) on MINGW/MSYS/CYGWIN so `git -C` works from git-bash; preconditions: APK exists, `gh` present, curated `docs/RELEASE-<version>.md` required (fails with "missing curated release notes …"), clean worktree, tag `v<version>` must exist and point at HEAD; optional `apksigner verify` when on PATH; `gh release create … --title "GodzinyWyplaty $VERSION" --notes-file "$NOTES" --generate-notes --verify-tag`; the old `dist/RELEASE-v$VERSION.md` auto-generation block is removed.
- New `test_release.sh`: throwaway git repo + stub `gh`/`apksigner`; checks (a) missing notes → non-zero, gh not called; (b) dirty tree → non-zero; (c) tag on parent commit → non-zero; (c2) no tag → non-zero; (d) happy path → exit 0, gh called with `release create v1.3.1`, `--verify-tag`, `--notes-file …/docs/RELEASE-1.3.1.md`, title `GodzinyWyplaty 1.3.1`, apksigner verify.

### T-29 — `app/build.gradle` (review only, Gradle NOT run here)
- Removed the `authBaseUrl` block + `buildConfigField` from `defaultConfig`.
- `buildTypes.debug`: `buildConfigField "String", "AUTH_BASE_URL", "\"http://10.0.2.2:8081\""`.
- `buildTypes.release`: `def releaseUrl = project.findProperty('authBaseUrl')?.toString()?.trim(); buildConfigField "String", "AUTH_BASE_URL", "\"${releaseUrl ?: ''}\""`.
- Top level after `android { … }`: `gradle.taskGraph.whenReady { graph -> … }` — if any task name contains `release` (case-insensitive): missing/blank property → GradleException "Release builds require -PauthBaseUrl=…"; value not starting with `http://`/`https://` → GradleException "Release -PauthBaseUrl must be an http(s) URL, got: …".
- Review notes: `buildFeatures.buildConfig true` is already set; Groovy truth treats `""` as false so `-PauthBaseUrl=` is rejected; `testDebugUnitTest`/`assembleDebug` task graphs contain no `release` task; `build`/`assemble`/`bundle` include `assembleRelease`/`bundleRelease` and hit the gate. **Verification belongs to the verify node** (`./gradlew :app:build --dry-run` without property, `:app:assembleRelease --dry-run -PauthBaseUrl=` and `-PauthBaseUrl=not-a-url` must fail; `:app:assembleDebug --dry-run` and `testDebugUnitTest` must succeed) because this part is instructed not to run Gradle.

### T-30 — `PROGRESS.md`
- Frontmatter: `task: 2026-12-29 bug audit triage + fixes`, `next:` refreshed to the run state (BUILD-DOCS landed, APP/CORE/SERVER in parallel, verify node next, BD-2 still owner-gated), `updated: 2026-12-29`, `commit: "unpinned — see git log (frontmatter is session state, not a commit pointer)"`; `status: active`, `harness: hermes` kept; log body not rewritten, only 2 lines appended (one for docs T-23..T-26, one for scripts/build T-27..T-30).

### BD-13 — `HANDOFF-miniapp-to-apk.md`
- Not a tracked repo artifact (untracked + git-ignored), recorded NOT-A-BUG in triage. Because the task names it, a top banner marks it as the 1.1.0-era handoff kept for §3 lessons, with §6 ("MISSING: email + password accounts") marked obsolete and current test counts noted.

## VERIFY (raw)

```
$ cd D:/Ai/projects/godzinywyplaty && bash -n scripts/build_all.sh scripts/release.sh ; echo rc=$?
rc=0
(bash -n on scripts/test_build_all.sh scripts/test_release.sh also rc=0)

$ JAVA_HOME=C:/Users/Admin/AppData/Local/Android/jdk17 AUTH_BASE_URL= scripts/build_all.sh ; echo rc=$?
scripts/build_all.sh: line 10: AUTH_BASE_URL: set AUTH_BASE_URL to the production server base URL (e.g. https://host or http://192.168.0.109:8090)
rc=1
(stops at the AUTH_BASE_URL guard; no cargo/gradle output, no `cd core`, no build)

$ bash scripts/test_build_all.sh
PASS: (a) missing keystore.properties fails before any build
PASS: (b) arm64 .so missing a schema field fails
PASS: (c) x86_64 .so missing a schema field fails
PASS: (d) empty schema field list fails instead of passing blind
PASS: (e) happy path builds, writes dist + SHA256SUMS, uses ./gradlew with -PauthBaseUrl
all build_all.sh harness checks passed

$ bash scripts/test_release.sh
PASS: (a) missing curated notes fails before publishing
PASS: (b) dirty worktree fails before publishing
PASS: (c) tag not on HEAD fails before publishing
PASS: (c2) missing tag fails before publishing
PASS: (d) happy path calls gh with --verify-tag, curated --notes-file and the 1.3.1 title
all release.sh harness checks passed
```

Grep checks (all `rc=0` unless noted):

```
T-23: ! grep 'min(day overtime, 120)' docs/engine.md && ! grep 'overtime_beyond_two_hours' docs/engine.md
      && ! grep 'first-2h' docs/engine.md && ! grep 'overtimeFirst2hPercent' docs/contracts.md
      && grep 'overtimeDayPercent' docs/contracts.md
      && grep 'overtime_on_a_working_day_is_paid_at_50_percent' docs/engine.md
      && grep 'two days, 2 h each' docs/contracts.md
      && ! grep -E 'pl\.godzinywyplaty\.core \| parent \| .*NativeCalc' docs/contracts.md   -> rc=0
T-24: ! grep 'shifts only (settings/additions ignored on pull)' docs/HANDOFF-auth.md          -> rc=0
T-25: ! grep '/api/v1' README.md README.pl.md README.uk.md; ! grep -i 'first two hours' README.md;
      ! grep 'pierwsze dwie godziny' README.pl.md; ! grep 'перші дві години' README.uk.md;
      grep 'shifts, settings, additions' README.md; grep 'wszystkie trzy' README.pl.md; grep 'всі три' README.uk.md;
      ! grep 'not implemented' docs/ROADMAP.md; grep 'axum 0.7' docs/ROADMAP.md; grep '1\.3' docs/ROADMAP.md -> rc=0
T-26: grep './gradlew assembleRelease -PauthBaseUrl=' docs/BUILD.md;
      ! grep '^JAVA_HOME=/path/to/jdk17 gradle assembleRelease$' docs/BUILD.md;
      grep 'AUTH_BASE_URL' docs/BUILD.md; grep 'SHA256SUMS' docs/BUILD.md;
      grep './gradlew assembleDebug' docs/BUILD.md                                          -> rc=0
T-30: ! awk 'NR<=12' PROGRESS.md | grep 'a3da940' && grep '^task: 2026-12-29' PROGRESS.md   -> rc=0

Stale-claims sweep (zero hits, rc=1 each):
  README*.md: /api/v1 | first two hours | polski/ukr phrase | no production host | production host | 10.0.2.2:8081/api | shifts only | tylko zmiany | лише зміни
  docs/engine.md docs/contracts.md: min(day overtime, 120) | overtime_beyond_two_hours | first-2h | overtimeFirst2hPercent | overtimeBeyondPercent
  docs/ROADMAP.md: blueprint, not implemented | not implemented | axum 0.8
  docs/BUILD.md: bare ` gradle assembleRelease` / ` gradle assembleDebug`
  docs/HANDOFF-auth.md: shifts only (settings/additions ignored on pull) | not shipped or verified end to end | done, 24 tests | no production host
  PROGRESS.md NR<=12: a3da940
```

Guard inputs at check time: `grep -o 'rename = "[a-zA-Z0-9]*"' core/src/rules.rs` → `overtimeDayPercent`, `overtimeNightPercent`; both `app/src/main/jniLibs/{arm64-v8a,x86_64}/libgodziny_core.so` contain both strings (2/2 each). (`core/src` was being edited concurrently by fix-core; if a new wire-renamed field lands without a rebuilt `.so`, the guard will fail by design.)

## Open / notes

- **T-24 remainder** (`docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md) — blocked by the SCOPE list; see section above for exact edits and failing greps.
- **T-29** not exercised by Gradle here (instructed not to run Gradle; fix-app/verify node runs `testDebugUnitTest` + `assembleDebug` — the task-graph gate is the item to dry-run).
- **T-28** does not create `docs/RELEASE-1.3.1.md` (not in write scope); `scripts/release.sh` will refuse to publish 1.3.1 until that curated notes file exists, which is the intended behaviour.
- `docs/engine.md`, `PROGRESS.md`, `scripts/build_all.sh` were CRLF in the worktree (index LF); rewritten LF so edits are line-based — `git diff` shows content changes only (git prints "LF will be replaced by CRLF" notices, no content noise).
- No git index/stash changes, no background jobs, no temp files left (harnesses use `mktemp -d` + `trap rm -rf`).
