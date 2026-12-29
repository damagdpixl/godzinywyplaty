# Auth plan (phase 1) — email + password

Source of truth for the API and schema: `docs/auth-contract.md` and `docs/HANDOFF-auth.md`. This file
is the status sheet: what the code in `server/` and `app/.../auth/` actually does.

## Ground rules

- Offline-first: no screen is blocked by a network call; the account is optional.
- Email + password only; no OAuth, no magic links.
- The phone is the source of truth; sync is a mirror.
- Nothing personal is stored server-side beyond email + shifts.

## Status (2026-12-30)

| area | state | where / why |
|---|---|---|
| Server auth: register, verify, login, refresh, logout, reset, `GET /me` | done | `server/src/auth/handlers.rs`; Argon2id, rotating refresh families, per-IP/e-mail limits; 20 server tests (16 integration + 4 unit) |
| Server `DELETE /account` | done | `server/src/auth/handlers.rs::delete_account` — row cascade plus an id-only `erasure_log` entry |
| Server sync: shifts, settings, month additions | done | `server/src/sync/handlers.rs` — tombstones, `server_seq` cursor, last-write-wins |
| Android auth: token store, refresh mutex, Account screen | done, unit-tested only | `app/.../auth/{AuthApi,AuthClient,TokenStore}.kt`, `ui/screens/account/AccountScreen.kt`; no emulator run |
| Android password reset, signed out | done, unit-tested only | reset sends `<email>:<code>`: the reset screen passes the e-mail into `AuthClient`, which joins it with the six digits (fixed 2026-12-29); reset/confirm also marks the e-mail verified; no emulator run |
| Android sync: shifts | done, unit-tested only | `app/.../auth/SyncEngine.kt` — push then pull, 500-row pages, manual "Sync now" |
| Android sync: settings and month additions | done, unit-tested only | `app/.../auth/SyncEngine.kt` pushes `settings` and `additions` and applies pulled documents last-write-wins (fixed 2026-12-29); manual "Sync now" |
| Export (`GET /account/export` or a local file) | not done | no handler and no UI in the current tree |
| Email delivery | not done | `dev_mail()` prints `[gw-mail] <kind> code for <email>: <code>` to stdout; no provider, Mailpit is provisioned but not wired |
| Production host, TLS, real `JWT_SECRET` | done | public host `https://godziny.nazarii.space` (Cloudflare tunnel -> homelab `192.168.0.109:8090`) serves `/health` and the API at the root; release builds are built with `-PauthBaseUrl=https://godziny.nazarii.space`; `JWT_SECRET` is required outside `GW_DEV_MODE=1` |
| Keystore instrumentation test | not verified | no `app/src/androidTest/`; TokenStore is covered only by JVM fakes |

## Definition of done for phase 1

A fresh emulator can register, read the verification code in the `GW_DEV_MODE=1 cargo run` log, log in, kill the
app, reopen it still logged in, log out, and the server has exactly one user with an Argon2id hash.
This passes against the local compose stack; it has not been run on a production host.
