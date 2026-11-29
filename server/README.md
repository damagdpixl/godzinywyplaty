# gw-server

axum + SQLx backend for auth and sync. Contracts: `docs/auth-contract.md`,
`docs/sync-contract.md`. Dev port is **8081** (8080 is taken on the dev box). This is a development
build: no production host, no TLS, no mail provider.

## Stack

- `axum` 0.7 + `tokio`
- `sqlx` 0.7 (`runtime-tokio-rustls`, Postgres, migrations run on boot)
- `argon2`, `jsonwebtoken`, `sha2`, `rand`
- Postgres 16 on host port **5433**, Mailpit UI on **8025** (SMTP **1025**)

## Run

From anywhere:

```sh
git clone https://github.com/damagdpixl/godzinywyplaty
cd godzinywyplaty/server
docker compose up -d
cargo run
curl -s http://localhost:8081/health
```

`docker compose up -d` starts Postgres 16 on **5433** (user/db/password `gw`) and Mailpit on **8025**
(SMTP **1025**). `cargo run` applies `migrations/` and listens on `0.0.0.0:8081`. No env is required.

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
| `JWT_SECRET` | `dev-only-insecure-secret-change-me` | HS256 signing key — **must** be set outside dev |
| `BIND` | `0.0.0.0:8081` | listen address |
| `ACCESS_TTL_SECS` | `900` | access token lifetime |
| `REFRESH_TTL_SECS` | `2592000` | refresh token lifetime (30 days) |
| `PUBLIC_BASE_URL` | `http://localhost:8081` | reserved; nothing reads it yet |

## Postgres

```sh
docker compose exec db psql -U gw -d gw
docker compose exec db psql -U gw -d gw -c '\dt'
docker compose exec db psql -U gw -d gw -c 'select * from _sqlx_migrations;'
```

## Tests

20 tests: 16 integration (`sqlx::test`, one isolated database each) and 4 unit. Integration tests are
skipped when `DATABASE_URL` is unset, so run them against the compose database:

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
and verify is idempotent. Mailpit is started by compose for later, but nothing speaks SMTP to it yet.

## Base path

Routes are served at the root: `/health`, `/auth/*`, `/sync`. The Android app is compiled with
`AUTH_BASE_URL = http://10.0.2.2:8081/api/v1` (`app/.../auth/AuthApi.kt`), so a reverse proxy must
strip `/api/v1` until the two are aligned.

## Container image

```sh
docker build -t gw-server .
docker run --rm -p 8081:8081 -e DATABASE_URL=postgres://gw:gw@host.docker.internal:5433/gw gw-server
```

## Layout

```
src/main.rs      boot: tracing, pool, migrations, listen
src/lib.rs       app(): /health + auth::routes() + sync::routes()
src/config.rs    env -> Config (dev defaults)
src/state.rs     AppState { pool, cfg }
src/error.rs     ApiError -> {"error","message"} per contract
src/auth/        handlers.rs, tokens.rs, ratelimit.rs (routes() -> Router<AppState>)
src/sync/        handlers.rs for GET/PUT /sync
migrations/      0001_auth.sql, 0002_sync.sql
tests/           auth.rs, sync.rs, health.rs
```
