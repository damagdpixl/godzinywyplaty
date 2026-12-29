# SERVER fixes — audit 2026-12-29 (T-15..T-22)

Area: `server/**` only. All 8 SERVER T-ids from `docs/audit-2026-12-29/triage.md` are implemented with regression tests. No schema change was required: `migrations/0001_auth.sql` and `0002_sync.sql` are untouched and no `0003_*.sql` was added. No app/core/docs edits were made outside this scope.

API compatibility with the shipped 1.3.1 Android client: routes (`/auth/*`, `/sync`, `/health` at root), JSON field names and response bodies are unchanged. Intentional behaviour changes are rejections required by the audit: wrong verify code on a verified account now 401 (was a false 204), expired rotated refresh token now 401 `token_invalid` (was `token_expired`, no revocation), tokens of a deleted user now 401 on `/sync` and on a second `DELETE /account`, and >500 additions per push now 400 `too_many_additions`.

| T-id | status | files | test | evidence |
|---|---|---|---|---|
| T-15 | done | `server/src/sync/handlers.rs` | `server/tests/sync.rs::unchanged_repush_of_live_shift_is_applied` (new); existing `tie_with_deleted_wins`, `stale_push_conflicts_and_keeps_existing` still pass | `SHIFT_UPSERT` `WHERE` now `excluded.updated_at > shifts.updated_at or (excluded.updated_at = shifts.updated_at and (excluded.deleted or not shifts.deleted))`; identical live re-push at the same ms returns `applied:["x"]`, `conflicts:[]` |
| T-16 | done | `server/src/auth/handlers.rs` (`refresh`), `server/tests/auth.rs` | `server/tests/auth.rs::expired_rotated_refresh_revokes_family` (new); existing `register_verify_login_me_refresh_reuse_logout` still passes | Revoked branch evaluated before expiry: expired rotated token (revoked_at still inside 60 s grace) returns 401 `token_invalid` and `revoke_family` kills the live successor (R2 → 401); non-revoked expired row still returns `token_expired` |
| T-17 | done | `server/src/auth/handlers.rs` (`register`, `reset_confirm`), `server/tests/auth.rs` | `server/tests/auth.rs::re_register_reissues_verify_code_for_unverified_account`, `reset_confirm_verifies_email_and_allows_login` (new); existing `register_and_reset_do_not_reveal_accounts`, `reset_confirm_changes_password_and_revokes_family` still pass | Re-register of an unverified address marks old verify rows used, inserts a fresh 15-min code, commits and `dev_mail`s it, with the identical 202 body; verified accounts get no new code; `reset_confirm` sets `email_verified_at = coalesce(email_verified_at, now())` so login succeeds; wrong reset code still 401 `token_invalid` |
| T-18 | done | `server/src/config.rs` (`check_jwt_secret` + 6 unit tests), `server/src/main.rs`, `server/deploy/docker-compose.homelab.yml`, `server/README.md` | `server/src/config.rs` unit tests: `empty_secret_is_always_rejected`, `default_secret_is_rejected_outside_dev_mode`, `short_secret_is_rejected_outside_dev_mode`, `change_me_placeholder_is_rejected_outside_dev_mode`, `default_secret_is_allowed_in_dev_mode`, `strong_secret_is_accepted` | `main.rs` exits 1 with `refusing to start: ...` unless `GW_DEV_MODE=1`; compose uses `${JWT_SECRET:?JWT_SECRET is required}`. Runtime probe of built binary: default secret without `GW_DEV_MODE` → exit 1; `JWT_SECRET=` with `GW_DEV_MODE=1` → exit 1; `JWT_SECRET=short` → exit 1; 32-char secret → `gw-server listening` |
| T-19 | done | `server/src/auth/handlers.rs` (`verify`), `server/tests/auth.rs` | `server/tests/auth.rs::verify_is_idempotent_only_for_the_same_code` (new) | Hash compare happens before the idempotent branch: wrong code on a verified account → 401 `token_invalid` (attempts only incremented while unused and under cap), exact same code → 204, unknown e-mail → 401 |
| T-20 | done | `server/src/sync/handlers.rs` (`live_user_from_bearer` used by `push`/`pull`), `server/src/auth/handlers.rs` (`delete_account`), `server/tests/sync.rs`, `server/tests/auth.rs` | `server/tests/sync.rs::deleted_user_token_is_rejected` (new); extended `server/tests/auth.rs::delete_account_erases_user_and_rows` | `/sync` push and pull require a live user row (`select exists(... deleted_at is null)`) → 401 `token_invalid`; `DELETE /account` locks the live user row (`for update`), returns 401 on replay and appends no second erasure row (audit count stays 1) |
| T-21 | done | `server/src/sync/handlers.rs` (`MAX_ADDITIONS = 500`), `server/src/error.rs` (`ApiError::TooManyAdditions`), `server/tests/sync.rs` | `server/tests/sync.rs::more_than_500_additions_is_rejected` (new) | 501 additions → 400 `{"error":"too_many_additions","message":"at most 500 additions per request"}`; shifts cap unchanged |
| T-22 | done | `server/README.md` | doc verification greps (below) | README: public host `https://godziny.nazarii.space` + homelab tunnel note, `sqlx` 0.8, `GW_DEV_MODE=1 cargo run` and `JWT_SECRET` ≥32-char rule, base path at root with 1.3.1 `AUTH_BASE_URL=https://godziny.nazarii.space` / debug `http://10.0.2.2:8081` / no proxy strip, container example sets `JWT_SECRET`, test counts 33 (23 integration + 10 unit); no `/api/v1` string remains |

## Verification (actual run)

Host `cargo test` fails at the linker on this PC (`link.exe` resolves to GNU `link`), so the Docker route from the triage was used:

```sh
docker run --rm --network host \
  -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-server-target:/target -v gw-server-registry:/usr/local/cargo/registry \
  -w /src -e CARGO_TARGET_DIR=/target \
  -e DATABASE_URL=postgres://gw:gw@localhost:5433/gw \
  rust:1.99-bookworm cargo test
```

Result (final run, after all edits): **33 passed, 0 failed, 0 ignored**

- lib unit tests: 10 passed (4 existing + 6 new `config::tests`)
- `tests/auth.rs`: 10 passed (6 existing + 4 new)
- `tests/health.rs`: 1 passed
- `tests/sync.rs`: 12 passed (9 existing + 3 new)
- doc-tests: 0

Doc checks passed: `! grep -q '/api/v1' server/README.md && grep -q 'sqlx\` 0.8' server/README.md && grep -q 'godziny.nazarii.space' server/README.md && grep -q 'GW_DEV_MODE=1' server/README.md && grep -q 'JWT_SECRET is required' server/deploy/docker-compose.homelab.yml`.

## Notes

- Negative/security tests added: wrong verify code (401), wrong reset code (401), expired rotated refresh reuse (401 + family revoked), deleted-user sync push/pull (401), delete-account replay (401 + one audit row), >500 additions (400), weak/default/empty/CHANGE_ME JWT secrets (startup rejection).
- Deferred per triage §4 and untouched here: SV-2 (pull cursor snapshot/locking), SV-7 (X-Forwarded-For trust boundary), SV-8 (rate-limit race), SV-11 (Axum rejection mapper/email validation), SV-13 (dev mailer, by design), SV-14 (test skip policy).
- `docs/*` contract updates (T-24: auth/sync contract grace + `too_many_additions` docs) belong to the BUILD-DOCS area and are not edited here.
