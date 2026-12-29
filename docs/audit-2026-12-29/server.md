# gw-server audit — 2026-12-29

Read-only security and correctness audit of `D:/Ai/projects/godzinywyplaty/server` (plus `docs/auth-contract.md`, `docs/sync-contract.md`, and the 1.3.1 Android client wire code). No source edits, no DB writes, no test runs. Revision `6d573b5`.

Files inspected: `server/src/{main,lib,config,state,error}.rs`, `server/src/auth/{mod,handlers,tokens,ratelimit}.rs`, `server/src/sync/{mod,handlers}.rs`, `server/tests/{auth,sync,health}.rs`, `server/migrations/0001_auth.sql`, `server/migrations/0002_sync.sql`, `server/Cargo.toml`, `server/Dockerfile`, `server/docker-compose.yml`, `server/deploy/*`, `server/README.md`, `docs/auth-contract.md`, `docs/sync-contract.md`, `docs/HANDOFF-auth.md`, `PROGRESS.md`, and the client wire files `app/src/main/java/pl/godzinywyplaty/auth/{AuthClient,AuthApi,SyncEngine}.kt` + `app/build.gradle`.

Severity: **S1** auth bypass / cross-user access / SQL injection; **S2** security weakening, silent data skip, shipped-client breakage, permanent lockout, forgeable-token config; **S3** hardening, edge-case correctness, contract/doc drift. No S1 findings: every SQL statement is a static string with `$n` binds, and every user-scoped query binds the JWT `sub` (quotes in "Authorization check").

## Summary table

| ID | Sev | Area | file:line | Finding | Status |
|---|---|---|---|---|---|
| SV-1 | S2 | Sync LWW | `server/src/sync/handlers.rs:258-259` | Equal-timestamp re-push of a live shift is rejected as a conflict, though contract says `>=` applies; the 1.3.1 client re-sends all shifts every sync → every sync after the first conflicts on all live shifts and forces `since=0` full replay (`SyncEngine.kt:65,90-91`) | VERIFIED |
| SV-2 | S2 | Sync cursor | `server/src/sync/handlers.rs:183-211` | `next` can skip committed rows: `nextval` is allocated before commit (out-of-order commits), and the three pull queries are separate autocommit statements whose max doc seq can jump `next` past unseen shift rows | VERIFIED |
| SV-3 | S2 | Auth/verify lifecycle | `server/src/auth/handlers.rs:117-139,178-188,448-464` | Unverified account can never be verified after code expiry or 5 wrong attempts: no resend route, register on existing email issues no code, reset/confirm does not verify; any unauthenticated caller can burn the 5 attempts on a pending verify code | VERIFIED |
| SV-4 | S2 | Config/JWT | `server/src/config.rs:16,25-27` | `JWT_SECRET` silently falls back to a known dev string when unset and accepts an empty value; homelab compose passes `${JWT_SECRET}` (empty if unset) → HS256 with empty/known key, tokens forgeable | VERIFIED |
| SV-5 | S2 | Refresh reuse | `server/src/auth/handlers.rs:287-307` | 60 s grace returns 200 + a fresh live token for an already-rotated refresh token instead of 401 + family revocation per `auth-contract.md:48`; expiry is checked before revoked, so an expired rotated token is never treated as reuse | VERIFIED |
| SV-6 | S3 | Verify idempotency/enum | `server/src/auth/handlers.rs:172-174` | Once verified, `POST /auth/verify` with *any* 6-digit code returns 204 (no hash check), and nonexistent email returns 401 → account-existence oracle + false success | VERIFIED |
| SV-7 | S3 | Rate-limit trust | `server/src/auth/handlers.rs:610-619` | Per-IP key is the rightmost `X-Forwarded-For` hop, attacker-controlled when the port is reached directly (homelab publishes 8090 on the LAN; dev `cargo run`); register has only the IP rule, reset/request only the e-mail rule, `auth_attempts` never pruned | VERIFIED |
| SV-8 | S3 | Rate-limit race | `server/src/auth/ratelimit.rs:27-47` | Count-then-insert is non-atomic: concurrent requests all read a count below max and all pass, defeating the pre-Argon2 flood cap | VERIFIED |
| SV-9 | S3 | Sync input limit | `server/src/sync/handlers.rs:109-111,156-164` | `additions` has no count cap (shifts are capped at 500); each item is one SQL round-trip inside one transaction; `month`/`id`/`note` unbounded except the 2 MB body limit | VERIFIED |
| SV-10 | S3 | Deleted user | `server/src/sync/handlers.rs:107,179`; `server/src/auth/handlers.rs:643-650` | Sync never checks the user row: a deleted account's still-valid access token gets 200 empty on pull and 500 FK error on push; replaying `DELETE /account` appends duplicate `erasure_log` rows | VERIFIED |
| SV-11 | S3 | Error contract | `server/src/lib.rs:14-21`; `server/src/error.rs:71-79` | Axum `Json`/`Query` rejections return plain-text 400/415/422, not `{"error","message"}`; `too_many_shifts` undocumented; bad email reported as `weak_password` | VERIFIED |
| SV-12 | S3 | Docs drift | `docs/auth-contract.md:72-80`; `README.md:91` | `auth-contract.md` §Sync is stale (ISO `since`, numeric `applied`, ISO `updatedAt`); README says client uses `/api/v1`, but 1.3.1 uses the host root (`PROGRESS.md:45`) | VERIFIED |
| SV-13 | S3 | Deploy/mailer | `server/src/auth/handlers.rs:622-624` | `dev_mail` prints verify/reset codes to stdout; the homelab deployment has no other mailer → codes live in `docker logs` and non-owner users cannot receive codes (known G-V3) | VERIFIED |
| SV-14 | S3 | Test hygiene | `server/tests/sync.rs:44-48`; `server/tests/health.rs:13-17` | sync/health tests silently return pass when `DATABASE_URL` is unset (10 of 16 integration tests skipped); auth tests require the DB, so suites behave inconsistently | VERIFIED |

## Details

### SV-1 — S2 — LWW tie rejects unchanged live rows (contract says `>=`)

**Where:** `server/src/sync/handlers.rs:244-261` (`SHIFT_UPSERT`, condition lines 258-259), `:127-146` (`fetch_optional` → `conflicts`).

```sql
on conflict (user_id, id) do update set ...
where excluded.updated_at > shifts.updated_at
   or (excluded.updated_at = shifts.updated_at and excluded.deleted)
returning id
```

**Trigger:** `PUT /sync` with a shift that already exists with the same `updatedAt` and `deleted=false`. The 1.3.1 client sends **all** local shifts on every sync (`app/src/main/java/pl/godzinywyplaty/auth/SyncEngine.kt:90-91`) and does not filter unchanged rows; its comment at `SyncEngine.kt:87-88` explicitly assumes a tie is accepted ("a tie is cheap on the server").

**Consequence:** `DO UPDATE ... WHERE` is false → `RETURNING` yields no row → `fetch_optional` returns `None` → the id goes into `conflicts` (`handlers.rs:142-145`). On the second and every later sync, every non-deleted shift comes back as a conflict. The client then sets `since = 0` whenever `conflicts` is non-empty (`SyncEngine.kt:63-65`) and re-downloads the full history on every sync (up to 50 pages of 500 rows). Contract `docs/sync-contract.md:32-34` says the row is applied when `incoming.updated_at >= existing.updated_at`, with only the tie-specific rule that the deleted row wins. Equal non-deleted timestamps are therefore a contract violation, and no regression test covers the identical re-push (`tests/sync.rs` only tests the equal-timestamp tombstone case at `:184-216`).

**Fix:** make the `WHERE` accept equal timestamps unless the existing row is a tombstone and the incoming row is not: `where excluded.updated_at > shifts.updated_at or (excluded.updated_at = shifts.updated_at and (excluded.deleted or not shifts.deleted))`. Add a regression test: push shift `x` at `T` (applied), push `x` again unchanged at `T` → `applied` contains `x`, `conflicts` empty; keep the existing tombstone tie test.

**Status:** VERIFIED (SQL semantics: skipped `DO UPDATE` rows are not returned by `RETURNING`; matches client re-push).

---

### SV-2 — S2 — Pull cursor can skip committed rows

**Where:** `server/src/sync/handlers.rs:183-211`; sequence allocation `server/src/sync/handlers.rs:257,269,279` and `server/migrations/0002_sync.sql:2,16,25,33`.

**Trigger (two independent interleavings):**

1. **Out-of-order commit.** Push A assigns `nextval` 101 (row uncommitted). Push B assigns 102 and commits. A pull runs: `SHIFTS_PULL` (`where user_id = $1 and server_seq > $2`, `:286`) sees 102, sets `next = 102`, client persists it. A commits; row 101 satisfies `server_seq > 102` = false and is never delivered. Same for `user_settings`/`month_additions` seqs.
2. **No snapshot across the three reads.** Pull issues `SHIFTS_PULL` (`:183-188`), `SETTINGS_PULL` (`:194-198`), `ADDITIONS_PULL` (`:199-203`) as three separate autocommit statements on `&st.pool`. If a push commits between the shifts read and the settings/additions read, the shifts result misses the push's rows while `next` is folded with `max(doc.server_seq)` when `more == false` (`:205-211`), jumping the cursor past the newly committed shift rows.

**Consequence:** a client silently never receives a shift/settings/addition update (until a conflict-triggered full replay or manual `since=0`). The row exists on the server, so the loss is silent and device-dependent. This is currently masked by SV-1 (conflicts force `since=0` every sync), but becomes visible as soon as SV-1 is fixed.

**Fix:** put push and pull on a per-user serialization point (e.g. `pg_advisory_xact_lock(hashtextextended(user_id::text, 0))` in `push` and a `REPEATABLE READ` transaction in `pull` covering all three queries), or allocate `server_seq` only after the user's previous highest committed seq is visible. At minimum wrap the three pull queries in one transaction with `REPEATABLE READ` and compute `next` from that single snapshot.

**Status:** VERIFIED (code structure + PostgreSQL `nextval`/read-committed semantics).

---

### SV-3 — S2 — Verification can be permanently stuck or burned

**Where:** `server/src/auth/handlers.rs:117-139` (register), `:162-188` (verify), `:447-464` (reset confirm); `server/src/auth/mod.rs:16-27` (routes); `server/migrations/0001_auth.sql:27-36`.

**Trigger:**
- Register, then let the 15-minute code expire (or fail 5 verify attempts). `verify` returns `token_expired` / `token_invalid` (`handlers.rs:175-180`).
- Registering again returns `202 {"status":"pending_verification"}` but `on conflict (email) do nothing returning id` returns nothing, so **no new code row is inserted** (`handlers.rs:117-139`, `140-144`).
- `reset/request` + `reset/confirm` succeeds for the account, but `reset_confirm` only runs `update users set password_hash = $1 where id = $2` (`handlers.rs:448-452`); it never sets `email_verified_at`. Login then returns `403 not_verified` forever (`handlers.rs:247-249`).
- There is no resend-verification route (`auth/mod.rs:16-27`) and no other insert into `email_tokens` with `kind='verify'`.
- Any unauthenticated caller who knows the e-mail can also POST 5 wrong codes to `/auth/verify`; `attempts` is incremented on the single row (`handlers.rs:181-188`) and `attempts >= 5` rejects even the correct code (`:178-180`). The check is not conditioned on the caller.

**Consequence:** an account that misses the 15-minute window (or is attacked) can never be verified; the address is effectively squatted and the user is locked out even after proving mailbox control via the reset flow. The 5-attempt burn is a one-request-per-attempt unauthenticated DoS on any pending verification (and every registration on the deployed host is pending because of SV-13).

**Fix:** add a resend-verification path (rate-limited per e-mail and per IP) or let `register` re-issue a code for an existing *unverified* account while keeping identical 202 responses; set `email_verified_at = coalesce(email_verified_at, now())` in `reset_confirm` (possession of the reset code proves mailbox control); gate `/auth/verify` with the same per-IP/per-email limiter so an attacker cannot consume the attempt budget. Regression tests: expired code → re-register/resend → verify succeeds; reset_confirm → login succeeds without separate verify.

**Status:** VERIFIED.

---

### SV-4 — S2 — `JWT_SECRET` silent fallback / empty accepted

**Where:** `server/src/config.rs:16` (`var("JWT_SECRET", "dev-only-insecure-secret-change-me")`), `:25-27` (`env::var(key).unwrap_or_else(...)` — an env var present but empty is returned as `""`), `server/deploy/docker-compose.homelab.yml:27` (`JWT_SECRET: ${JWT_SECRET}` without `:?`), `server/deploy/.env.example:3` (`CHANGE_ME_64_RANDOM_CHARS`), `server/src/main.rs:15-30` (no startup validation).

**Trigger:** deploy without `JWT_SECRET` (compose substitutes the empty string for an unset variable; it only warns) or with `JWT_SECRET=` in `/etc/gw-server.env`. `jsonwebtoken` uses `ring::hmac::Key::new(alg, key)` which accepts an empty key, so the server starts and signs/verifies HS256 with an empty key. With the default dev string, any reader of the repo knows the key.

**Consequence:** anyone can mint `{"sub":<victim uuid>,"exp":...}` access tokens; `sub` is the only authorization input for `/me`, `/account` and `/sync`, so a known/guessable user id gives full read/write/delete of that user's data. No startup refusal exists for the known default, empty value, or a short secret.

**Fix:** in `Config::from_env`, treat missing/empty/default/`CHANGE_ME...`/`len < 32` as a fatal startup error unless an explicit `GW_DEV_MODE=1` is set; use `${JWT_SECRET:?JWT_SECRET is required}` in the homelab compose; add a unit test that empty and default secrets are rejected.

**Status:** VERIFIED (`ring` HMAC accepts any key length including 0; compose interpolation yields empty for unset vars).

---

### SV-5 — S2 — Refresh reuse grace contradicts the contract; expired tokens skip reuse detection

**Where:** `server/src/auth/handlers.rs:291-307` (revoked branch), `:287-289` (expiry check before revoked check), `server/src/auth/tokens.rs:14-15` (`REFRESH_GRACE_SECS = 60`), `docs/auth-contract.md:48`, `docs/HANDOFF-auth.md:159`.

**Trigger:** rotate refresh token R1 → R2. Within 60 s of `R1.revoked_at`, replay R1 while any unrevoked row in the family has `issued_at > R1.issued_at` (`live_successor`, `handlers.rs:294-301`). `fresh` is true (`:302`), `!live_successor || !fresh` is false (`:303`), so the handler falls through to `:315-328` and mints a **new** access + refresh token in the same family, returning 200. Also: if R1 is replayed after its 30-day `expires_at`, `:287-289` returns `token_expired` before the revoked branch, so the family is never revoked.

**Consequence:** contract says reuse of an already-rotated token returns `401 token_invalid` **and** revokes the whole family. Inside the 60 s grace a stolen/leaked old token is silently accepted and yields an independent, long-lived (30-day) refresh token; repeated replays inside the window mint multiple live tokens. The grace is deliberate (documented in `HANDOFF-auth.md:159` and code comments) but is not in the contract, and it only returns a retry at the cost of weakening reuse detection. The expired-token ordering is an unintended hole in the same rule.

**Fix:** decide explicitly: either update `docs/auth-contract.md:48` to document the 60 s grace and make the retry idempotent (return the *same* live successor instead of minting another), or remove the grace and always 401 + `revoke_family`. Move the `revoked_at` check (or at least the revoked+family-revocation branch) before the expiry check so an expired rotated token still revokes its family. Add tests for grace-window replay response and for expired-rotated replay.

**Status:** VERIFIED.

---

### SV-6 — S3 — Verify returns 204 for any code after first use; account-existence oracle

**Where:** `server/src/auth/handlers.rs:172-174` vs `:181-188`; `docs/auth-contract.md:26-30`.

```rust
if row.used_at.is_some() {
    return Ok(StatusCode::NO_CONTENT); // idempotent
}
if ... code_hash != tokens::code_hash(user_id, code) { ... 401 ... }
```

**Trigger:** `POST /auth/verify {"token":"known@example.com:000000"}` for an already-verified account → 204, even though the code is wrong (hash never compared). Unknown e-mail → 401 `token_invalid`; pending expired → 401 `token_expired`.

**Consequence:** (a) false success for an arbitrary wrong code on a verified account; (b) an unauthenticated account-existence oracle — 204 = verified account, 401 = unknown/pending — contradicting the enumeration-safety goal in `auth-contract.md:15-16` (register/reset/login are careful, verify is not). Only the exact same token should be idempotent.

**Fix:** compare `row.code_hash` to `tokens::code_hash(user_id, code)` first (constant-time compare recommended), then return 204 when `used_at.is_some()`; return 401 `token_invalid` for a wrong code regardless of `used_at`. Add a regression test: verify with wrong code after successful verification → 401.

**Status:** VERIFIED.

---

### SV-7 — S3 — Per-IP rate limit trusts attacker-controlled `X-Forwarded-For`

**Where:** `server/src/auth/handlers.rs:610-619` (`client_ip` reads the rightmost `X-Forwarded-For` hop; falls back to `"local"`), `:101-113` (register: IP rule only), `:212-223` (login: IP + e-mail rules), `:358-366` (reset/request: e-mail rule only), `server/deploy/docker-compose.homelab.yml:30-32` (publishes `192.168.0.109:8090:8081`, direct to the app, bypassing Caddy), `server/src/auth/ratelimit.rs:3-4` (rows never pruned).

**Trigger:** anyone who can reach the app port directly (LAN `192.168.0.109:8090`, the dev `cargo run`, or any future proxy-less deployment) sends a different `X-Forwarded-For: <random>` per request. Public traffic via the Cloudflare tunnel is correctly keyed (cloudflared sets the header), and behind Caddy the rightmost hop is the appended client IP, so this is a trust-boundary dependency not enforced in code.

**Consequence:** the per-IP login flood cap (Argon2 work before hashing), the only register limit (10/h/IP), and storage control over `auth_attempts` are bypassable by rotating the header: unauthenticated Argon2 CPU/DB flood and unlimited account creation. `auth_attempts` grows without bound (code comment), and attacker-chosen keys amplify that. `reset/request` has no IP rule at all, so rotating addresses can spam reset mails across many victims (3/h per address) and invalidate victims' in-flight reset codes.

**Fix:** bind the server to loopback in the homelab/Caddy setups, or derive the key from `ConnectInfo<SocketAddr>` unless the peer is in a configured trusted-proxy set (axum `serve` with `into_make_service_with_connect_info`), plus a per-IP rule on `reset/request`. Add pruning for `auth_attempts`/`email_tokens`.

**Status:** VERIFIED.

---

### SV-8 — S3 — Rate-limit check-then-insert race

**Where:** `server/src/auth/ratelimit.rs:27-47` (`select count(*) ...` at `:29-35`, then `insert` at `:40-45`, both on `&PgPool` autocommit, no lock/transaction).

**Trigger:** N concurrent `POST /auth/login` (or register/reset) requests from the same IP/e-mail: each runs the count query before any insert commits, sees `hits < max`, and all proceed to Argon2/token issuance.

**Consequence:** the "rate limit before Argon2" property does not hold under concurrency; the cap can be overshot by the number of in-flight requests (bounded only by the 10-connection pool and client concurrency). Not an auth bypass by itself (e-mails are still per-account capped once rows land), but the flood protection is weaker than documented.

**Fix:** make the check+insert atomic, e.g. a single `insert into auth_attempts (key) select $1 where (select count(*) from auth_attempts where key = $1 and at > now() - interval '1 second' * $2) < $3 returning id`, with the two rules in one transaction (or take a per-key advisory lock); check `row` presence for the allowed result.

**Status:** VERIFIED.

---

### SV-9 — S3 — Unbounded `additions` array / unvalidated key strings

**Where:** `server/src/sync/handlers.rs:109-111` (only `shifts.len() > MAX_SHIFTS` is checked), `:156-164` (one `ADDITION_UPSERT` per item inside the transaction), `:58-64` (`month`, `payload`, `updated_at`), `:28-45` (`id`, `note` unbounded).

**Trigger:** `PUT /sync` with a 2 MB body (axum default `DefaultBodyLimit`, no explicit limit in `lib.rs`) containing tens of thousands of tiny additions `{"month":"x","payload":{},"updatedAt":<valid>}`. `month` is an arbitrary string; `note`/`id` are arbitrary-length strings.

**Consequence:** ~40k sequential SQL statements inside one transaction from one request; long-held connection/locks, client timeout, DB load; storage of arbitrary-size `note`/`id`/`month`. Bound to the caller's own `user_id` (no cross-user impact) but still a self-inflicted DoS amplifier, and the JSON body limit is the only bound (2 MB default).

**Fix:** cap `additions.len()` (e.g. 500 like shifts) with a documented error code, validate `month` as `^\d{4}-\d{2}$`, cap `id`/`note` lengths (e.g. 64/2000 chars), and/or insert additions in one `unnest()` statement.

**Status:** VERIFIED.

---

### SV-10 — S3 — Deleted user's access token: sync 500/200; erasure-log replay

**Where:** `server/src/sync/handlers.rs:102-107,174-181` (bearer only; no user-row lookup), `:231-242` (`user_id_from_bearer` validates JWT only), `server/migrations/0002_sync.sql:5` (`user_id ... references users(id)`), `server/src/auth/handlers.rs:642-651` (`delete_account` inserts erasure row then `delete from users where id = $1`, both bound to JWT `sub`).

**Trigger:** call `DELETE /account` (user row hard-deleted, cascades refresh/email tokens/shifts/settings/additions), then reuse the still-unexpired access JWT (≤15 min) against `/sync`. Pull: `SHIFTS_PULL` returns 0 rows → `200 {}` empty. Push: `SHIFT_UPSERT` violates the `user_id` FK → `ApiError::Internal` → `500 server_error`. Calling `DELETE /account` a second time with the same access token inserts another `erasure_log` row and returns 204 (the delete affects 0 rows; nothing checks it).

**Consequence:** contract-inconsistent auth failure (500 instead of 401) for a deleted/already-forged subject; `/me` correctly returns 401 in the same window (`auth/handlers.rs:482-490`). Duplicate erasure audit rows on replay. No cross-user access.

**Fix:** resolve the bearer to a live user (`select id from users where id = $1 and deleted_at is null`) in `user_id_from_bearer` / both sync handlers and return 401 `token_invalid`; in `delete_account` check the affected-row count / make `erasure_log` insertion conditional (e.g. `insert ... select $1 where exists(select 1 from users where id=$1)`), returning 204 only once.

**Status:** VERIFIED.

---

### SV-11 — S3 — Error-shape / status-code contract drift and weak e-mail validation

**Where:** `server/src/lib.rs:14-21` (no custom `JsonRejection`/`QueryRejection` mapping), `server/src/error.rs:71-79` (JSON body only for `ApiError`), `server/src/sync/handlers.rs:109-111` (`too_many_shifts`), `server/src/error.rs:50`, `server/src/auth/handlers.rs:98-100,589-592` (`valid_email` failure → `WeakPassword`), `docs/auth-contract.md:12-14`, `docs/sync-contract.md:30-37`.

**Trigger:** malformed JSON, wrong field type (e.g. `startMin:"x"`), missing `Content-Type`, or `?since=abc` → axum returns `400`/`415`/`422` with `text/plain` body (`Failed to deserialize...`), not the contract's `{"error","message"}`. `PUT /sync` with 501 shifts returns `400 {"error":"too_many_shifts"}`, a code not listed in `sync-contract.md`. Register with `{"email":"a@b","password":"correct horse battery"}` or `{"email":"@@","password":"..."}` passes `valid_email` (`len>=3 && contains('@')`, `:590-592`); `{"email":"nope",...}` returns `weak_password` ("password must be at least 10 characters") even when the password is fine.

**Consequence:** clients/tests that parse the error code get no `error` field on malformed requests (`AuthClient.failure()` falls back to `http_422`), and the 501-shift rule exists only in code. Weak e-mail validation allows syntactically invalid addresses into `users`/rate-limit keys (`a@b`, `@@`), though verification codes still gate login. The `weak_password`-for-bad-email choice is a deliberate workaround for the contract having no `invalid_email` code (comment at `:589`), but the message is misleading.

**Fix:** add an axum rejection mapper so `JsonRejection`/`QueryRejection` produce `{"error":"invalid_request","message":_}` (401/400 as appropriate) or extend the contract; document `too_many_shifts` in `sync-contract.md`; either add `invalid_email` to the contract or tighten `valid_email` (one `@`, non-empty local/domain, no whitespace) while keeping the documented status.

**Status:** VERIFIED.

---

### SV-12 — S3 — Contract/README drift (sync wire description, base path)

**Where:** `docs/auth-contract.md:72-80`; `docs/sync-contract.md:6-10,27,41-47`; `server/src/sync/handlers.rs:26-100`; `README.md:91`; `app/build.gradle:19-27`; `app/src/main/java/pl/godzinywyplaty/auth/AuthApi.kt:50-61`; `PROGRESS.md:45`.

**Trigger:** reading `auth-contract.md` §Sync and following it ("`GET /sync?since=<iso>` → `{"server_time": "...", "shifts": [...]}`", "`PUT /sync {"shifts":[...]}` → `{"applied": n, "conflicts": n}`" with ISO `updatedAt`) contradicts both the server (`since` is `i64` `server_seq`; `applied`/`conflicts` are arrays of ids; `updatedAt` is epoch ms; response has `next`, `serverTime`, `settings`, `additions`) and `sync-contract.md` and the 1.3.1 client. README's "Base path" paragraph claims the app is compiled with `/api/v1` and a proxy must strip it; the 1.3.1 APK was built with `AUTH_BASE_URL=https://godziny.nazarii.space` (host root, no prefix) and the server routes are at the root, so no rewrite is needed — the paragraph is stale and misleading for operators.

**Consequence:** doc-only; an operator following `auth-contract.md` or README builds a broken client/proxy. The server itself matches `sync-contract.md` and the shipped client.

**Fix:** replace `auth-contract.md` §Sync (lines 72-80) with a pointer to `sync-contract.md`; update README's base-path paragraph to the current rule (routes at the base URL root; `-PauthBaseUrl` is the full base, no `/api/v1`).

**Status:** VERIFIED.

---

### SV-13 — S3 — Verification/reset codes go to stdout only (known G-V3)

**Where:** `server/src/auth/handlers.rs:622-624` (`println!("[gw-mail] {kind} code for {email}: {code}")`), called at `:138` and `:395`; `server/README.md` "Where the dev code appears"; `PROGRESS.md:6` ("mail transport (owner: off)").

**Trigger:** any registration or password reset on the deployed homelab server (`server/deploy/docker-compose.homelab.yml`, no SMTP/mailer wired; Mailpit exists only in the dev compose).

**Consequence:** codes are written to container stdout (`docker logs gw-server`), visible to anyone with log access, and no e-mail reaches the user — non-owner users cannot complete registration (documented as open G-V3 in `PROGRESS.md` and `bug-hunt-2026-12-16`). Not a code bug, but a shipped-deployment security/functional gap; combined with SV-3 an expired/attacked account is unrecoverable.

**Fix:** wire an SMTP/provider mailer behind a `MAIL_*` env, stop logging codes when a real mailer is configured (keep the println only in dev), and rotate any codes that may have appeared in shared logs.

**Status:** VERIFIED (known/accepted — recorded for completeness).

---

### SV-14 — S3 — Tests silently skip when `DATABASE_URL` is unset

**Where:** `server/tests/sync.rs:44-48` (`let Ok(url) = env::var("DATABASE_URL") else { eprintln!("skipping"); return None; }` and every test returns early), `server/tests/health.rs:13-17` same pattern, `server/tests/auth.rs:113+` uses `#[sqlx::test]` (which requires a database and fails without one).

**Trigger:** `cargo test` in an environment without `DATABASE_URL`.

**Consequence:** the 9 sync tests and 1 health test report `ok` while doing nothing; the 6 auth tests error. A CI run without Postgres can look mostly green (10 passes) and hide all sync coverage, while the readme counts "20 tests". This is test-harness hygiene, not a runtime bug.

**Fix:** make the skipped path `panic!`/`#[ignore]`-annotated or fail the suite when `DATABASE_URL` is absent; align auth/sync/health on one policy.

**Status:** VERIFIED.

## Contract mismatches (summary)

| # | Contract | Implementation | Finding |
|---|---|---|---|
| 1 | `sync-contract.md:32-34`: apply when `incoming.updated_at >= existing.updated_at`; tie → deleted wins | `sync/handlers.rs:258-259`: `>` for live rows, `=` only when incoming `deleted` | SV-1 |
| 2 | `auth-contract.md:48`: reuse of rotated refresh token → 401 + whole family revoked | `auth/handlers.rs:291-307`: 60 s grace returns 200 + new token; expiry checked first (`:287-289`) | SV-5 |
| 3 | `auth-contract.md:12-14`: errors are `{"error","message"}` | axum rejections are plain text; no mapper in `lib.rs` | SV-11 |
| 4 | `sync-contract.md`: only `invalid_timestamp` documented | `too_many_shifts` returned (`sync/handlers.rs:109-111`, `error.rs:50`) | SV-11 |
| 5 | `auth-contract.md:72-80`: sync wire is ISO-stamped / numeric counts | server + client use `server_seq` cursor, id arrays, ms timestamps | SV-12 |
| 6 | `README.md:91`: client compiled with `/api/v1`, proxy must strip | 1.3.1 built with `https://godziny.nazarii.space` (root); `app/build.gradle:19-27` has no prefix | SV-12 |
| 7 | `auth-contract.md:15-16`: enumeration safety | `/auth/verify` distinguishes verified accounts (204) from unknown (401) | SV-6 |
| 8 | `auth-contract.md:22`: register takes `locale` | server ignores it (serde ignores unknown fields) — harmless | checked clean |

## Authorization check (SQL + bindings)

No cross-user access found. Every handler derives the user id from the JWT `sub` (`tokens::access_subject`, `tokens.rs:44-55`) or from a row matched by a secret, and every user-scoped statement binds it. No SQL string interpolation exists; the only `format!` calls build rate-limit keys (`ratelimit.rs:14-23`), never SQL.

- **`GET /me`** — `auth/handlers.rs:482-487`: `select email, email_verified_at from users where id = $1 and deleted_at is null`, `.bind(user_id)` where `user_id` comes from `access_subject(...)` at `:477`.
- **`DELETE /account`** — `auth/handlers.rs:643-650`: `insert into erasure_log (user_id) values ($1)` `.bind(user_id)` and `delete from users where id = $1` `.bind(user_id)`, both from `access_subject` at `:637`.
- **`PUT /sync` shifts** — `sync/handlers.rs:244-261`: `insert into shifts (user_id, id, ...) values ($1, ...) on conflict (user_id, id) do update ...`, `.bind(user)` at `:129`; `user` from `user_id_from_bearer` at `:107`.
- **`PUT /sync` settings** — `sync/handlers.rs:263-271`: `insert into user_settings (user_id, payload, updated_at) values ($1, $2, $3) on conflict (user_id) do update ...`, `.bind(user)` at `:150`.
- **`PUT /sync` additions** — `sync/handlers.rs:273-281`: `insert into month_additions (user_id, month, payload, updated_at) values ($1, $2, $3, $4) on conflict (user_id, month) do update ...`, `.bind(user)` at `:158`.
- **`GET /sync` shifts** — `sync/handlers.rs:283-289`: `select ... from shifts where user_id = $1 and server_seq > $2 order by server_seq asc limit $3`, `.bind(user)` `:184`, `.bind(since)` `:185`, `.bind(limit + 1)` `:186`.
- **`GET /sync` settings** — `sync/handlers.rs:291-295`: `select payload, updated_at, server_seq from user_settings where user_id = $1 and server_seq > $2`, `.bind(user)` `:195`, `.bind(since)` `:196`.
- **`GET /sync` additions** — `sync/handlers.rs:297-302`: `select month, payload, updated_at, server_seq from month_additions where user_id = $1 and server_seq > $2 order by server_seq asc`, `.bind(user)` `:200`, `.bind(since)` `:201`.
- **`POST /auth/refresh`** — `auth/handlers.rs:275-283`: `select t.id, t.user_id, t.family, ... from refresh_tokens t join users u on u.id = t.user_id where t.token_hash = $1 and u.deleted_at is null for update of t`, `.bind(&hash)` `:281`; the capability is the 256-bit refresh token; `user_id`/`family` come only from the matched row, never from the request. `revoke_family` binds `row.family` (`:552`/`:299`).
- **`POST /auth/logout`** — `auth/handlers.rs:341-348`: `update refresh_tokens set revoked_at = clock_timestamp() where family = (select family from refresh_tokens where token_hash = $1) and revoked_at is null`, `.bind(hash)` `:346`; only the family of the presented token.
- **`POST /auth/verify`** — `auth/handlers.rs:152-199`: user id from `select id from users where email = $1 and deleted_at is null` `.bind(normalize_email(email))` `:154`; token row `where user_id = $1 and kind = 'verify'` `.bind(user_id)` `:166`; updates `where id = $1` bound to `row.id` (`:183`, `:191`, `:197`). A code hash is salted with that user id (`tokens.rs:76-82`), so user A's code cannot match user B.
- **`POST /auth/reset/confirm`** — `auth/handlers.rs:409-463`: user by `email = $1` `.bind(normalize_email(email))` `:411`; row `where user_id = $1 and kind = 'reset'` `.bind(user_id)` `:423`; `update users set password_hash = $1 where id = $2` `.bind(user_id)` `:451`; token `where id = $1` `.bind(row.id)` `:454`; revoke `where user_id = $1` `.bind(user_id)` `:461`.
- **`POST /auth/login`** — `auth/handlers.rs:230-236`: user by `email = $1 and deleted_at is null` `.bind(&email)` `:234`; `user_id` from the matched row after Argon2 verify.
- **`POST /auth/register`** — `auth/handlers.rs:117-136`: inserts the new `users` row and `email_tokens` row bound to that returned `user_id`; no client-supplied id.

## Checked clean / non-blocking notes

- **SQL injection:** none. All statements are static `&str` constants/literals with `$n` binds (`sync/handlers.rs:244-302`, all auth handlers); no `format!` into SQL.
- **Argon2:** Argon2id v0x13, `m=19456 KiB, t=2, p=1` (`auth/handlers.rs:558-562`) — OWASP baseline; 16-byte `OsRng` salt per hash (`:565`); verification parses the PHC string (`:575-583`); password min 10 chars / max 256 bytes on register and reset (`:585-587`); login does not enforce the max on input (bounded by the 2 MB body limit) but only verifies against the stored hash.
- **JWT validation:** `Validation::new(Algorithm::HS256)` + `DecodingKey::from_secret` (`tokens.rs:44-55`) pins the algorithm (no `alg:none`/RS256 confusion), requires and checks `exp`, and `sub` is a typed `Uuid` in `Claims` (`:17-21`) so a missing/malformed subject fails deserialization → `token_invalid`. Note: `jsonwebtoken 9.3.1` default leeway is 60 s (`validation.rs:120`), so an access token is accepted up to 60 s past `exp`; minor against the "expired → token_expired" expectation.
- **Token material:** refresh tokens are 32 bytes `OsRng` → 64-char hex, stored only as SHA-256 (`tokens.rs:57-66`, `migrations/0001_auth.sql:14-23` unique hash); verify/reset codes are 6 digits from `OsRng` (`tokens.rs:68-73`), stored as `sha256("<user_id>:<code>")` with 15-min TTL and 5-attempt cap (`tokens.rs:12-13`, `handlers.rs:162-188`). Code comparison is not constant-time (`Vec<u8> !=`), but the 5-attempt online cap makes remote timing impractical (note only).
- **Auth flow / enumeration:** register always returns the same 202 body even for an existing address and does no mail on conflict (`handlers.rs:140-144`); reset/request always returns 202 for valid/invalid/unknown (`:371-398`); login returns identical 401 `invalid_credentials` for unknown e-mail and wrong password and performs a dummy Argon2 hash for unknown e-mail (`:238-243`); `not_verified` is only returned after the password matches (`:244-249`); rate limiting runs before Argon2 (`:210-228`). Exceptions: SV-3, SV-6.
- **Password reset:** reset/request invalidates prior unused reset rows before inserting a new one (`:380-394`); reset/confirm requires the hash to match, marks the row used (single-use, no idempotency), changes the password, and revokes all refresh tokens for the user (`:447-464`); stale reset rows cannot be replayed.
- **Refresh rotation (happy path):** `SELECT ... FOR UPDATE OF t` (`:279`) serializes concurrent rotations of the same token; the used token is revoked (`:309-312`); logout revokes the family (`:341-348`); reset revokes every family (`:457-463`); user deletion cascades all tokens (`migrations/0001_auth.sql:16,29`). Exceptions: SV-5.
- **Sync timestamps/size:** 2020-01-01 floor `1_577_836_800_000` and +5 min skew ceiling (`sync/handlers.rs:21-24`) are checked for every shift, settings doc, and addition before any write, rejecting the whole request with `400 invalid_timestamp` (`:112-121,222-228`); shift count capped at 500 (`:109-111`); pull `since` clamped ≥ 0 and `limit` clamped 1..500 (`:180-181`); rows are paginated with `limit+1` lookahead (`:183-190`); `settings`/`additions` use `>=` so equal-timestamp re-push is accepted (`:270,280`) — matches the contract; tombstones are returned with `deleted:true` and a fresh `server_seq` and a same-ms edit cannot resurrect them (`:258-259` tie branch, tests `tie_with_deleted_wins`). Exceptions: SV-1, SV-2, SV-9.
- **Migrations vs code:** all columns/PKs/indexes referenced by handlers exist and match: `users(id,email,password_hash,email_verified_at,deleted_at)`, `refresh_tokens(id,user_id,token_hash,family,issued_at,expires_at,revoked_at,user_agent)`, `email_tokens(id,user_id,kind,code_hash,expires_at,used_at,attempts)`, `auth_attempts(key,at)`, `erasure_log(user_id)`, `shifts(user_id,id,...,server_seq)` PK `(user_id,id)`, `user_settings` PK `user_id`, `month_additions` PK `(user_id,month)`, sequence `server_seq`; `on conflict` targets match those PKs/unique constraints; FKs cascade on user delete; `email_tokens.kind` check matches `'verify'/'reset'`. `sqlx::migrate!("./migrations")` runs on boot (`main.rs:21`) and in tests.
- **Health:** `GET /health` → 200 `{"ok":true,"db":true}` / 503 `{"ok":false,"db":false}` on DB error, logs the error server-side only, no auth required (`lib.rs:29-39`).
- **CORS / CSRF:** no CORS layer (native Android client, no browser origin needed); bearer tokens in headers, no cookies → no CSRF surface. Checked clean.
- **Request body limit:** no explicit `DefaultBodyLimit`, so axum 0.7's 2 MB default applies to `Json` extractors — pathological JSON is bounded; only the `additions` count (SV-9) turns that into many queries.
- **Deploy artifacts:** `server/Dockerfile` runs as non-root uid 10001, no secrets baked, copies `src`/`migrations`/lockfile, no `HEALTHCHECK` (db has one in compose); `server/.dockerignore` excludes tests/docs/deploy/`.env*` except `.env.example`; dev `docker-compose.yml` holds only dev credentials (`gw`/`gw`) and no app service; `deploy/Caddyfile` proxies `/health` and everything to `127.0.0.1:8081`; `deploy/gw-server.service` runs as `gw` with `ProtectSystem=strict`, `EnvironmentFile=/etc/gw-server.env`, `BIND=127.0.0.1:8081` in `.env.example`. Homelab compose publishes `192.168.0.109:8090:8081` directly (no Caddy; TLS terminated at the Cloudflare tunnel) — that is the XFF trust prerequisite for SV-7 and the plaintext-on-LAN note in `PROGRESS.md:34`.
- **1.3.1 client wire compatibility:** route names `/auth/register|verify|login|refresh|logout|reset/request|reset/confirm`, `/me`, `DELETE /account`, `PUT|GET /sync` all match `AuthClient.kt:79-158`, `SyncEngine.kt:59-68`, `auth/mod.rs:16-27`, `sync/mod.rs:10`; JSON field names (`startMin`, `endMin`, `breakMin`, `paidBreak`, `updatedAt`, `deleted`, `serverTime`, `next`, `applied`, `conflicts`, `settings.payload`, `additions[].month/payload/updatedAt`) match `Shift.toWire()`/`toShift()` (`SyncEngine.kt:147-172`) and server `#[serde(rename_all="camelCase")]`; base path is the host root (`PROGRESS.md:45`: `https://godziny.nazarii.space`), matching the router. The client sends `locale` on register, ignored harmlessly. No wire break found; behavioral issues are SV-1 (conflict storms), SV-3/SV-13 (verify/reset usability), SV-6/SV-11 (error shape on malformed requests).
- **Error enum vs contract:** `invalid_credentials`, `weak_password`, `token_expired`, `token_invalid`, `rate_limited`, `not_verified`, `server_error` map to the documented codes/statuses (`error.rs:24-53`); `email_taken` exists but is never returned (as documented); `invalid_timestamp`/`too_many_shifts` covered above. `ApiError::Internal` logs `sqlx::Error` and returns opaque `server_error` (no detail leak).
- **Panics:** no `unwrap`/`expect` on request-controlled data; the two `expect`s are on constant Argon2 params (`handlers.rs:560`) and on `refresh_hash(new_refresh)` where `new_refresh` is always 64 hex chars (`:528`).
- **Timing/side channels:** verify/reset hash comparisons are plain `!=`; reset/request does DB work only for known addresses (timing difference of one insert + `dev_mail` println, small); login dummy hash equalizes unknown-e-mail cost. Noted, not rated.
- **`email_verified_at`/`deleted_at` usage:** `deleted_at` is only ever checked, never set (account deletion is a hard delete; `erasure_log` records the id). Consistent with the comment at `handlers.rs:626-627`; no soft-delete path to confuse.
- **`PUBLIC_BASE_URL`, `BIND`:** `PUBLIC_BASE_URL` is unused by code (documented "reserved"); `BIND` default `0.0.0.0:8081` (dev; deploy example uses `127.0.0.1:8081`).

## VERIFY

- Every `file:line` citation in this report was checked against the working tree at revision `6d573b5` (line exists and matches the quoted content); no source file was modified.
- Authorization claims quote the SQL text and the `.bind(...)` line for each handler (section "Authorization check").
- No code edits, commits, or test runs were made. Only `docs/audit-2026-12-29/server.md` and the handoff file were written.
- Not executed (static read-only audit): dynamic confirmation of SV-1/SV-2 interleavings against Postgres; findings are code-evident and marked VERIFIED on that basis.
