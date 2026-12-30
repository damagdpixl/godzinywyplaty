# Repair report — RW-9 (gw-followup-1230/repair-rw9)

- Date: 2026-12-30 · node: `gw-followup-1230/repair-rw9` · repo: `D:/Ai/projects/godzinywyplaty` (HEAD `0b71c03`, parallel parts' working-tree edits left untouched).
- Scope: `scripts/build_all.sh`, `scripts/test_build_all.sh`, `gradlew` (git index mode only), this report. No source edits elsewhere, no commit/tag/push.
- Closes review-followup RF-1 / wide-review RW-9: `gradlew` was tracked `100644` and `scripts/build_all.sh:7-8` silently fell back to a system `gradle` on a non-executable wrapper, contradicting `docs/BUILD.md:40,74`.

## Items

| item | status | files | checks | evidence |
|---|---|---|---|---|
| RW-9a — wrapper executable in git | DONE | `gradlew` (index mode) | `git ls-files -s gradlew` → `100755 1aa94a42… 0 gradlew` | `git update-index --chmod=+x gradlew` (index-only; working tree untouched, no commit). `git ls-files -s gradlew` = `100755 1aa94a4269074199e6ed2c37e8db3e0826030965 0\tgradlew`. `git status --short` shows `M  gradlew` (staged mode change). |
| RW-9b — `build_all.sh` fail-fast, no system `gradle` fallback | DONE | `scripts/build_all.sh` (lines 7-19, 59) | no `GRADLE=gradle` / `GRADLE=` assignment left; `bash -n` rc=0; guard order preserved | Old `GRADLE="${GRADLE:-$ROOT/gradlew}"; if [ ! -x "$GRADLE" ]; then GRADLE=gradle; fi` replaced by a `run_gradle` selector: `GRADLE` env set → `"$GRADLE" "$@"`; else `-x "$ROOT/gradlew"` → `"$ROOT/gradlew" "$@"`; else `-f "$ROOT/gradlew"` → `sh "$ROOT/gradlew" "$@"`; else `ERROR: …/gradlew is missing — cannot run Gradle (restore the wrapper or set GRADLE)` + `exit 1`. Invocation line is now `run_gradle assembleRelease --no-daemon -PauthBaseUrl="$AUTH_BASE_URL"`. `set -euo pipefail`, `JAVA_HOME` check, `AUTH_BASE_URL` guard, `keystore.properties` preflight, schema/`.so` guards and `-PauthBaseUrl` unchanged (`git diff` shows only the header block and the one invocation line). `grep -n 'GRADLE=gradle' scripts/build_all.sh` → no match (rc=1). |
| RW-9c — regression tests in harness | DONE | `scripts/test_build_all.sh` | `bash scripts/test_build_all.sh` → PASS (a)–(h) | Added a decoy system `gradle` to `make_root`'s `PATH` (`bin/gradle` logs `gradle-call`, builds a stub APK) so any fallback is visible in `stub.log`; `run_script` now accepts extra `ENV=value` args via `env "$@"`. New cases: **(e)** asserts no `gradle-call` on the happy path; **(f)** `gradlew` without exec bit (no shebang + `chmod 644`, so it is `! -x` on both Linux and MSYS/Windows where any `#!` file counts as executable) must still build via `sh "$ROOT/gradlew"` (`gradlew-call` logged, no `gradle-call`) — pre-fix code took the `GRADLE=gradle` branch and the decoy logged `gradle-call`, failing this case; **(g)** missing `gradlew` → rc≠0, message `gradlew is missing`, empty `stub.log` (nothing built); **(h)** `GRADLE=<alt>` override runs `alt-gradle-call`, not the wrapper. |
| RW-9d — proofs outside the harness | DONE | — | missing `AUTH_BASE_URL` exits 1 at the guard; missing `gradlew` exits 1 with the error | `JAVA_HOME=/stub/jdk17 bash scripts/build_all.sh` → `scripts/build_all.sh: line 21: AUTH_BASE_URL: set AUTH_BASE_URL to the production server base URL …`, rc=1 (no cargo/gradle run). Temp copy `.tmp/rw9-missing/scripts/build_all.sh` with no `gradlew`: `ERROR: /d/Ai/…/.tmp/rw9-missing/gradlew is missing — cannot run Gradle (restore the wrapper or set GRADLE)`, rc=1; copy and `.tmp/rw9-missing` removed afterwards. |
| RW-9e — sibling harness unaffected | DONE | — | `bash scripts/test_release.sh` → PASS (a)–(d) | untouched `release.sh` harness still passes. |

## VERIFY (raw)

```text
$ cd D:/Ai/projects/godzinywyplaty
$ git ls-files -s gradlew
100755 1aa94a4269074199e6ed2c37e8db3e0826030965 0	gradlew
$ git status --short -- gradlew scripts/build_all.sh scripts/test_build_all.sh
M  gradlew
 M scripts/build_all.sh
 M scripts/test_build_all.sh
$ grep -n 'GRADLE=gradle' scripts/build_all.sh; echo "grep-fallback-rc=$?"
grep-fallback-rc=1
$ grep -rn 'GRADLE=' scripts/build_all.sh; echo "grep-assign-rc=$?"
grep-assign-rc=1
$ bash -n scripts/*.sh; echo "bash-n-all-rc=$?"
bash-n-all-rc=0
$ bash scripts/test_build_all.sh
PASS: (a) missing keystore.properties fails before any build
PASS: (b) arm64 .so missing a schema field fails
PASS: (c) x86_64 .so missing a schema field fails
PASS: (d) empty schema field list fails instead of passing blind
PASS: (e) happy path builds, writes dist + SHA256SUMS, uses ./gradlew with -PauthBaseUrl
PASS: (f) non-executable gradlew runs through sh, never the system gradle
PASS: (g) missing gradlew fails fast before any build
PASS: (h) GRADLE env override replaces the wrapper
all build_all.sh harness checks passed
$ bash scripts/test_release.sh
PASS: (a) missing curated notes fails before publishing
PASS: (b) dirty worktree fails before publishing
PASS: (c) tag not on HEAD fails before publishing
PASS: (c2) missing tag fails before publishing
PASS: (d) happy path calls gh with --verify-tag, curated --notes-file and the 1.3.1 title
all release.sh harness checks passed
$ JAVA_HOME=/stub/jdk17 bash scripts/build_all.sh; echo "rc=$?"
scripts/build_all.sh: line 21: AUTH_BASE_URL: set AUTH_BASE_URL to the production server base URL (e.g. https://host or http://192.168.0.109:8090)
rc=1
$ mkdir -p .tmp/rw9-missing/scripts && cp scripts/build_all.sh .tmp/rw9-missing/scripts/build_all.sh
$ JAVA_HOME=/stub/jdk17 AUTH_BASE_URL=https://stub.example.test bash .tmp/rw9-missing/scripts/build_all.sh; echo "rc=$?"
ERROR: /d/Ai/projects/godzinywyplaty/.tmp/rw9-missing/gradlew is missing — cannot run Gradle (restore the wrapper or set GRADLE)
rc=1
$ rm -rf .tmp/rw9-missing
```

`git diff -- scripts/build_all.sh scripts/test_build_all.sh` changes only: the `GRADLE` header block (lines 7-19), the single `run_gradle assembleRelease …` invocation line, and the harness additions (decoy `bin/gradle`, `run_script` env passthrough, case (e) system-gradle assertion, cases (f)–(h)). `set -euo pipefail`, `JAVA_HOME` check, `AUTH_BASE_URL` guard, `keystore.properties` preflight, schema/`.so` guards and `-PauthBaseUrl` are untouched in behaviour.

## Files written by this node

- `scripts/build_all.sh`
- `scripts/test_build_all.sh`
- `gradlew` — git index mode only (`100644` → `100755`), no content change
- `docs/audit-2026-12-29/repair-rw9.md` (this file)

## Open / notes

- Not committed, tagged or pushed (per scope); the only index change is the `gradlew` mode bit, staged but uncommitted.
- On this Windows/MSYS host `chmod -x` does not clear the executable bit for a file with a `#!` shebang (any shebang script counts as executable under MSYS), so case (f) drops the shebang and sets mode `0644` to reach the `! -x` branch; on Linux the same setup is genuinely non-executable. Both hosts therefore exercise the `sh "$ROOT/gradlew"` path.
- Working tree `gradlew` stays as-is on Windows (`-rwxr-xr-x` via MSYS); a Linux/macOS clone will check it out as executable now that the index mode is `100755`.
- `docs/BUILD.md` already promised "uses the committed wrapper (`./gradlew`) by default"; no doc edit was needed.
- No remaining open item for RW-9 / RF-1.
