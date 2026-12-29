# Build / release / config / docs audit — 2026-12-29

Scope (read-only): `scripts/build_all.sh`, `scripts/release.sh`, `app/build.gradle`, `build.gradle`,
`settings.gradle`, `gradle.properties`, `gradle/wrapper/*`, `app/proguard-rules.pro`,
`app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `.gitignore`,
`README.md`, `README.pl.md`, `README.uk.md`, `docs/BUILD.md`, `docs/ROADMAP.md`,
`docs/RELEASE-1.3.0.md`, `docs/contracts.md`, `docs/engine.md`, `HANDOFF-miniapp-to-apk.md`,
`PROGRESS.md`, plus `server/README.md` and cross-checks against code, `dist/`, git and GitHub releases.

Repo state at audit: branch `master`, HEAD `6d573b5` ("docs: release-path hardening + the MSVC
linker limit on this PC"), workspace clean, `core.autocrlf=true`, no `.gitattributes`.

Commands used: read-only file reads, `bash -n`, `git` read-only (`log`, `show`, `ls-files`, `tag`,
`merge-base`, `cat-file`, `check-ignore`, `ls-files --eol`), `gh release list/view`, `gh api` read-only,
`unzip -l/-p` + Python ELF parsing. No source edits, no commits.

## Summary

| id | sev | status | file:line | title |
|----|-----|--------|-----------|-------|
| BD-1 | S2 | VERIFIED | README.md:89-92 (also README.pl.md:88-91, README.uk.md:87-90) | READMEs still say the app ships the emulator host `http://10.0.2.2:8081/api/v1` and "no production host"; 1.3.1 APK actually has `https://godziny.nazarii.space` |
| BD-2 | S2 | VERIFIED | scripts/release.sh:21 + remote tag | GitHub tag `v1.3.1` points at commit `01612da` (versionCode 6 / versionName 1.3.0); release commit `545de34` is not in the tag |
| BD-3 | S2 | VERIFIED | server/README.md:94-96 (and :5) | server README says the app is compiled with `http://10.0.2.2:8081/api/v1` and a proxy must strip `/api/v1`; 1.3.1 nearly uses root paths on the public host; "no production host" stale |
| BD-4 | S3 | VERIFIED | server/README.md:10 | says `sqlx` 0.7, `server/Cargo.toml:9` is sqlx 0.8 |
| BD-5 | S2 | VERIFIED | README.pl.md:69-71, README.uk.md:69-71 | PL/UK READMEs say sync copies only shifts; EN README:70-72 and SyncEngine.kt:90-105 sync shifts + settings + additions |
| BD-6 | S2 | VERIFIED | docs/engine.md:33-34,39,98-101 | engine doc still documents the removed 1.2.0 "first 2 h / beyond" overtime rule and a test that does not exist; contradicts code and the same file's §Overtime model (lines 133-144) |
| BD-7 | S2 | VERIFIED | docs/BUILD.md:35,58-64 | documented release command `gradle assembleRelease` omits the now-required `-PauthBaseUrl` (fails by design) and §4 never mentions `AUTH_BASE_URL`; docs/script use system `gradle`, not committed `./gradlew` |
| BD-8 | S2 | VERIFIED (code inspection) | app/build.gradle:19-26 | release-auth gate only checks task names containing `release` (`build`/`assemble`/`bundle` bypass it) and accepts an empty `-PauthBaseUrl=` |
| BD-9 | S3 | VERIFIED | dist/SHA256SUMS:1-4 | `dist/SHA256SUMS` is from 2026-11-29: lists 1.3.0 and older APKs, no 1.3.1 and no `.so`; cannot verify the published 1.3.1 asset |
| BD-10 | S3 | VERIFIED | core/.cargo/config.toml:2-3,7-8,12-13 | tracked file hardcodes `C:/Users/Admin/AppData/Local/Android/Sdk/ndk/26.3.11579264/...` — breaks builds on other machines/CI and leaks the local username in a public repo |
| BD-11 | S3 | VERIFIED | docs/contracts.md:34-35,97,127 | contract drift: `NativeCalc` package wrong, old request field names, fixture says overtime "one day" while fixture has two 10 h days |
| BD-12 | S3 | VERIFIED | docs/ROADMAP.md:8-11,36; README.md:112-113 (PL:111-112, UK:110-111) | roadmap still says 1.1 next / 1.2 planned / accounts "2.0 blueprint, not implemented"; 1.1–1.3 shipped and accounts are live |
| BD-13 | S3 | VERIFIED | HANDOFF-miniapp-to-apk.md:5-6,17-19,25,111-112 | stale handoff (git-ignored/untracked): says accounts/server "not built", HEAD `c05753e`, release v1.1.0, 24 Rust / 7 Kotlin tests (actual 25 / 41) |
| BD-14 | S3 | VERIFIED | scripts/release.sh:14,21 | release.sh publishes minimal self-generated notes to `dist/RELEASE-v$VERSION.md`, ignoring curated `docs/RELEASE-<version>.md`; no `--verify-tag`, no clean-tree/signing check, title convention differs; no `docs/RELEASE-1.3.1.md` |
| BD-15 | S3 | VERIFIED | scripts/build_all.sh:7,27-32,37-39 | no upfront `keystore.properties` check (unsigned build fails late at `cp app-release.apk`); stale-`.so` guard checks arm64 only and silently passes if no rename fields are found; script ignores committed `./gradlew` |
| BD-16 | S3 | VERIFIED | PROGRESS.md:8 | frontmatter `commit: "a3da940 ... (this commit)"` is not HEAD (`6d573b5`); `task`/`status: active` also stale |
| BD-17 | S3 | BY DESIGN (recorded) | app/src/main/res/xml/network_security_config.xml:8 | release config permits cleartext to `192.168.0.109` (owner decision PROGRESS.md:34); note for hardening, not a bug |

## Verification commands and raw results

### `bash -n` on scripts

```
$ bash -n scripts/build_all.sh ; echo $?
0
$ bash -n scripts/release.sh ; echo $?
0
```

Working-copy EOL check (`git ls-files --eol scripts/build_all.sh scripts/release.sh`):

```
i/lf    w/crlf  attr/    scripts/build_all.sh
i/lf    w/lf    attr/    scripts/release.sh
```

`scripts/build_all.sh` is LF in the git index but CRLF in the Windows worktree because
`git config core.autocrlf` = `true` and there is no `.gitattributes`. Linux/macOS clones get LF, and
git-bash on this host executed CRLF `set -euo pipefail` with rc 0 in an isolated probe, so this is a
hygiene note, not a confirmed runtime bug (see "Checked clean / non-issues").

### GitHub releases (`damagdpixl/godzinywyplaty`)

`gh release list -R damagdpixl/godzinywyplaty`:

```
v1.3.1  Latest  2026-12-18T07:10:09Z
v1.3.0          2026-11-29T03:11:40Z
v1.2.1          2026-11-29T01:43:11Z
v1.2.0          2026-11-29T01:17:05Z
v1.1.0          2026-11-28T23:52:20Z
```

`gh release view v1.3.1 -R damagdpixl/godzinywyplaty --json tagName,name,assets`:
`tagName=v1.3.1`, `name="GodzinyWyplaty 1.3.1 — fixed payslip core + public accounts host"`, one asset
`godzinywyplaty-1.3.1.apk` size `16229290`, digest
`sha256:bacc2cbe1fa3ce119c0de59167e6f58289ab83aa2f1212eb771e2744db12ddec`.

`gh release view v1.3.0 ...`: asset `godzinywyplaty-1.3.0.apk` size `16228690`, digest
`sha256:de605f441d83032689dec86b1810ce9afd99e0cca81cebb10f753398aad37159`; body equals
`docs/RELEASE-1.3.0.md` content.

Tag refs (local `git rev-parse` and `gh api repos/.../git/ref/tags/v1.3.1`):
`refs/tags/v1.3.1` → `01612daaac58fa07f67f9bd07f5aab46fdc73387` (type `commit`), release
`target_commitish=master`, `published_at=2026-12-18T07:10:09Z`. Tag commit date `2026-12-17 11:07:43 +0100`.
`git merge-base --is-ancestor 545de34 v1.3.1` → rc 1 (not an ancestor).

### `dist/` vs version

```
$ sha256sum dist/godzinywyplaty-1.3.1.apk dist/godzinywyplaty-1.3.0.apk
bacc2cbe1fa3ce119c0de59167e6f58289ab83aa2f1212eb771e2744db12ddec *dist/godzinywyplaty-1.3.1.apk
de605f441d83032689dec86b1810ce9afd99e0cca81cebb10f753398aad37159 *dist/godzinywyplaty-1.3.0.apk

$ ls -la dist/
godzinywyplaty-1.1.0.apk ... godzinywyplaty-1.2.0.apk ... godzinywyplaty-1.2.1.apk
godzinywyplaty-1.3.0.apk ... godzinywyplaty-1.3.0-homelab.apk
godzinywyplaty-1.3.1.apk (16229290, Dec 18 08:08)
libgodziny_core-arm64-1.1.0.so
SHA256SUMS (Nov 29 04:11)
```

`app/build.gradle:15-16` versionCode 7 / versionName "1.3.1" matches the 1.3.1 APK and GH asset
name/size/sha.

DEX strings of `dist/godzinywyplaty-1.3.1.apk` (`unzip -p ... classes.dex | grep -aoE ...`):
`1 https://godziny.nazarii.space` — zero matches for `http://10.0.2.2:8081`, `192.168.0.109`, or `/api/v1`.

APK contents: `classes.dex`, `lib/arm64-v8a/libgodziny_core.so` (446264 bytes),
`lib/arm64-v8a/libmlkit_google_ocr_pipeline.so`. Packaged `.so`: all four `PT_LOAD` segments align
`0x4000` (16 KB), contains `Java_pl_godzinywyplaty_NativeCalc` and `overtimeDayPercent`.

## Details

### BD-1 — S2 — VERIFIED — READMEs claim emulator host / `api/v1` / no production host

Files: `README.md:89-92`, `README.pl.md:88-91`, `README.uk.md:87-90`.

Quoted (`README.md:89-92`):

> This is a development server only: the verification and reset code is printed in the `cargo run`
> output instead of being e-mailed, and the app is compiled with the emulator's dev host
> (`http://10.0.2.2:8081/api/v1`). There is no production host and no in-app server setting yet — the
> app is built with that emulator address.

Same claim in Polish (`README.pl.md:90-91`: "Nie ma hostingu produkcyjnego ani ustawienia serwera w
aplikacji — aplikacja jest zbudowana z tym adresem emulatora.") and Ukrainian (`README.uk.md:89-90`:
"Продакшн-хостингу й налаштування сервера в застосунку ще немає — застосунок зібраний із цією адресою
емулятора.").

What is wrong: the current release is 1.3.1 and its APK has `AUTH_BASE_URL=https://godziny.nazarii.space`
baked in (no `/api/v1`, not the emulator host), so the "no production host" and "compiled with
10.0.2.2:8081/api/v1" statements are false for the shipped app. The in-app server setting is still
absent (true part).

Evidence:
- `app/build.gradle:15-16` `versionCode 7` / `versionName "1.3.1"`.
- `app/build.gradle:17-26` release requires `-PauthBaseUrl`; debug-only default is
  `authBaseUrl = 'http://10.0.2.2:8081'` (no `/api/v1`).
- `unzip -p dist/godzinywyplaty-1.3.1.apk classes.dex | grep -aoE ...` → only
  `https://godziny.nazarii.space`.
- `gh release view v1.3.1` body: "`AUTH_BASE_URL` points at the public host
  `https://godziny.nazarii.space`". `PROGRESS.md:45` records the same.
- `docs/auth-contract.md:6`: "The axum routes are at the root; there is no `/api/v1` prefix."

Suggested fix: replace the paragraph in all three READMEs with the 1.3.1 reality: releases are built
with `-PauthBaseUrl=https://godziny.nazarii.space` (public host, TLS); debug builds default to
`http://10.0.2.2:8081`; there is still no in-app server setting; development codes print to the server
log. Remove the `/api/v1` reference.

### BD-2 — S2 — VERIFIED — GitHub tag `v1.3.1` does not contain the 1.3.1 source

File: `scripts/release.sh:21`, remote tag `refs/tags/v1.3.1`.

Quoted (`scripts/release.sh:21`):

> `gh release create "$TAG" "$APK" --title "GodzinyWyplaty $VERSION" --notes-file "$NOTES" --generate-notes`

What is wrong: the `v1.3.1` release tag points at commit `01612da` (2026-12-17, "fix: bug-hunt
2026-12-16 - release auth gate, calendar edit rows, notification permission"), which still has
`versionCode 6` / `versionName "1.3.0"` and the old 31-line `scripts/build_all.sh` without the
`AUTH_BASE_URL` requirement. The release commit `545de34` ("release(1.3.1): fixed payslip core + public
accounts host godziny.nazarii.space", 2026-12-18 08:12 +0100) and the version bump `4dfb2cf` are not in
the tag. The published asset (dex `https://godziny.nazarii.space`, sha `bacc2cbe…`) therefore does not
correspond to building the tagged source.

Evidence:
- `gh api repos/damagdpixl/godzinywyplaty/git/ref/tags/v1.3.1` → object sha
  `01612daaac58fa07f67f9bd07f5aab46fdc73387`, type `commit`.
- `git show v1.3.1:app/build.gradle | grep -n 'versionCode\|versionName'` → `15: versionCode 6`,
  `16: versionName "1.3.0"`.
- `git show v1.3.1:scripts/build_all.sh | grep -n 'AUTH_BASE_URL'` → no match (rc 1).
- `git merge-base --is-ancestor 545de34 v1.3.1` → rc 1.
- `gh api repos/.../releases/tags/v1.3.1` → `published_at 2026-12-18T07:10:09Z`,
  `target_commitish master`; `545de34` was authored `2026-12-18 08:12:28 +0100` (07:12:28Z), i.e.
  after publication, so gh created the tag from the then-current default-branch HEAD.
- `gh release create --help`: "If a matching git tag does not yet exist, one will automatically get
  created from the latest state of the default branch."

Suggested fix: create and push an annotated tag on the exact release commit before publishing; add
`--verify-tag` and a clean-tree/HEAD check to `scripts/release.sh`; re-point `v1.3.1` to the commit
containing `4dfb2cf` + `545de34` (and the stale-`.so` guard `65139c1`) after confirming the APK sha is
unchanged.

### BD-3 — S2 — VERIFIED — server README describes the pre-1.3.1 app URL and `/api/v1` proxy requirement

File: `server/README.md:94-96` (and `:5`).

Quoted (`server/README.md:94-96`):

> Routes are served at the root: `/health`, `/auth/*`, `/sync`. The Android app is compiled with
> `AUTH_BASE_URL = http://10.0.2.2:8081/api/v1` (`app/.../auth/AuthApi.kt`), so a reverse proxy must
> strip `/api/v1` until the two are aligned.

And `server/README.md:5`:

> build: no production host, no TLS, no mail provider.

What is wrong: 1.3.1 ships `AUTH_BASE_URL=https://godziny.nazarii.space` (root paths, no `/api/v1`), so
no `/api/v1` strip is needed; the earlier mismatch is fixed in the client build. "No production host"
is also stale: the server is published at `https://godziny.nazarii.space` via a tunnel to the homelab
(`PROGRESS.md:6,45`).

Evidence:
- `AuthApi.kt:11,51,60`: `AUTH_BASE_URL = BuildConfig.AUTH_BASE_URL`, request URL is `base + path`.
- 1.3.1 dex contains only `https://godziny.nazarii.space`; no `/api/v1`.
- `PROGRESS.md:45`: public host `godziny.nazarii.space`, `https://godziny.nazarii.space/health` →
  `{"ok":true,"db":true}`.
- `docs/auth-contract.md:6` already says routes are at the root with no `/api/v1` prefix.

Suggested fix: rewrite the "Base path" section: release 1.3.1 uses
`AUTH_BASE_URL=https://godziny.nazarii.space`; debug default `http://10.0.2.2:8081`; routes are at the
root, so the base URL must have no path prefix. Update line 3-5 to mention the public host/tunnel
(keeping "no TLS/mail provider in this server process" accurate). Note: the historical `docs/HANDOFF-auth.md:180`
and `docs/plan-auth.md:26` carry the same stale gap; outside this scope but worth the same sweep.

### BD-4 — S3 — VERIFIED — server README stack says sqlx 0.7

File: `server/README.md:10`; actual `server/Cargo.toml:9`.

Quoted (`server/README.md:10`):

> - `sqlx` 0.7 (`runtime-tokio-rustls`, Postgres, migrations run on boot)

Actual `server/Cargo.toml:9`:

> `sqlx = { version = "0.8", features = ["runtime-tokio-rustls", "postgres", "uuid", "chrono", "json", "migrate", "macros"] }`

Evidence: `PROGRESS.md:31` records "sqlx 0.7.4 -> 0.8.6 (owner-approved proper fix)"; `axum = "0.7"`
(`Cargo.toml:7`) matches the README line 9, so only sqlx is stale.

Suggested fix: change to `sqlx` 0.8.

### BD-5 — S2 — VERIFIED — PL and UK READMEs still say sync copies shifts only

Files: `README.pl.md:69-71`, `README.uk.md:69-71`.

Quoted (`README.pl.md:70-71`):

> synchronizacji. Serwer przechowuje też ustawienia i dodatki miesięczne; ta wersja synchronizuje
> tylko zmiany, ręcznie — „Synchronizuj teraz”.

Quoted (`README.uk.md:70-71`):

> синхронізації. Сервер зберігає також налаштування й місячні доповнення; ця версія синхронізує
> лише зміни, вручну — «Синхронізувати».

What is wrong: both translations say "this version syncs only shifts". The English README was corrected
(`README.md:70-72`: "this build syncs all three (shifts, settings, additions)") and the code pushes
settings and additions.

Evidence:
- `SyncEngine.kt:90-105`: `pushBody()` includes `shifts`, `settings` and `additions`.
- `SyncEngine.kt:118-131`: pull applies `settings` and `additions`.
- `PROGRESS.md:20` records the G-V2 README correction (syncs shifts + settings + additions) — applied
  to `README.md` only.

Suggested fix: mirror the English wording in `README.pl.md:69-71` and `README.uk.md:69-71`.

### BD-6 — S2 — VERIFIED — `docs/engine.md` still documents the removed 1.2.0 overtime rule

File: `docs/engine.md:33-34`, `:39`, `:98-101` (vs code `core/src/payroll.rs:147-157`,
`core/tests/fixture.rs:243-255`, and the same doc's `:133-144`).

Quoted (`docs/engine.md:33-34`):

> overtime50     = min(day overtime, 120)     per day, summed over the month
> overtime100    = day overtime - overtime50

Quoted (`docs/engine.md:39`):

> overtime bonus = Σ(each day: min(ot,120) × p_50 + (ot-120) × p_100) × rate / (60 × 10000 × 100)

Quoted (`docs/engine.md:98-101`):

> **The 4 overtime hours are 2 h on each of two days, not 4 h on one day.** Per the per-day rule a
> single 4 h overtime day is 2 h at 50 % + 2 h at 100 % = 94.50, and the fixture line is 63.00
> (4 h × 50 %). `overtime_beyond_two_hours_is_paid_at_100_percent` covers the 100 % branch: a 12 h
> day yields 2.00 h at 50 % + 2.00 h at 100 % and a 94.50 bonus.

What is wrong: since 1.2.1 the engine no longer splits overtime at 120 minutes. Overtime on an ordinary
working day is 50 % in full; overtime at night, Sunday or holiday is 100 %. A 12 h ordinary day
(06:00–18:00) pays 4 h at 50 % = 63.00, not 94.50. The test name
`overtime_beyond_two_hours_is_paid_at_100_percent` does not exist in `core/tests/fixture.rs`, and the
same file at lines 133-144 says the old rule was "replaced". Also `:65-66` still says "every overtime
chunk is at the first-2h percent".

Evidence:
- `core/src/payroll.rs:147-157`: `let (ot, ot_night) = day.overtime(DAILY_NORM_MIN, window); if
  day.holiday || day.dow == 7 { ot100_min += ot; } else { ot50_min += ot - ot_night; ot100_min +=
  ot_night; ot_bonus_num += (ot - ot_night) * ot_day_pct + ot_night * ot_night_pct; }`.
- `core/src/payroll.rs:242-243`: `overtime50` = `ot50_min`, `overtime100` = `ot100_min`.
- `core/tests/fixture.rs:243-255` `overtime_on_a_working_day_is_paid_at_50_percent`: 12 h day →
  `overtime50 = "4.00"`, `overtime100 = "0.00"`, bonus `63.00`.
- `core/payroll.rs:198`: label `L_OT_BONUS` ("Dodatek nadliczbowe 50 %") when `ot100_min == 0`, else
  `L_OT_BONUS_MIXED` ("Dodatek nadliczbowe").
- `grep -rn 'overtime_beyond_two_hours_is_paid_at_100_percent' core` → no match.

Suggested fix: rewrite the "Formulas" block (`overtime50`/`overtime100`/`overtime bonus`) and the
"Two readings" bullet 2 to the art. 151¹ model, cite `overtime_on_a_working_day_is_paid_at_50_percent`,
and move lines 133-159 up or collapse the duplicate section so there is one overtime description.

### BD-7 — S2 — VERIFIED — BUILD.md release command no longer works; `AUTH_BASE_URL` undocumented

File: `docs/BUILD.md:35`, `:58-64` (also `README.md:104-105`).

Quoted (`docs/BUILD.md:35`):

> `JAVA_HOME=/path/to/jdk17 gradle assembleRelease`

Quoted (`docs/BUILD.md:58`):

> `scripts/build_all.sh` runs the whole loop and writes:

What is wrong:
1. `gradle assembleRelease` without `-PauthBaseUrl` now fails by design: `app/build.gradle:19-24`
   throws `GradleException('Release builds require -PauthBaseUrl=<server base URL> — no production
   default (emulator 10.0.2.2 is debug-only)')`.
2. §4 never says `scripts/build_all.sh` requires `AUTH_BASE_URL` (and `JAVA_HOME`), so following the
   doc fails at `scripts/build_all.sh:6,9`. `README.md:105` also says the script produces a signed APK
   without mentioning the env var.
3. The doc and script use the system `gradle` command, while the repo now commits a Gradle 8.7 wrapper
   (`PROGRESS.md:18`). On this host's git-bash `gradle` is not on `PATH` (`gradle: command not found`),
   so the documented command fails immediately; `scripts/build_all.sh:7` defaults `GRADLE="${GRADLE:-gradle}"`.
4. `PROGRESS.md:47` records a known limit: `scripts/build_all.sh` cannot finish on this PC (MSVC
   `link.exe` host-toolchain problem); `docs/BUILD.md` does not mention that the core build may need
   another host.

Evidence: `app/build.gradle:19-26`; `scripts/build_all.sh:6,7,9`; `gradle/wrapper/gradle-wrapper.properties:3`
`gradle-8.7-bin.zip`; `PROGRESS.md:18,47`.

Suggested fix: change BUILD.md §2 to
`JAVA_HOME=... ./gradlew assembleRelease -PauthBaseUrl=https://<host>`; add a note in §4 that
`build_all.sh` requires `JAVA_HOME` and `AUTH_BASE_URL` (e.g. `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=... ./scripts/build_all.sh`); prefer `./gradlew` in docs and make `build_all.sh` default to `./gradlew` when present (e.g. `GRADLE="${GRADLE:-$ROOT/gradlew}"`). Keep the RELEASE-1.3.0 checklist as historical; add a 1.3.1 checklist if a new release doc is created.

### BD-8 — S2 — VERIFIED (code inspection) — release `-PauthBaseUrl` gate bypassable

File: `app/build.gradle:19-26`.

Quoted (`app/build.gradle:20-25`):

> ```
> if (authBaseUrl == null) {
>     def wantsRelease = gradle.startParameter.taskNames.any { it.toLowerCase().contains('release') }
>     if (wantsRelease) {
>         throw new GradleException('Release builds require -PauthBaseUrl=<server base URL> — no production default (emulator 10.0.2.2 is debug-only)')
>     }
>     authBaseUrl = 'http://10.0.2.2:8081'
> }
> ```

What is wrong:
- The gate fires only when a requested task name contains `release`. `./gradlew build`,
  `./gradlew assemble` and `./gradlew bundle` do not contain `release` yet include the release
  variant in a standard Android application project, so they build a release artifact with the
  emulator host `http://10.0.2.2:8081` baked in — the exact failure the gate was added to prevent.
- `-PauthBaseUrl=` (empty value) makes `findProperty` return `""`, which is non-null, so the build
  proceeds with an empty `AUTH_BASE_URL` (`base + path` → invalid URL at runtime).
- No scheme validation: plain `http://` is accepted for a release build with no warning.

Evidence: quoted lines above; `AuthApi.kt:60` concatenates `base + path` (empty base yields relative
URL). Task-graph behaviour (`build` → `assemble` → release variant) is standard AGP 8.5 behaviour; the
gate logic itself is plainly visible in lines 20-25.

Suggested fix: move the default out of `defaultConfig` into per-build-type config — in `buildTypes.debug`
set `buildConfigField "String", "AUTH_BASE_URL", "\"http://10.0.2.2:8081\""`; in `buildTypes.release`
require `project.hasProperty('authBaseUrl') && project.property('authBaseUrl').toString().trim()` and
throw otherwise. That removes any dependence on task-name heuristics and rejects blank values.

### BD-9 — S3 — VERIFIED — `dist/SHA256SUMS` does not cover 1.3.1

File: `dist/SHA256SUMS:1-4`.

Quoted (`dist/SHA256SUMS:1`):

> `de605f441d83032689dec86b1810ce9afd99e0cca81cebb10f753398aad37159 *godzinywyplaty-1.3.0.apk`

The file has four APK lines (1.3.0, 1.2.1, 1.2.0, 1.1.0) and no `.so`; it was last modified
2026-11-29 04:11, while `dist/godzinywyplaty-1.3.1.apk` was built 2026-12-18 08:08 with sha
`bacc2cbe…`. The 1.3.1 release was built/published while `build_all.sh` could not finish on this PC
(`PROGRESS.md:47`), so the checksum file was never regenerated.

Suggested fix: regenerate with the 1.3.1 artifacts, e.g.
`cd dist && sha256sum godzinywyplaty-1.3.1.apk libgodziny_core-arm64-1.3.1.so > SHA256SUMS` (copy the
current arm64 `.so` to that name first if the checklist requires the `.so` entry), and remove or
ignore the stray 1.1.0 `.so` / homelab APK if they are not meant to be kept. (dist/ is git-ignored, so
this is a local-artifact finding.)

### BD-10 — S3 — VERIFIED — tracked `.cargo/config.toml` hardcodes `C:/Users/Admin/...` NDK paths

File: `core/.cargo/config.toml:2-3`, `:7-8`, `:12-13` (tracked: `git ls-files` lists
`core/.cargo/config.toml`).

Quoted (`core/.cargo/config.toml:2-3`):

> ```
> ar = "C:/Users/Admin/AppData/Local/Android/Sdk/ndk/26.3.11579264/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-ar.exe"
> linker = "C:/Users/Admin/AppData/Local/Android/Sdk/ndk/26.3.11579264/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
> ```

What is wrong: any clone on another machine/user/CI has no such NDK path, so
`cargo build --target aarch64-linux-android` fails; the file also embeds the local Windows username
`Admin` in a public repository, contradicting `HANDOFF-miniapp-to-apk.md:65-66` ("no usernames in
paths, no internal host names"). `docs/BUILD.md:24-25` describes this file without saying it is
machine-specific.

Suggested fix: keep a checked-in template (or use env vars / `clang` from `PATH` with the NDK toolchain
dir documented), and have the build doc instruct each host to set `AR`/`CC_aarch64_linux_android`
or generate an untracked `.cargo/config.toml`; or use relative `$ANDROID_NDK_HOME` expansion via a
small wrapper script (Cargo config does not expand env vars in `linker`, so a generated untracked
override + tracked `config.toml.example` is the cleanest).

### BD-11 — S3 — VERIFIED — `docs/contracts.md` drift (NativeCalc package, field names, fixture wording)

File: `docs/contracts.md:34-35`, `:97`, `:127`.

Quoted (`docs/contracts.md:127`):

> | `pl.godzinywyplaty.core` | parent | `NativeCalc`, `Money`, `MonthRequest`, `MonthResult` parsers |

Actual: `app/src/main/java/pl/godzinywyplaty/NativeCalc.kt:1-4` is `package pl.godzinywyplaty` /
`object NativeCalc`; `app/proguard-rules.pro:2` also uses `pl.godzinywyplaty.NativeCalc`. A JNI
lookup or ProGuard rule written from the contract's package would fail.

Quoted (`docs/contracts.md:34-35`):

> `"overtimeFirst2hPercent": "50",`
> `"overtimeBeyondPercent": "100",`

Actual (`core/src/rules.rs:26-30`): canonical names are `overtimeDayPercent` / `overtimeNightPercent`
with the old names kept as `alias`, so old payloads still parse but the contract shows obsolete names.

Quoted (`docs/contracts.md:97`):

> October 2026, UoP, under 26, rate 31.50, minimum 27.3073, 144 h worked, 4 h overtime at 50 % (one day),

Actual: `core/tests/fixture.rs:37,41` has two 10 h days (2026-10-15 and 2026-10-20) = 2 h overtime each;
`docs/engine.md:70-72` says "two 10 h days (2 h overtime each)". "One day" contradicts the fixture and
under the old rule would not produce 63.00.

Suggested fix: update the package table (`pl.godzinywyplaty` for `NativeCalc`, `pl.godzinywyplaty.core`
for `Models`/`MonthRequest`), rename the two request fields, and change "(one day)" to "(two days,
2 h each)".

### BD-12 — S3 — VERIFIED — `docs/ROADMAP.md` and README roadmap lines frozen at pre-1.1 state

File: `docs/ROADMAP.md:8-11`, `:36`; `README.md:112-113`; `README.pl.md:111-112`; `README.uk.md:110-111`.

Quoted (`docs/ROADMAP.md:8-11`):

> | **1.0** | shift log, PL pay rules, payslip check, widget, reminder, 4 languages | shipped |
> | **1.1** | motion & polish | next |
> | **1.2** | more pay rules, export | planned |
> | **2.0** | optional accounts + sync (blueprint below) | design only |

Quoted (`docs/ROADMAP.md:36`):

> ## 2.0 — accounts and sync (blueprint, not implemented)

What is wrong: `gh release list` shows v1.1.0, v1.2.0, v1.2.1, v1.3.0, v1.3.1 shipped; accounts/sync
are implemented in `server/` (`server/src/auth/`, `server/src/sync/`) and shipped in 1.3.0. The state
column and "not implemented" heading are false. `README.md:112-113` calls v1.3 "optional accounts with
a self-hosted server (development build)" (PL/UK lines same), also stale given the public host.

Minor inconsistency: `docs/ROADMAP.md:116` says "axum 0.8" while `server/Cargo.toml:7` uses `axum = "0.7"`.

Suggested fix: update the status table to 1.0–1.3 shipped (with 1.3 = optional accounts/sync, public
host), rename the 2.0 section to "implemented in 1.3.0 — reference blueprint" (or keep as historical
design), align axum version, and update the roadmap sentence in the three READMEs.

### BD-13 — S3 — VERIFIED — `HANDOFF-miniapp-to-apk.md` is stale (accounts claimed missing)

File: `HANDOFF-miniapp-to-apk.md:5-6`, `:17-19`, `:25`, `:111-112`. Untracked and git-ignored
(`git check-ignore -v` → `.gitignore:18:HANDOFF-*.md`).

Quoted (`HANDOFF-miniapp-to-apk.md:5-6`):

> (`godzinywyplaty`). **Also: the account system is NOT built — email + password login and registration
> must be implemented** (see §6).

Quoted (`HANDOFF-miniapp-to-apk.md:111-112`):

> **Status: not implemented.** The app has no login, no registration, no server.

Actual: accounts + sync + server shipped in 1.3.0/1.3.1 (`server/src/auth/`, `server/src/sync/`,
`gh release list` v1.3.1); the file's `HEAD c05753e` / `release v1.1.0` / `24 Rust tests, 7 Kotlin
unit tests` are from the 1.1.0 era. Current counts: core `#[test]` = 25, Kotlin `@Test` = 41.

Suggested fix: mark the file as a historical 1.1.0 handoff (or update HEAD/release, §6 status, and test
counts) before another agent reuses it for a port; the porting lessons in §3 remain valid.

### BD-14 — S3 — VERIFIED — `release.sh` notes/title/tag handling does not match the curated release convention

File: `scripts/release.sh:14`, `:21`.

Quoted (`scripts/release.sh:14`):

> `NOTES="$ROOT/dist/RELEASE-$TAG.md"`

Quoted (`scripts/release.sh:15-19`): the notes file only contains "Signed arm64-v8a APK, versionCode N."
plus a SHA-256 line.

What is wrong: the repo's published releases use curated notes files — v1.3.0 body equals
`docs/RELEASE-1.3.0.md` (its checklist line 55 publishes with `--notes-file docs/RELEASE-1.3.0.md`), and
the v1.3.1 GitHub body has hand-written "What changed in 1.3.1 / Verified" bullets that
`release.sh` cannot produce. Running `release.sh` today would create `dist/RELEASE-v1.3.1.md` (note the
leading `v`, unlike `docs/RELEASE-1.3.0.md`) with minimal notes and a different title
("GodzinyWyplaty 1.3.1" vs the actual "GodzinyWyplaty 1.3.1 — fixed payslip core + public accounts
host"). It also has no preflight checks: APK signature, clean worktree, tag existence (`--verify-tag`,
see BD-2), and no `docs/RELEASE-<version>.md` requirement. `docs/RELEASE-1.3.1.md` does not exist.

Note: the combination `--notes-file` + `--generate-notes` is not itself a bug in practice — the
published v1.3.1 body ends with the auto-generated "**Full Changelog**: …compare/v1.3.0...v1.3.1",
so gh accepted it — but the generated notes still lack the curated content.

Suggested fix: in `release.sh`, prefer `docs/RELEASE-$VERSION.md` if present (fail with a clear message
if missing), title `"GodzinyWyplaty $VERSION"` consistently or read title from the notes heading,
verify `apksigner verify` on the APK, refuse a dirty worktree, and pass `--verify-tag` after pushing
the tag on the release commit. Add `docs/RELEASE-1.3.1.md` capturing the already-published 1.3.1 body
for the record.

### BD-15 — S3 — VERIFIED — `build_all.sh` preflight/guard gaps

File: `scripts/build_all.sh:7`, `:27-32`, `:37-39`.

Quoted (`scripts/build_all.sh:37`):

> `cp app/build/outputs/apk/release/app-release.apk "dist/godzinywyplaty-$VERSION.apk"`

Quoted (`scripts/build_all.sh:27-28`):

> `for field in $(grep -o 'rename = "[a-zA-Z0-9]*"' "$ROOT/core/src/rules.rs" | sed 's/.*"\(.*\)"/\1/'); do`
> `  if ! grep -qa "$field" "$SO"; then`

Issues:
1. No upfront `keystore.properties` check. Without it, `app/build.gradle:63-65` leaves the release
   unsigned, AGP emits `app-release-unsigned.apk`, and the script fails late at line 37 with a
   confusing `cp: cannot stat ... app-release.apk` after a full build. The script header promises a
   "signed release APK".
2. The stale-`.so` guard only checks `app/src/main/jniLibs/arm64-v8a/libgodziny_core.so`; the x86_64
   `.so` used by emulator debug builds is never checked. It also silently passes if the `grep` yields
   zero rename fields (`rules.rs` changed shape) and prints "does not contain the core field" if the
   `.so` is missing. (It is also redundant in the normal `build_all.sh` flow because both `.so` files
   are rebuilt immediately above.)
3. Line 7 defaults to `gradle`, ignoring the committed `./gradlew` wrapper (see BD-7).

Suggested fix: fail fast if `keystore.properties` or the keystore file is missing; loop the guard over
both `.so` files (`arm64-v8a` and `x86_64`) and fail if the extracted field list is empty or the file
is missing; default `GRADLE` to `$ROOT/gradlew` when executable.

### BD-16 — S3 — VERIFIED — `PROGRESS.md` frontmatter pins a non-HEAD commit

File: `PROGRESS.md:8` (and `:3-5`).

Quoted (`PROGRESS.md:8`):

> commit: "a3da940 deploy(gw-server): homelab stack + release APK against 192.168.0.109:8090 (this commit)"

Actual HEAD is `6d573b5`; `a3da940` exists and is an ancestor of HEAD (`git cat-file -t a3da940` →
commit; `git merge-base --is-ancestor a3da940 HEAD` → rc 0), dated 2026-12-18 (deploy), after which
`4dfb2cf`, `545de34`, `65139c1`, `6d573b5` landed. The frontmatter is a snapshot, while the log is
append-only, so "this commit" is misleading. `task: 1.3.0 accounts/sync…` / `status: active` also
lag the released 1.3.1 state.

Suggested fix: update frontmatter to HEAD (or drop the `commit` field and rely on git), set `task` to
the current bug-hunt audit, or state explicitly that frontmatter is updated on session end.

### BD-17 — S3 — BY DESIGN (recorded, not a bug) — release APK permits cleartext to `192.168.0.109`

File: `app/src/main/res/xml/network_security_config.xml:5-9`, especially line 8:

> `<domain includeSubdomains="false">192.168.0.109</domain>`

The comment says cleartext is allowed for the emulator dev host and the operator's homelab and
`PROGRESS.md:34` records the owner decision to allow LAN cleartext for the homelab URL. The same
release config is packaged in 1.3.1, so the shipped APK still permits cleartext HTTP to that single
private IP even though 1.3.1's baked host is HTTPS. `docs/RELEASE-1.3.0.md:33-34` (published v1.3.0
body) says cleartext is allowed only to `10.0.2.2` and `localhost`, which was true for 1.3.0's config at
the time. Recorded as intentional; consider a debug-only network-security config or removing the LAN
domain once the homelab address is no longer needed.

## Checked clean / non-issues

- **`bash -n`**: `scripts/build_all.sh` exit 0, `scripts/release.sh` exit 0 (both recorded above).
- **`scripts/build_all.sh` CRLF worktree**: index is LF (`git ls-files --eol`: `i/lf w/crlf`), caused by
  `core.autocrlf=true` without `.gitattributes`; Linux clones get LF, and git-bash on this host ran
  CRLF `set -euo pipefail` with rc 0. Hygiene only: a `.gitattributes` with `*.sh text eol=lf` would
  remove the inconsistency; not a confirmed runtime bug.
- **`scripts/build_all.sh` `AUTH_BASE_URL` guard**: the script does require it (`:9`) and passes
  `-PauthBaseUrl="$AUTH_BASE_URL"` (`:33`); version extraction (`:10`) matches `app/build.gradle:16`.
  The `if ! grep -qa` guard logic block/exit (99) is sound for the current two rename fields.
- **`scripts/release.sh` syntax/paths**: `set -euo pipefail`, missing-APK check (`:10`), `gh` check
  (`:11`), sha extraction (`:13`), `--notes-file` + `--generate-notes` accepted by gh (v1.3.1 body has
  the generated Full Changelog), tag `v$VERSION` matches the `v1.3.x` naming.
- **Gradle wrapper complete**: `gradlew` (POSIX script, LF), `gradlew.bat` (CRLF), tracked
  `gradle/wrapper/gradle-wrapper.jar` (43,453 bytes, valid zip), `gradle-wrapper.properties`:
  `distributionUrl=gradle-8.7-bin.zip`, `validateDistributionUrl=true`; AGP 8.5.2 (`build.gradle:3`)
  works with Gradle 8.7; Kotlin 1.9.24 + Compose compiler 1.5.14 are a matching pair, Compose BOM
  2024.06.00.
- **`build.gradle` / `settings.gradle` / `gradle.properties`**: plugin versions pinned, repos
  `google()`/`mavenCentral()` with `FAIL_ON_PROJECT_REPOS`, `android.useAndroidX=true`,
  `nonTransitiveRClass=true`, UTF-8, `-Xmx3g`. No issues found.
- **ProGuard**: `app/proguard-rules.pro:2` keeps `pl.godzinywyplaty.NativeCalc`, which matches
  `NativeCalc.kt:1-4`; the packaged 1.3.1 `.so` contains `Java_pl_godzinywyplaty_NativeCalc`.
- **AndroidManifest**: all referenced classes exist — `ReminderReceiver`, `BootReceiver`
  (`notify/Reminder.kt:57,83`), `MonthWidget` (`widget/MonthWidget.kt:23`); all referenced resources
  exist (`locales_config.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `widget_info.xml`);
  4 locales (pl/en/uk/ru) match README's "Four languages"; `POST_NOTIFICATIONS` and `INTERNET` are
  declared; backup exclusion `gw_auth.xml` matches `TokenStore.kt:31`
  (`getSharedPreferences("gw_auth", …)`).
- **`network_security_config.xml`**: only the three intended cleartext domains; no `cleartextTrafficPermitted` at base-config level; prod HTTPS host unaffected.
- **`.gitignore`**: `keystore.properties`, `*.jks`, `local.properties`, `dist/`, `.tmp/`,
  `docs/council/`, `HANDOFF-*.md` are ignored (`git check-ignore -v` confirmed each);
  `docs/HANDOFF-auth.md` is tracked via the `!docs/HANDOFF-auth.md` negation;
  `docs/audit-2026-12-29/` is not ignored; `git log --all -- keystore.properties keystore/ '*.jks'`
  is empty (no secret ever committed).
- **Version/asset consistency**: `app/build.gradle:15-16` versionCode 7 / 1.3.1 ↔
  `dist/godzinywyplaty-1.3.1.apk` (16,229,290 bytes) ↔ GitHub v1.3.1 asset (same name, size, sha
  `bacc2cbe…`); GitHub v1.3.0 asset sha `de605f44…` matches local `dist/godzinywyplaty-1.3.0.apk`.
- **16 KB pages and ABIs**: packaged 1.3.1 `libgodziny_core.so` has four `PT_LOAD` segments aligned
  `0x4000`; APK contains only `lib/arm64-v8a/*` (matches README "APK is arm64-v8a" and release
  `abiFilters 'arm64-v8a'`); `-PallAbis` branch in `app/build.gradle:62` matches `docs/BUILD.md:40`.
- **README links/assets**: all relative links in `README*.md`, `docs/BUILD.md`, `docs/ROADMAP.md`,
  `docs/engine.md`, `docs/contracts.md`, `docs/RELEASE-1.3.0.md`, `server/README.md` resolve;
  `docs/screenshots/home.png`, `month.png`, `payslip.png` exist and are tracked.
- **`server/README.md` counts and layout**: test claims "20 tests: 16 integration and 4 unit" match
  exact `#[sqlx::test]`/`#[tokio::test]`/`#[test]` counts — auth.rs 6, sync.rs 9, health.rs 1 = 16
  integration; tokens.rs 3 + ratelimit.rs 1 = 4 unit; migrations `0001_auth.sql`, `0002_sync.sql` and
  tests files exist; `dev_mail()` exists at `server/src/auth/handlers.rs:622`; routes are at the root
  as documented; `PUBLIC_BASE_URL` is read into `Config` (`config.rs:20`) and not used elsewhere, so
  "reserved" is accurate.
- **`docs/RELEASE-1.3.0.md`**: historical 1.3.0 notes; its dev-host statements were accurate for that
  release and its GitHub body matches the file content, so not flagged as stale (only the checklist
  command `gradle assembleRelease` at :51 predates the 1.3.1 gate — cross-ref BD-7).
- **README claims cross-checked**: "Four languages" ↔ locales_config + values-*; "The APK is
  arm64-v8a" ↔ APK contents; "JDK 17, Gradle 8.7, SDK 34, NDK 26.3" ↔ `docs/BUILD.md:5-11` and
  `app/build.gradle:8-9`; "signed with a personal keystore not in the repository" ↔ `keystore/` is
  git-ignored, keystore never in git history.

## Handoff notes / open items

- Report written read-only; no source files modified, no commits made.
- Highest-impact items for the fix pass: **BD-2** (wrong tag on published v1.3.1 — release provenance),
  **BD-1/BD-3** (public docs describe the app as emulator-only in 1.3.1), **BD-6** (engine doc gives
  the wrong overtime formula), **BD-7** (BUILD.md release command fails by design), **BD-8** (release
  URL gate bypass), **BD-5** (PL/UK README sync scope), **BD-4** (sqlx version).
- Not checked: no Gradle/cargo/emulator run was performed in this audit (read-only + `bash -n` scope);
  claims about `./gradlew build` variant graph and Gradle empty-property semantics are code-inspection
  findings, marked accordingly. Tag-vs-HEAD on GitHub was verified via `gh api` read-only.
