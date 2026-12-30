# gw-server

axum + SQLx backend for auth and sync. Contracts: `docs/auth-contract.md`,
`docs/sync-contract.md`. Dev port is **8081** (8080 is taken on the dev box). Published at
`https://godziny.nazarii.space` (Cloudflare tunnel → homelab `192.168.0.109:8090`); the server
process itself has no TLS and no mail provider.

## Stack

- `axum` 0.7 + `tokio`
- `sqlx` 0.8 (`runtime-tokio-rustls`, Postgres, migrations run on boot)
- `argon2`, `jsonwebtoken`, `sha2`, `rand`
- Postgres 16 on host port **5433**, Mailpit UI on **8025** (SMTP **1025**)

## Run

From anywhere:

```sh
git clone https://github.com/damagdpixl/godzinywyplaty
cd godzinywyplaty/server
docker compose up -d
GW_DEV_MODE=1 cargo run
curl -s http://localhost:8081/health
```

`docker compose up -d` starts Postgres 16 on **5433** (user/db/password `gw`) and Mailpit on **8025**
(SMTP **1025**). `cargo run` applies `migrations/` and listens on `0.0.0.0:8081`. For local dev use
`GW_DEV_MODE=1 cargo run`, which allows the dev defaults; without `GW_DEV_MODE=1`, `JWT_SECRET` must
be set explicitly to a random value of at least 32 characters or the server refuses to start
(an empty, default, `CHANGE_ME…` or shorter secret aborts boot).

## Smoke test

```sh
curl -s http://localhost:8081/health
# {"ok":true,"db":true}

curl -s -X POST http://localhost:8081/auth/register \
  -H 'content-type: application/json' \
  -d '{"email":"dev@example.com","password":"correct horse battery"}'
# {"status":"pending_verification"}

# replace 042531 with the code printed by cargo run
curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8081/auth/verify \
  -H 'content-type: application/json' -d '{"token":"dev@example.com:042531"}'
# 204

curl -s -X POST http://localhost:8081/auth/login \
  -H 'content-type: application/json' \
  -d '{"email":"dev@example.com","password":"correct horse battery"}'
# {"access":"<jwt>","refresh":"<64 hex>","expires_in":900,"user":{...}}
```

## Environment

| variable | default | meaning |
|---|---|---|
| `DATABASE_URL` | `postgres://gw:gw@localhost:5433/gw` | Postgres DSN |
| `JWT_SECRET` | `dev-only-insecure-secret-change-me` | HS256 signing key — outside dev it must be set to a random value of ≥32 chars (empty/default/`CHANGE_ME`/short secrets abort startup) |
| `GW_DEV_MODE` | unset | `1` allows the dev default `JWT_SECRET` for local `cargo run` |
| `BIND` | `0.0.0.0:8081` | listen address |
| `GW_TRUST_PROXY` | unset (`0`) | `1` trusts the rightmost `X-Forwarded-For` hop for per-IP limits; only behind a proxy that appends the real peer address (see below) |
| `ACCESS_TTL_SECS` | `900` | access token lifetime |
| `REFRESH_TTL_SECS` | `2592000` | refresh token lifetime (30 days) |
| `PUBLIC_BASE_URL` | `http://localhost:8081` | reserved; nothing reads it yet |

## Postgres

```sh
docker compose exec db psql -U gw -d gw
docker compose exec db psql -U gw -d gw -c '\dt'
docker compose exec db psql -U gw -d gw -c 'select * from _sqlx_migrations;'
```

## Client IPs and reverse proxies

Per-IP rate limits (login, register, reset/request) key on the TCP peer address that axum exposes
through `ConnectInfo` (`into_make_service_with_connect_info::<SocketAddr>()` in `src/main.rs`).
`X-Forwarded-For` is ignored by default, so a caller reaching the process directly cannot mint a
fresh IP bucket by rotating the header.

Set `GW_TRUST_PROXY=1` only when every request arrives through a reverse proxy that appends the real
client address to `X-Forwarded-For` (the Caddyfile in `deploy/` and cloudflared do). The rightmost
hop is then used; an unparseable value falls back to the TCP peer.

### Deployment hardening still open (owner infra)

- The homelab compose file publishes `192.168.0.109:8090:8081` directly on the LAN, bypassing Caddy.
  With `GW_TRUST_PROXY` unset this is spoof-resistant (peer-keyed) but plaintext on the LAN. Harden it
  by binding the port to loopback (`127.0.0.1:8090:8081`) and putting Caddy (or another proxy that
  appends `X-Forwarded-For`) in front; only then set `GW_TRUST_PROXY=1`.
- If cloudflared connects to the published LAN port from another host while `GW_TRUST_PROXY` is
  unset, all public traffic shares the proxy's peer address as one IP bucket. Prefer the loopback +
  Caddy layout above; enabling `GW_TRUST_PROXY=1` while the port is still LAN-reachable lets LAN
  clients spoof the header again.
- `deploy/.env.example` (Caddy + systemd layout, `BIND=127.0.0.1:8081`) sets `GW_TRUST_PROXY=1`.

## Tests

57 tests: 36 integration (`tests/auth.rs`, `tests/health.rs`, `tests/ratelimit.rs`, `tests/sync.rs`)
and 21 unit. Every database-backed test requires `DATABASE_URL` and fails loudly when it is unset —
none silently pass or skip. Start Postgres with `docker compose up -d db` (from `server/`) and run
against the compose database:

```sh
DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test
```

## Where the dev code appears

There is no mail provider. `dev_mail()` in `src/auth/handlers.rs` prints to the `cargo run` terminal:

```
[gw-mail] verify code for dev@example.com: 042531
[gw-mail] reset code for dev@example.com: 118204
```

`POST /auth/verify` and `POST /auth/reset/confirm` take `{"token":"<email>:<6 digits>"}` — the user
types only the digits, the client joins them with the address. Codes live 15 minutes, allow 5 attempts,
and verify is idempotent only for the same code. Re-registering an unverified address reissues a
verify code with the same `202` answer; a successful `reset/confirm` also marks the e-mail verified.
Mailpit is started by compose for later, but nothing speaks SMTP to it yet.

## Base path

Routes are served at the root: `/health`, `/auth/*`, `/sync`. Release 1.3.1 is built with
`AUTH_BASE_URL=https://godziny.nazarii.space` (routes at the root, no path prefix); debug builds default to
`http://10.0.2.2:8081` (`app/.../auth/AuthApi.kt`). No reverse-proxy path strip is needed.

## Container image

```sh
docker build -t gw-server .
docker run --rm -p 8081:8081 -e DATABASE_URL=postgres://gw:gw@host.docker.internal:5433/gw \
  -e JWT_SECRET="$(openssl rand -hex 32)" gw-server
```

## Layout

```
src/main.rs      boot: tracing, pool, migrations, listen
src/lib.rs       app(): /health + auth::routes() + sync::routes()
src/config.rs    env -> Config (dev defaults)
src/state.rs     AppState { pool, cfg }
src/error.rs     ApiError -> {"error","message"} per contract
src/extract.rs   ApiJson/ApiQuery (JSON rejection shape) + PeerAddr/client_ip (XFF trust)
src/auth/        handlers.rs, tokens.rs, ratelimit.rs (routes() -> Router<AppState>)
src/sync/        handlers.rs for GET/PUT /sync
migrations/      0001_auth.sql, 0002_sync.sql
tests/           auth.rs, sync.rs, health.rs, ratelimit.rs
```
