# Auth contract (v1)

Wire format for `docs/plan-auth.md`. Server and client are written against this file; changing it means
changing both sides in the same commit.

Base URL: `https://<host>` (dev: `http://10.0.2.2:8081` from the emulator). The axum routes are at the root; there is no `/api/v1` prefix.

## Conventions

- JSON only, UTF-8, `Content-Type: application/json`.
- Times: ISO-8601 UTC with `Z`.
- Errors: `{"error": "<code>", "message": "<human text>"}`; `code` is stable, `message` is not.
  Codes: `invalid_credentials`, `email_taken` (never returned — see below), `weak_password`,
  `token_expired`, `token_invalid`, `rate_limited`, `not_verified`, `server_error`.
- Enumeration safety: `register` and `reset/request` always answer `202` with the same body, whatever
  the email is. `login` answers `401 invalid_credentials` for both wrong password and unknown email.

## Endpoints

### POST /auth/register
```json
{"email": "a@b.pl", "password": "min 10 chars", "locale": "pl"}
```
→ `202 {"status": "pending_verification"}`. Sends a verification token (dev: printed to the server log).

### POST /auth/verify
```json
{"token": "opaque"}
```
→ `204`. Idempotent.

### POST /auth/login
```json
{"email": "a@b.pl", "password": "...", "device": "Pixel 7"}
```
→ `200`
```json
{"access": "jwt", "refresh": "opaque", "expires_in": 900, "user": {"id": "uuid", "email": "a@b.pl", "verified": true}}
```
`401` if the password is wrong or the account does not exist; `403 not_verified` if the email is not
confirmed yet.

### POST /auth/refresh
```json
{"refresh": "opaque"}
```
→ `200 {"access": "...", "refresh": "<rotated>", "expires_in": 900}`.
Reuse of an already-rotated token → `401 token_invalid` **and** the whole token family is revoked.

### POST /auth/logout
```json
{"refresh": "opaque"}
```
→ `204`, family revoked. Always `204`, even for an unknown token.

### POST /auth/reset/request
```json
{"email": "a@b.pl"}
```
→ `202 {"status": "sent"}` always.

### POST /auth/reset/confirm
```json
{"token": "opaque", "password": "new"}
```
→ `204`, all families revoked.

### GET /me
`Authorization: Bearer <access>` → `200 {"id": "...", "email": "...", "verified": true}`;
`401 token_expired` when the access token is stale (the client refreshes once and retries).

### Sync (phase 4, not v1)
`GET /sync?since=<iso>` → `{"server_time": "...", "shifts": [<Shift>…]}`;
`PUT /sync {"shifts": [<Shift>…]}` → `{"applied": n, "conflicts": n}`.

Shift wire shape (mirrors `Shift` in `core/MonthRequest.kt`):
```json
{"id":"uuid-or-plan-...","date":"2026-12-07","startMin":360,"endMin":840,
 "breakMin":0,"paidBreak":true,"planned":true,"note":"","updatedAt":"2026-12-01T10:00:00Z",
 "deleted":false}
```

## Client rules

- Access token in memory only; refresh token in Keystore-backed storage.
- One refresh at a time; concurrent 401s wait on the same `Mutex`.
- On `401 token_invalid` from `/auth/refresh`: wipe tokens, keep data, show "Zaloguj się ponownie".
- Never log tokens, passwords or full responses of `/auth/*`.
- Timeouts: 10 s connect, 20 s read; no retries on 4xx except the single refresh retry.
