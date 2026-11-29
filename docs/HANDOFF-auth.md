# HANDOFF — email + password accounts for GodzinyWyplaty

**Status: not implemented.** The app is offline-first and has no login, registration, server or token
store. This document is the build brief for the account system; the product reasoning and the first
schema sketch live in `docs/ROADMAP.md` §2.0 — read that first, this file is the execution plan.

Hard constraint from the owner: **email + password only.** No OAuth, no Google/Apple sign-in, no magic
links, no phone numbers.

---

## 1. What exists today

| piece | path | state |
|---|---|---|
| domain models (`Shift`, `Settings`, `MonthAdditions`) | `app/.../core/MonthRequest.kt` | done |
| storage: atomic JSON files + SharedPreferences | `app/.../data/{ShiftStore,SettingsStore,Repo}.kt` | done, no user field |
| payroll engine | `core/src/*.rs` + JNI | done, 24 tests |
| screens / nav | `app/.../ui/screens/*` | done, no auth gate |
| roadmap sketch | `docs/ROADMAP.md` §2.0 | blueprint only |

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
| GET | `/sync?since=<iso>` | rows changed after `since`, including tombstones |
| PUT | `/sync` | `{shifts:[…]}` → merge by `(user_id, id, updated_at)` |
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
- **Logout** wipes tokens + family, keeps local shifts. **Delete account** wipes local data after the
  server confirms.

## 5. Rollout

1. v1.3.0 — server + register/login/refresh/logout behind a Settings entry; nothing forces the gate.
2. v1.3.1 — `/sync` push/pull with tombstones; export/delete.
3. v2.0 — optional: multiple devices, "sign in on a new phone" restore.

Do not ship the login screen as a blocking gate before `/sync` exists — an account with nothing to sync
is a worse product than no account.

## 6. Test plan

- Server: register/login/refresh-reuse/reset flows with `sqlx::test`; token family revocation; rate
  limiter; a 401 never leaks whether the email exists.
- Client: unit tests for the refresh mutex and the tombstone merge; instrumented test that kills the
  process mid-save and restores tokens from Keystore.
- E2E on the emulator: register → verify → login → add shift → airplane mode → add shift → online →
  both shifts present; logout; delete account → server rows gone, local file gone.

## 7. Open decisions

1. Hosting: a small VPS with Caddy, or Cloudflare Workers + D1? (Rust axum favours the VPS.)
2. Mail provider for verification and reset (Resend/Postmark/SES) — the only recurring cost.
3. Whether `/sync` also carries `Settings` and `MonthAdditions`, or shifts only for v1.
4. Whether a paid tier exists at all — if not, skip quotas entirely and rate-limit per IP only.

## 8. Suggested skills

`council` (hosting decision), `security-review` (auth surface), `android-windows-host` (build/emulator),
`m_dev_regression_smoke` (smoke suite for the auth screens).
