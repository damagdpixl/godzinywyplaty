# Repair report — docs (gw-bughunt-1229/repair-docs)

- Date: 2026-12-30 · harness: hermes · repo: `D:/Ai/projects/godzinywyplaty` (base HEAD `6d573b5` + parallel parts' uncommitted edits).
- Scope: documentation only — no code edits, no git commit / checkout / reset / stash / add.
- Closes the two open S2 findings left after verify: RD-1/RW-1 (T-24 partial) and RW-2, plus the doc-drift items RW-3, RW-4, RW-10 and the PROGRESS log line.

## Items

| item | status | files | evidence |
|---|---|---|---|
| T-24 — auth-contract sync block | DONE | `docs/auth-contract.md` | old `### Sync (phase 4, not v1)` / `GET /sync?since=<iso>` / ISO `updatedAt` / `applied: n` block replaced by a `docs/sync-contract.md` pointer (`server_seq` cursor, id arrays `applied`/`conflicts`, ms `updatedAt`, `next`, `settings`, `additions`); `grep -c 'since=<iso>' docs/auth-contract.md` = 0, `grep -c 'sync-contract.md' docs/auth-contract.md` = 2 |
| T-24 — 60 s refresh grace | DONE | `docs/auth-contract.md` | `grep -c '60 s' docs/auth-contract.md` = 1; rule: rotated token replayed within 60 s while an unexpired live successor exists → `200` fresh rotated pair, otherwise `401 token_invalid` + whole family revoked; unrotated expired → `401 token_expired` (matches `server/src/auth/handlers.rs:324-351`, `tokens.rs:15` `REFRESH_GRACE_SECS = 60`) |
| T-24 — verify/reset token wording | DONE | `docs/auth-contract.md` | `{"token": "<email>:<code>"}` in both `POST /auth/verify` and `POST /auth/reset/confirm`; verify idempotent only for the same code (wrong code on verified address → `401 token_invalid`); reset single-use, marks address verified; `opaque` now appears only for the refresh token (correct) |
| T-24 — sync Push error codes | DONE | `docs/sync-contract.md` | `grep -c 'too_many_shifts' docs/sync-contract.md` = 1, `grep -c 'too_many_additions' docs/sync-contract.md` = 1; both `400` rules added to Push (matches `server/src/error.rs:52-53`, `sync/handlers.rs:111-116`) |
| T-24 — plan-auth rows 21/23/26 | DONE | `docs/plan-auth.md` | row 21 reset sends `<email>:<code>` (done); row 23 sync sends+applies settings & month additions (done); row 26 public host `https://godziny.nazarii.space` + TLS via Cloudflare tunnel live (done); `grep -ci 'emulator dev host' docs/plan-auth.md` = 0; status heading → 2026-12-30; DoD log command → `GW_DEV_MODE=1 cargo run` |
| T-24 grep chain | DONE | all above | `T24_CHAIN_RC=0` (run below) |
| RW-2 — README quickstart after T-18 | DONE | `README.md`, `README.pl.md`, `README.uk.md` | `cargo run` → `GW_DEV_MODE=1 cargo run` in the quickstart and log sentence of all three; note added that `GW_DEV_MODE=1` allows the dev default `JWT_SECRET`, otherwise `JWT_SECRET` must be a random value ≥32 chars (same as `server/README.md`) |
| RW-4 — README PPK claim | DONE | `README.md`, `README.pl.md`, `README.uk.md` | PPK removed from the computed "Polish pay rules" bullet; each README's "does not do" section now says PPK is not calculated yet and the payroll returns `ppk` 0.00 (`core/src/payroll.rs:259`) |
| RW-3 / doc drift — engine + contracts | DONE | `docs/engine.md`, `docs/contracts.md` | `nightBase` is `"own"` or legacy `"rate"` → own rate, anything else (incl. `"minimum"`, missing) → `minRate` (`core/src/rules.rs:61`); `breakMin` trimmed off the tail of the last segment, spilling backwards into earlier segments (clamped at 0), worked/night/overtime computed from the normalised segments (`core/src/schedule.rs:31-60`); validation limits recorded: `dow` 1..=7, `breakMin >= 0`, non-negative money amounts, percents 0..=100, night window 0..=1440; Kotlin does not send `breakMin` on days |
| RW-10 — HANDOFF-auth §3 sync rows | DONE | `docs/HANDOFF-auth.md` | `GET /sync?since=<server_seq>` and `PUT /sync {shifts, settings, additions}` → id arrays, pointer to `docs/sync-contract.md`; no `since=<iso>` left in §3 |
| PROGRESS log line | DONE | `PROGRESS.md` | one line appended: `- 2026-12-30 [hermes] DOCS — audit repair (T-24 remainder + RW-2 + doc drift): ... Evidence: T-24 grep chain rc=0, docs/audit-2026-12-29/repair-docs.md.` |

## VERIFY (raw)

```text
$ cd D:/Ai/projects/godzinywyplaty
$ grep -c 'since=<iso>' docs/auth-contract.md
0
$ grep -c '60 s' docs/auth-contract.md
1
$ grep -c 'too_many_shifts' docs/sync-contract.md
1
$ grep -c 'too_many_additions' docs/sync-contract.md
1
$ grep -c 'sync-contract.md' docs/auth-contract.md
2
$ grep -ci 'emulator dev host' docs/plan-auth.md
0
$ grep -n 'cargo run' README.md README.pl.md README.uk.md
README.md:87:GW_DEV_MODE=1 cargo run
README.md:91:Verification and reset codes are printed in the `GW_DEV_MODE=1 cargo run` output instead of being
README.pl.md:87:GW_DEV_MODE=1 cargo run
README.pl.md:91:Kod weryfikacji i resetu wypisuje się w konsoli `GW_DEV_MODE=1 cargo run` zamiast przychodzić e-mailem.
README.uk.md:86:GW_DEV_MODE=1 cargo run
README.uk.md:90:Код підтвердження й скидання друкується в консолі `GW_DEV_MODE=1 cargo run`, а не надходить поштою.
$ grep -n 'nightBase' docs/engine.md docs/contracts.md
docs/engine.md:67:`nightRate` is `rate` when the wire field `nightBase` is `"own"` (the stored value for the "Własna"
docs/contracts.md:30:    "nightBase": "minimum",
docs/contracts.md:62:- `nightBase`: the app stores and syncs `"minimum"` or `"own"`; the engine uses the own `rate` when
$ grep -q 'sync-contract.md' docs/auth-contract.md && ! grep -q 'since=<iso>' docs/auth-contract.md && grep -q '60 s' docs/auth-contract.md && grep -q 'too_many_shifts' docs/sync-contract.md && grep -q 'too_many_additions' docs/sync-contract.md && ! grep -q 'shifts only (settings/additions ignored on pull)' docs/HANDOFF-auth.md && ! grep -q "app.s base URL is the emulator dev host" docs/plan-auth.md; echo "T24_CHAIN_RC=$?"
T24_CHAIN_RC=0
$ grep -n -i 'PPK' README.md README.pl.md README.uk.md
README.md:56:- PPK is not calculated yet — the payroll returns `ppk` 0.00.
README.pl.md:55:- PPK nie jest jeszcze liczone — silnik zwraca `ppk` 0.00.
README.uk.md:55:- PPK ще не рахується — рушій повертає `ppk` 0.00.
```

`docs/engine.md` and `docs/contracts.md` both mention `own` and `rate` in the `nightBase` rule
(engine.md:67-69, contracts.md:62-64); `breakMin` tail-trim/spill and the validation limits are in
engine.md:30-32/125-133 and contracts.md:71-79.

## Files written by this node

- `docs/auth-contract.md`, `docs/sync-contract.md`, `docs/plan-auth.md`
- `README.md`, `README.pl.md`, `README.uk.md`
- `docs/engine.md`, `docs/contracts.md`, `docs/HANDOFF-auth.md`
- `PROGRESS.md` (one appended line)
- `docs/audit-2026-12-29/repair-docs.md` (this file)

## Open / notes

- No code, tests, scripts, git index or stash were touched.
- `docs/council/auth-architect.md:37` still mentions `?since=<iso>` as part of a historical design
  comparison — out of scope, not edited.
- Non-blocking S3 residual findings (RD-2..RD-7, RW-5..RW-9, RW-11) remain open by design of this task.
