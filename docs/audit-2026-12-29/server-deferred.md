# SERVER deferred fixes — audit 2026-12-29 (SV-7 code, SV-8, SV-11, SV-14)

Area: `server/**`, `docs/auth-contract.md`, `docs/sync-contract.md`, this report. The core shared
pieces are in `server/src/extract.rs` (JSON rejections + peer-address keying), `server/src/error.rs`
(`bad_request` and `invalid_email` codes), and `server/src/auth/ratelimit.rs` (atomic counters).

| item | files | test | evidence |
|---|---|---|---|
| SV-8 — atomic rate limit | `server/src/auth/ratelimit.rs` | `server/tests/ratelimit.rs::concurrent_allow_never_exceeds_the_cap` (new); `blocked_request_records_no_partial_hits`; existing `login_rate_limit_kicks_in_after_five_tries` | `allow()` now takes a per-key `pg_advisory_xact_lock(hashtextextended(key, 0::bigint))` (keys sorted/deduped) and runs every rule's count + inserts in one transaction; a blocked rule rolls back so no partial hits land. The concurrency test releases 24 synchronized tasks against `max = 3`: exactly 3 are allowed and exactly 3 rows exist (pool default is 10 connections, so the old count-then-insert ran well past 3). |
| SV-11 — JSON error contract + e-mail validation | `server/src/error.rs`, `server/src/extract.rs` (new), `server/src/auth/handlers.rs`, `server/src/sync/handlers.rs`, `docs/auth-contract.md`, `docs/sync-contract.md` | `server/tests/auth.rs::malformed_json_rejections_are_json_bad_request`, `invalid_email_returns_documented_code`; `server/tests/sync.rs::malformed_query_is_json_bad_request`; unit `auth::handlers::tests::valid_email_*` (3) | `ApiJson<T>`/`ApiQuery<T>` map axum `JsonRejection`/`QueryRejection` to `400 {"error":"bad_request","message":<rejection text>}`; every JSON/body and query extractor on `/auth/*` and `/sync` uses them. `valid_email` requires one `@`, non-empty bounded local/domain, no whitespace/control chars, an ASCII local part and dotted domain labels (no leading/trailing `-`). Register/reset-request return `400 invalid_email` for malformed addresses, `weak_password` stays for short passwords. Both contracts list `invalid_email` and `bad_request` and document the rejection shape; auth-contract now documents rate limits. |
| SV-14 — tests fail without `DATABASE_URL` | `server/tests/sync.rs`, `server/tests/health.rs`, `server/README.md` | no-DB probe: `cargo test --no-fail-fast` without `DATABASE_URL` | `setup()`/`health_reports_db` no longer return early: `database_url()` panics with `DATABASE_URL is not set: start the test database with 'cd server && docker compose up -d db', then rerun with ... (see server/README.md)`. Measured no-DB run: unit 20 passed; `tests/auth.rs` 15 failed, `tests/health.rs` 1 failed (explicit panic message), `tests/ratelimit.rs` 3 failed, `tests/sync.rs` 17 failed (explicit panic message each), exit code 101. README Tests section states all DB tests require `DATABASE_URL`, never skip, and lists 56 tests. |
| SV-7 — peer-address trust boundary (code part) | `server/src/config.rs` (`GW_TRUST_PROXY`), `server/src/main.rs` (`into_make_service_with_connect_info::<SocketAddr>()`), `server/src/extract.rs` (`PeerAddr`, `client_ip`), `server/src/auth/handlers.rs` (register/login/reset), `server/src/auth/ratelimit.rs` (pruning), `server/deploy/*`, `server/README.md`, `docs/auth-contract.md` | unit `extract::tests::*` (7: untrusted ignores XFF, trusted uses rightmost, invalid/absent XFF falls back to peer, missing peer → `local`, IPv4/IPv6 canonical); `server/tests/auth.rs::login_ip_limit_uses_tcp_peer_not_forwarded_for`, `trusted_proxy_uses_rightmost_forwarded_for_hop`, `reset_request_has_per_ip_limit`; `server/tests/ratelimit.rs::allow_prunes_attempts_older_than_the_window` | Default (`GW_TRUST_PROXY` unset/0): key is the TCP peer IP from `ConnectInfo`; rotating `X-Forwarded-For` and e-mail no longer creates fresh buckets (6th login is 429). With `GW_TRUST_PROXY=1`: rightmost XFF hop is used (changing left hops stays in one bucket; a different rightmost IP is a separate bucket); unparseable XFF falls back to the peer. `reset/request` gained a per-IP rule (10/hour alongside 3/hour per e-mail). `allow()` deletes expired rows for the checked keys and globally sweeps rows older than the 1-hour max window. `deploy/docker-compose.homelab.yml` passes `GW_TRUST_PROXY` (default 0) and comments, `Caddyfile`/`.env.example`/`gw-server.service` document `GW_TRUST_PROXY=1` behind Caddy, README documents the trust model. |
| SV-7 — remaining owner-infra hardening | `server/deploy/docker-compose.homelab.yml` (comment), `server/deploy/Caddyfile` (comment), `server/README.md` §Client IPs and reverse proxies | doc/comment check | Recorded as owner infra: homelab still publishes `192.168.0.109:8090:8081` directly on the LAN; harden by binding `127.0.0.1:8090:8081` and putting Caddy (or another proxy that appends `X-Forwarded-For`) in front, then set `GW_TRUST_PROXY=1`. While the port is LAN-reachable, leaving `GW_TRUST_PROXY` at 0 keeps XFF spoofing impossible (but plaintext on LAN remains, BD-17). |

## Verification (actual run)

```sh
cd D:/Ai/projects/godzinywyplaty && docker compose -f server/docker-compose.yml up -d db   # (run from server/)
docker run --rm --network host \
  -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-server-deferred-target:/target -v gw-server-registry:/usr/local/cargo/registry \
  -w /src -e CARGO_TARGET_DIR=/target \
  -e DATABASE_URL=postgres://gw:gw@localhost:5433/gw \
  rust:1.99-bookworm cargo test
```

Result: **56 passed, 0 failed, 0 ignored** (baseline was 37; +19 new tests):

- lib unit tests: 20 passed (10 existing + 7 `extract` + 3 `valid_email`)
- `tests/auth.rs`: 15 passed (10 existing + 5 new)
- `tests/health.rs`: 1 passed
- `tests/ratelimit.rs`: 3 passed (new)
- `tests/sync.rs`: 17 passed (16 existing + 1 new)
- doc-tests: 0

No-DATABASE_URL probe (same container/volumes, no `DATABASE_URL`): `cargo test --no-fail-fast`
exited 101; 20 unit passed, `tests/auth.rs` 15 failed, `tests/health.rs` 1 failed, `tests/ratelimit.rs`
3 failed, `tests/sync.rs` 17 failed. Health/sync panic text: `DATABASE_URL is not set: start the test
database with \`cd server && docker compose up -d db\`, then rerun with
\`DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test\` (see server/README.md)`.

Doc checks: `docs/auth-contract.md` lists `invalid_email`, `bad_request`, the JSON rejection rule and
rate-limit table; `docs/sync-contract.md` documents the `bad_request` rejection shape and integer
`since`; `server/README.md` documents `GW_TRUST_PROXY`, fail-loud tests and 56 tests. No wire shape,
route, or state field changed otherwise.

## Notes / not touched

- No schema change: `auth_attempts(key, at)` index already serves the per-key prune; the global sweep
  filters on `at` over a table now bounded by roughly one hour of attempts.
- `SV-13` (dev mailer) stays by design; `SV-2` was already fixed in the preceding commit.
- App/core files in the working tree belong to other parallel parts and were not edited or staged.
