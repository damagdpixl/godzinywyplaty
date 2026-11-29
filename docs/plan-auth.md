# Auth plan (phase 1) — email + password

Source of truth for the API and schema: `docs/HANDOFF-auth.md`. This file is the delivery plan.

## Ground rules

- Offline-first: no screen is blocked by a network call; the account is optional.
- Email + password only; no OAuth, no magic links.
- The phone is the source of truth until `/sync` exists; an account without sync is not shipped.
- Nothing personal is stored server-side beyond email + shifts.

## Phases

| phase | scope | exit criterion |
|---|---|---|
| 0 | `docs/auth-contract.md` + server crate skeleton (`server/`, axum+sqlx, docker-compose for Postgres) | `cargo run` answers `/health` |
| 1 | register / login / refresh / logout / reset + Argon2id + rate limits | `sqlx::test` suite green |
| 2 | Android: `TokenStore` (Keystore AES-GCM + DataStore), `AuthApi`, `AuthInterceptor` with refresh mutex | unit tests green, no plaintext token on disk |
| 3 | Screens: Rejestracja / Logowanie / Reset / Weryfikacja + Settings "Konto" | emulator pass, PL/RU/EN/UK copy |
| 4 | `/sync` push/pull with tombstones, export, delete | two devices converge; delete removes rows |

## Workstreams (parallel, disjoint dirs)

- **A — server** (`server/**`): axum app, migrations, argon2 handlers, tests. No Android files.
- **B — client core** (`app/.../auth/TokenStore.kt`, `AuthApi.kt`, `AuthInterceptor.kt`): no UI.
- **C — client UI** (`ui/screens/auth/*`): screens against B's interface, fake repo for preview.
- **D — sync** (`core/SyncMath.kt` + `server/src/sync.rs`): merge by `(id, updated_at)`, tombstones.

B and C meet at one interface: `interface AuthGateway { suspend fun register(...); login(...); refresh(...) }`.

## Risks the council must settle

1. Hosting: small VPS + Caddy vs Cloudflare Workers (Rust axum favours the VPS; Workers would force a
   second implementation).
2. Email delivery for verification/reset: provider choice, and whether v1 can ship without verification.
3. Token storage: Keystore AES-GCM + DataStore vs Tink — and how to test it on the emulator.
4. Whether `/sync` ships in the same release as login (the plan says no).
5. Rate limiting without Redis (in-process governor vs Postgres counters).
6. What "delete account" means for backups (30-day window is a promise, not a mechanism).

## Definition of done for phase 1

A fresh emulator can register, receive a verification token in a local mail catcher, log in, kill the
app, reopen it still logged in, log out, and the server has exactly one user with an Argon2id hash.
