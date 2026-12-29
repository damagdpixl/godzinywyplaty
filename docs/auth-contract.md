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
→ `202 {"status": "pending_verification"}`. Sends a verification code (dev: printed to the server log); the token is `<email>:<code>`.

### POST /auth/verify
```json
{"token": "<email>:<code>"}
```
→ `204`. The message carries `<email>:<six-digit code>`; the user types only the digits and the client
rebuilds `<email>:<code>`. Verify is idempotent only for the same code: a wrong code on an
already-verified address is `401 token_invalid`.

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
Reuse of an already-rotated token: replayed within 60 s while an unexpired live successor exists in
the family → `200` with a fresh rotated pair (a retry after a lost response). Any other reuse of an
already-rotated token → `401 token_invalid` **and** the whole token family is revoked. An expired
token that was never rotated → `401 token_expired`.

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
{"token": "<email>:<code>", "password": "new"}
```
→ `204`, all families revoked; the address counts as verified. Reset codes are single-use.

### GET /me
`Authorization: Bearer <access>` → `200 {"id": "...", "email": "...", "verified": true}`;
`401 token_expired` when the access token is stale (the client refreshes once and retries).

### Sync (shipped — see `docs/sync-contract.md`)

Sync has its own wire contract: `docs/sync-contract.md`. In short, `GET /sync?since=<server_seq>`
returns `{shifts, settings, additions, next, serverTime}` with a `server_seq` cursor and `next`;
`PUT /sync` takes `{shifts, settings, additions}` (`settings` and `additions` are whole-document
last-write-wins) and returns id arrays `applied` and `conflicts` plus `serverTime`. `updatedAt` is
client epoch milliseconds (bigint), not ISO. The shift shape is the one documented there.

## Client rules

- Access token in memory only; refresh token in Keystore-backed storage.
- One refresh at a time; concurrent 401s wait on the same `Mutex`.
- On `401 token_invalid` from `/auth/refresh`: wipe tokens, keep data, show "Zaloguj się ponownie".
- Never log tokens, passwords or full responses of `/auth/*`.
- Timeouts: 10 s connect, 20 s read; no retries on 4xx except the single refresh retry.
