# HANDOFF — email + password accounts for GodzinyWyplaty

**Status: implemented and shipped (1.3.0 accounts, 1.3.1 public host).** The server in `server/`
passes its tests, the Android auth/sync code has JVM tests, and the live loop (register → read the
code from the server log → verify → login → sync) was verified against the homelab server
(`http://192.168.0.109:8090`). The public host `https://godziny.nazarii.space` fronts the same
server and answers `/health`; 1.3.1 releases are built with that host baked in (routes at the root).
There is still no email delivery: the dev server prints verification and reset codes to its log.
Export is not implemented. §9 maps each endpoint to the code that exists.

Hard constraint from the owner: **email + password only.** No OAuth, no Google/Apple sign-in, no magic
links, no phone numbers.

---

## 1. What exists today

| piece | path | state |
|---|---|---|
| domain models (`Shift`, `Settings`, `MonthAdditions`) | `app/.../core/MonthRequest.kt` | done |
| storage: atomic JSON files + SharedPreferences | `app/.../data/{ShiftStore,SettingsStore,Repo}.kt` | done, no user field |
| payroll engine | `core/src/*.rs` + JNI | done, 25+ tests |
| screens / nav | `app/.../ui/screens/*` | done; Account sits under Settings, not a gate |
| server: auth + sync, Postgres | `server/` | done, shipped (see §9) |
| Android auth + sync | `app/.../auth/*`, `ui/screens/account/AccountScreen.kt` | done, JVM tests + emulator smoke (§9) |
| roadmap sketch | `docs/ROADMAP.md` §2.0 | superseded by `docs/plan-auth.md` status |

Consequences to design around: shifts are keyed by `id` only, the file is the single source of truth,
and there is no clock or server the client trusts.

## 2. Non-negotiables

1. **The phone stays usable without an account.** Login is optional; local data is never blocked
   behind a network call. Sync is additive.
2. **The account is a sync key, not an identity.** No name, no phone, no profile photo, no analytics.
3. **Argon2id on the server only.** The password never leaves the device in a recoverable form; TLS is
   mandatory; the client never stores the password, only tokens.
4. **Data is personal (RODO).** Export and hard delete must work from the app, and deletion must remove
   sync rows, tokens and any backups within a stated window.

## 3. Server

Stack that matches the existing Rust story: **axum + sqlx + PostgreSQL**, `argon2` crate, `jsonwebtoken`.

### Schema (migration 0001)

```sql
create table users (
  id uuid primary key default gen_random_uuid(),
  email citext unique not null,
  password_hash text not null,              -- argon2id PHC string
  email_verified_at timestamptz,
  created_at timestamptz not null default now(),
  deleted_at timestamptz
);

create table refresh_tokens (
  id uuid primary key,
  user_id uuid not null references users(id) on delete cascade,
  token_hash bytea not null,                -- sha256 of the opaque token, never the token
  family uuid not null,                     -- rotation family for reuse detection
  issued_at timestamptz not null default now(),
  expires_at timestamptz not null,
  revoked_at timestamptz,
  user_agent text
);

create table shifts (
  user_id uuid not null references users(id) on delete cascade,
  id text not null,                          -- client-generated, stable
  date date not null,
  start_min int not null,
  end_min int not null,
  break_min int not null default 0,
  paid_break boolean not null default true,
  planned boolean not null default false,
  note text not null default '',
  updated_at timestamptz not null,
  deleted_at timestamptz,                    -- tombstone, last-write-wins
  primary key (user_id, id)
);
```

### Endpoints

| method | path | body → response |
|---|---|---|
| POST | `/auth/register` | `{email, password}` → `202` always (no account enumeration); sends a verification mail |
| POST | `/auth/login` | `{email, password}` → `{access, refresh, expires_in}` or `401` with one generic message |
| POST | `/auth/refresh` | `{refresh}` → new pair; reuse of a rotated token revokes the whole family |
| POST | `/auth/verify` | `{token}` from the mail → `204` |
| POST | `/auth/reset/request` | `{email}` → `202` always |
| POST | `/auth/reset/confirm` | `{token, password}` → `204`, revokes all families |
| POST | `/auth/logout` | `{refresh}` → `204` |
| GET | `/sync?since=<server_seq>` | rows changed after `since`, including tombstones; wire in `docs/sync-contract.md` |
| PUT | `/sync` | `{shifts, settings, additions}` → id arrays `applied`/`conflicts`; merge by `updated_at` (see `docs/sync-contract.md`) |
| GET | `/account/export` | JSON dump (shifts + settings) |
| DELETE | `/account` | hard delete or anonymise within 30 days; tokens revoked immediately |

Auth header: `Authorization: Bearer <access>`. Access token 15 min, refresh 30 days, rotated on every
use. Password rules: ≥ 10 chars, checked against a small breached-password list, no composition rules.
Rate limits: 5 login attempts / 15 min / IP+email, 3 reset mails / hour / email, 10 registrations /
hour / IP. Argon2id: `m=19456, t=2, p=1` (OWASP baseline), verify with the crate's default.

## 4. Android client

Screens (paper design, Polish copy): **Rejestracja**, **Logowanie**, **Reset hasła**, **Weryfikacja
e-mail**, plus a "Konto" section in Settings showing `email`, "Wyloguj", "Usuń konto", "Eksport".

- **Token storage**: `EncryptedSharedPreferences` is deprecated — use Android Keystore AES-GCM with the
  key alias `gw_tokens`, ciphertext in DataStore. Tokens never in logs, never in crash reports.
- **Refresh**: a single `AuthInterceptor`; on `401` refresh once, retry the request once, otherwise
  logout locally (keep data). Concurrent 401s share one refresh via a mutex.
- **Password field**: `KeyboardType.Password`, no autofill opt-out, "show password" toggle, no clipboard
  copy of the password.
- **Offline**: every screen works without tokens; sync runs on app start, after a save (debounced 2 s),
  and on network regained. Failures are silent, queued, retried with backoff.
- **Conflict**: last-write-wins per shift by `updated_at`; deletions are tombstones, never hard deletes
  from the server until 30 days pass.
- **Logout** wipes tokens + family, keeps local shifts. **Delete account** removes the server copy
  and all sessions; the shifts on the phone stay.

## 5. Rollout

1. v1.3.0 — server + register/login/refresh/logout behind a Settings entry; nothing forces the gate.
2. v1.3.1 — `/sync` push/pull with tombstones; export/delete. (Sync and delete are in this build;
   export is not.)
3. v2.0 — optional: multiple devices, "sign in on a new phone" restore.

Do not ship the login screen as a blocking gate before `/sync` exists — an account with nothing to sync
is a worse product than no account.

## 6. Test plan

- Server: register/login/refresh-reuse/reset flows with `sqlx::test`; token family revocation; rate
  limiter; a 401 never leaks whether the email exists.
- Client: unit tests for the refresh mutex and the tombstone merge; instrumented test that kills the
  process mid-save and restores tokens from Keystore.
- E2E on the emulator: register → verify → login → add shift → airplane mode → add shift → online →
  both shifts present; logout; delete account → server rows gone, local shifts kept.

## 7. Open decisions

1. Hosting: a small VPS with Caddy, or Cloudflare Workers + D1? (Rust axum favours the VPS.)
2. Mail provider for verification and reset (Resend/Postmark/SES) — the only recurring cost.
3. Whether `/sync` also carries `Settings` and `MonthAdditions`, or shifts only for v1.
4. Whether a paid tier exists at all — if not, skip quotas entirely and rate-limit per IP only.

## 8. Suggested skills

`council` (hosting decision), `security-review` (auth surface), `android-windows-host` (build/emulator),
`m_dev_regression_smoke` (smoke suite for the auth screens).

## 9. Implemented (2026-11-29)

| endpoint | file | notes |
|---|---|---|
| `POST /auth/register` | `server/src/auth/handlers.rs::register` | `202 {"status":"pending_verification"}` always; inserts a `verify` code and prints it via `dev_mail` |
| `POST /auth/verify` | `handlers.rs::verify` | token `<email>:<code>`; `204`, idempotent |
| `POST /auth/login` | `handlers.rs::login` | `401 invalid_credentials`, `403 not_verified`; returns `{access, refresh, expires_in, user}` |
| `POST /auth/refresh` | `handlers.rs::refresh` | rotates; a replay outside the 60 s grace revokes the family |
| `POST /auth/logout` | `handlers.rs::logout` | revokes the family; `204` even for an unknown token |
| `POST /auth/reset/request` | `handlers.rs::reset_request` | `202` always; one live `reset` code per user |
| `POST /auth/reset/confirm` | `handlers.rs::reset_confirm` | token `<email>:<code>`; revokes every family |
| `GET /me` | `handlers.rs::me` | bearer access token |
| `DELETE /account` | `handlers.rs::delete_account` | hard delete; FK cascade clears shifts, settings, additions and tokens; writes `erasure_log(user_id)` |
| `GET /sync?since=` / `PUT /sync` | `server/src/sync/handlers.rs::{pull,push}` | shifts, settings, month additions; `server_seq` cursor, tombstones, last-write-wins |
| routes | `server/src/auth/mod.rs`, `server/src/sync/mod.rs`, `server/src/lib.rs` | server paths have **no** `/api/v1` prefix; `/health` is at the root too |
| JWT / refresh / codes | `server/src/auth/tokens.rs` | HS256 access 15 min, refresh 30 days, code 6 digits / 15 min / 5 attempts, stored as `sha256(user_id:code)` |
| rate limiting | `server/src/auth/ratelimit.rs` | Postgres `auth_attempts`: 5 logins / 15 min (IP and e-mail), 3 resets / h, 10 registers / h |
| migrations | `server/migrations/0001_auth.sql`, `0002_sync.sql` | `users`, `refresh_tokens`, `email_tokens`, `auth_attempts`, `erasure_log`, `shifts`, `user_settings`, `month_additions` |
| Android client | `app/.../auth/{AuthApi,AuthClient,TokenStore,SyncEngine}.kt`, `ui/screens/account/AccountScreen.kt` | Account under Settings; manual sync; syncs shifts, settings and month additions |

**Code wire format.** The verification and reset message carries `<email>:<six-digit code>`, not an
opaque token. The user types only the digits; `AuthClient` rebuilds `"<email>:<code>"` from the e-mail
passed by the screen (or the signed-in user), and the server splits on the last `:`
(`parse_code_token`) before hashing. Codes live 15 minutes; verify is idempotent, reset is single-use;
both allow 5 wrong attempts. The dev server does not send mail: `dev_mail()` prints
`[gw-mail] verify code for <email>: <code>` (or `reset`) to stdout, so copy the code from the
`cargo run` terminal. `docker compose` still starts Mailpit, but nothing speaks SMTP to it yet.

**Known gaps (as of 1.3.1, 2026-12-29).** The base-URL mismatch is gone: 1.3.1 releases are built
with `-PauthBaseUrl=https://godziny.nazarii.space` and both the router and the client use root paths
(`/auth/*`, `/sync`, `/health`). The bare-code reset/verify defect was fixed in the 2026-12-29 audit:
the reset and verification screens now pass the e-mail into `AuthClient`, which always sends
`<email>:<code>` and never falls back to a bare code. Still missing: `GET /account/export` from §3;
mail delivery (codes only in the server log, so non-owner registration stays manual); no in-app
server setting (the host is baked in at build time).
