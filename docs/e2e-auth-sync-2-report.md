# E2E auth + sync check — attempt 2 (existing verified account)

Date: 2026-11-29
Task file: `docs/cli-task-e2e-2.md`
Verdict: **BLOCKED at step 2 (login). Stopped as instructed.**

## On-screen error (step 2)

> **Nie udało się zalogować. Sprawdź e-mail i hasło.**
> ("Could not log in. Check your e-mail and password.")

Captured in `docs/screenshots/auth-login-404-error.png` (email + password visible, red error line).

## Last 5 lines of `$TMPDIR/gw-server.log` at failure

```
2026-11-29T03:01:34.863962Z DEBUG request{method=POST uri=/api/v1/auth/login version=HTTP/1.1}: tower_http::trace::on_request: started processing request
2026-11-29T03:01:34.864038Z DEBUG request{method=POST uri=/api/v1/auth/login version=HTTP/1.1}: tower_http::trace::on_response: finished processing request latency=0 ms status=404
2026-11-29T03:02:06.608851Z DEBUG request{method=GET uri=/health ...}: started processing request
2026-11-29T03:02:06.610519Z DEBUG request{method=GET uri=/health ...}: finished processing request latency=1 ms status=200
2026-11-29T03:02:06.889826Z DEBUG request{method=GET uri=/api/v1/health ...}: started processing request
2026-11-29T03:02:06.889929Z DEBUG request{method=GET uri=/api/v1/health ...}: finished processing request latency=0 ms status=404
```

The login request returns **404**, not 401/403. The credentials were never evaluated.

## Root cause — client base URL prefix does not exist on the server

| Side | Path |
|------|------|
| App (installed debug APK) | `AUTH_BASE_URL = http://10.0.2.2:8081/api/v1` → calls `POST /api/v1/auth/login` |
| Server (axum router) | `server/src/auth/mod.rs:18-26` mounts `/auth/login`, `/auth/register`, `/auth/verify`, `/sync` at the **root** — no `/api/v1` nest (`server/src/lib.rs:14-21`) |

`app/build.gradle:18`:
```
buildConfigField "String", "AUTH_BASE_URL", "\"${project.findProperty('authBaseUrl') ?: 'http://10.0.2.2:8081/api/v1'}\""
```

So every auth call from the APK hits a non-existent `/api/v1/...` route and 404s.

## Status evidence

| Check | Command | Result |
|-------|---------|--------|
| Server alive (root) | `curl /health` | **200** |
| Prefixed route missing | `curl /api/v1/health` | **404** |
| Login wire | server log | `POST /api/v1/auth/login` → **404** |
| Account exists + verified | `select id,email,email_verified_at,deleted_at from users where email='cli1795921147@example.com'` | row present, `email_verified_at = 2026-11-29 02:59:09.726232+00`, `deleted_at = null` |
| Shifts for account | task step-6 query | **0 rows** (nothing synced — consistent with login never succeeding) |

Account id: `8c988bd5-d375-490a-bf95-36b2e65ac1ed`. Credentials are valid; the failure is purely the 404 route mismatch.

## Screenshots written

- `docs/screenshots/auth-login-404-error.png` — login form with the red error (this attempt).
- Steps 3 (`auth-signed-in.png`) and 5 (`auth-sync.png`) were **not produced** — login never succeeded, so there was no signed-in / sync state to capture.

## UI bug

**A 404 / unreachable-endpoint failure is reported as "check your e-mail and password".**

- `AuthClient.failure()` maps a bodyless 404 to code `"http_404"` (`AuthClient.kt:182-188`).
- `errorRes()` has no branch for `http_404` / 5xx, so it falls through to `else -> fallback` (`AccountScreen.kt:610-620`).
- The login screen passes `R.string.acct_err_login` as that fallback (`AccountScreen.kt:112,121-122`).

Effect: a server-side configuration/connectivity problem is shown to the user as a wrong-credentials error, sending them to "forgot password" / re-typing a correct password. A distinct "server unreachable / try later" message (and treating `http_5xx`/`http_404` as offline-style) would be correct.

## Not performed (per constraints)

- No registration, no verification, no new users, no `curl register`.
- No code edits, no gradle/cargo, no publishing.

## Unblock options (both need changes outside this task's constraints)

1. Rebuild the APK with `-PauthBaseUrl=http://10.0.2.2:8081` (drops `/api/v1`), or
2. Put a proxy in front of the server that strips the `/api/v1` prefix (e.g. Caddy `handle_path /api/v1/*`).

Either unblocks the remaining steps (signed-in screenshot, add shift, sync, DB proof).
