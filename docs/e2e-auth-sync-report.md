# E2E auth + sync on the emulator — evidence report

Date: 2026-11-29. Device: `emulator-5554`. App: `pl.godzinywyplaty` debug APK built 03:38.
Server: host `http://localhost:8081` (Postgres 5433, Mailpit 8025).

## Verdict

**Blocked at step 4 (register).** The app cannot reach the server at all: the client calls
`http://10.0.2.2:8081/api/v1/...`, the running server serves the same routes at the **root**
(`/auth/register`, `/me`, `/sync`). Every app request therefore returns `404`, and the UI shows a
generic "That did not work. Try again."

The mismatch is not a flaky network: it reproduces deterministically with `curl` and is visible in the
server access log as a 404 on the app's own request.

Everything up to the first network call works: install, launch, correct activity, Settings → Konto →
Zarządzaj kontem, signed-out screen.

## Environment proof

```
$ curl -s http://localhost:8081/health
{"ok":true,"db":true}

$ curl -s -o /dev/null -w "%{http_code}" http://localhost:8081/health
200
$ curl -s -o /dev/null -w "%{http_code}" http://localhost:8081/api/v1/health
404
$ curl -s -X POST -H "Content-Type: application/json" \
    -d '{"email":"probe@example.com","password":"correct horse battery","locale":"pl"}' \
    -w "%{http_code}" http://localhost:8081/api/v1/auth/register
404
```

Server routes (`server/src/lib.rs:14-21`) — no `/api/v1` nest:

```rust
Router::<AppState>::new()
    .route("/health", get(health))
    .merge(auth::routes())   // /auth/register, /auth/verify, /auth/login, /me, /account
    .merge(sync::routes())   // /sync
```

Client default (`app/build.gradle:17`) and the string actually compiled into the installed APK:

```
buildConfigField "String", "AUTH_BASE_URL", "\"...\" ?: 'http://10.0.2.2:8081/api/v1'"
$ unzip -p app-debug.apk 'classes*.dex' | grep -ao "http://10\.0\.2\.2:8081[^\"]*"
http://10.0.2.2:8081/api/v1
```

`docs/auth-contract.md:6` also specifies `/api/v1` as the base, so the client follows the contract and
the server does not implement it.

## Steps

1. **Install + launch the correct app.** `space.nazarii.kazanok` (the Recipes/Plan/Shopping app) was
   focused from the previous attempt. Force-stopped it, then:
   ```
   adb install -r app/build/outputs/apk/debug/app-debug.apk   -> Success
   adb shell am force-stop space.nazarii.kazanok
   adb shell am start -n pl.godzinywyplaty/.MainActivity
   adb shell dumpsys window | grep mCurrentFocus
   -> mCurrentFocus=Window{... pl.godzinywyplaty/pl.godzinywyplaty.MainActivity}
   ```
2. **Settings → Konto → Zarządzaj kontem.** Bottom nav `Settings` at `[858,2221][993,2290]`, six swipes
   to the bottom, `KONTO` section at `[95,1702][225,1742]`, `Zarządzaj kontem` at `[158,1919][483,1988]`.
   Device locale is EN, so the labels read "Manage account" until the in-app language is switched to PL
   (`APP LANGUAGE → PL`, applies without restart).
3. **Signed-out screenshot** — `docs/screenshots/auth-signed-out.png` (PL, `KONTO` / `Konto`,
   `Zaloguj` / `Utwórz konto`), plus `docs/screenshots/auth-signed-out-en.png` (EN).
4. **Register `e2e1795920662@example.com` / `correct horse battery`.** Filled both fields, tapped
   `Create account` → UI error `That did not work. Try again.`
   Server log at the same second (ANSI stripped):
   ```
   2026-11-29T02:51:16.055684Z DEBUG request{method=POST uri=/api/v1/auth/register ...}:
     tower_http::trace::on_request: started processing request
   2026-11-29T02:51:16.055804Z DEBUG request{method=POST uri=/api/v1/auth/register ...}:
     tower_http::trace::on_response: finished processing request latency=0 ms status=404
   ```
   Screenshot: `docs/screenshots/auth-404-error.png`. **Stopped here** — steps 5-8 (code entry,
   login, add shift, "Synchronizuj teraz") are unreachable from the app.

## Server side is healthy (proven separately, at root paths)

The same flow through the same server with `curl`, no app involved — so the defect is isolated to the
URL prefix, not to auth or sync:

```
POST /auth/register -> 202 {"status":"pending_verification"}
code from /tmp/gw-server.log: 129371        ([gw-mail] verify code for e2e...@example.com: 129371)
POST /auth/verify   -> 204
POST /auth/login    -> 200 (access + refresh + user)
GET  /me            -> 200 {"email":"e2e1795920755@example.com","id":"110b0c27-...","verified":true}
```

DB rows for that user:

```
                  id                  |           email           | verified
--------------------------------------+---------------------------+----------
 110b0c27-f495-4192-996e-a04ed326de3f | e2e1795920755@example.com | t
```

`PUT /sync` then failed on the payload shape, not on auth:

```
422 Failed to deserialize the JSON body into the target type:
    shifts[0].updatedAt: invalid type: string "2026-11-29T02:00:00Z", expected i64
```

`docs/auth-contract.md:78-81` documents `updatedAt` as an ISO-8601 string, but the server
(`server/src/sync/handlers.rs:40`) and `docs/sync-contract.md:19` use client epoch **milliseconds**.
A stale contract line, not a runtime bug — the app sends ms and is consistent with `sync-contract.md`.

## UI bugs

1. **Blocker — client base URL does not exist on the server.** `http://10.0.2.2:8081/api/v1/*` vs the
   server's root routes. Every auth and sync call 404s. Fix belongs on one side only (either nest the
   router under `/api/v1` or build with `-PauthBaseUrl=http://10.0.2.2:8081`); both are code/build
   changes, out of scope for this task.
2. **Error message hides the cause.** `errorRes()` (`AccountScreen.kt:610-619`) maps unknown codes to
   `acct_err_generic` ("That did not work. Try again."). A `404` — a wrong/missing endpoint — is
   indistinguishable from wrong credentials, a rate limit, or a transient failure. Nothing in the UI
   exposes the base URL or the HTTP status, so this class of misconfiguration is undiagnosable from the
   phone. Suggested: map `404` to its own string ("server address is wrong — update the app") and keep
   the generic text for 5xx only.
3. **Triple "Konto" heading.** The account screen renders `KONTO` as the app-bar eyebrow, `Konto` as the
   title, and `KONTO` again as the card header (`auth-signed-out.png`). Three labels, one screen.
4. **Rate limiter buckets every client together.** `client_ip()` (`handlers.rs:607-616`) has no
   `ConnectInfo`, so all requests fall into `ip:local`; `LOGIN_MAX` is 5 per 15 min for *everyone*
   sharing the server. During this run that blocked a legitimate re-login after 5 attempts
   (`429 rate_limited`, `auth_attempts` rows keyed `ip:local`). Acceptable in a single-user dev box,
   wrong the moment two devices or a proxy without `X-Forwarded-For` appear.

## Artifacts

- `docs/screenshots/auth-signed-out.png` — Konto, signed out, PL
- `docs/screenshots/auth-signed-out-en.png` — same, EN
- `docs/screenshots/auth-404-error.png` — register attempt, generic error, keyboard up
- `docs/screenshots/ui.xml` — last uiautomator dump (account screen, PL)

Not produced (unreachable): `auth-verify.png`, `auth-signed-in.png`.
