# SV-2 fix — sync pull cursor under concurrent push

Scope: `server/src/sync/handlers.rs`, `server/tests/sync.rs`. No schema, migration, route, JSON field, or status-code change; the wire contract in `docs/sync-contract.md` is unchanged.

| item | files | test | evidence |
|---|---|---|---|
| SV-2(a) — out-of-order commit (`nextval` allocated before commit) | `server/src/sync/handlers.rs` (`push`, `lock_sync_user`) | `server/tests/sync.rs::push_waits_for_inflight_push_lock_and_pull_sees_both_rows`, `pull_waits_for_inflight_push_lock_and_delivers_committed_row` | `push` takes `pg_advisory_xact_lock(hashtext(user_id::text))` as the first statement of its transaction, before any `nextval`, and holds it until commit; `pull` takes the same lock. A raw transaction holding the lock with an uncommitted lower-`server_seq` shift now blocks a handler push/pull (>750 ms timeout) until it commits; after commit the push succeeds and the pull returns both rows in seq order with `next > seq_a`, then `since=next` is empty. Pre-fix run: `push b committed while push a (lower server_seq) was still uncommitted` and `pull returned while a push with an uncommitted lower server_seq was in flight`. |
| SV-2(b) — three autocommit pull reads and `next` folding past a commit between reads | `server/src/sync/handlers.rs` (`pull`) | `server/tests/sync.rs::incremental_pulls_with_interleaved_pushes_never_miss_rows` | `pull` is one `SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY` transaction taking the same per-user advisory lock; `SHIFTS_PULL`, `SETTINGS_PULL`, `ADDITIONS_PULL` and the `next` computation all read that single snapshot, and pushes for that user cannot commit while it runs. Pre-fix run of the interleaved test missed 15 of 60 shift ids (e.g. `p0-b0-*`, `p2-b0-*`); post-fix run delivered all 60 in every repeated run (5/5). |
| Regression baseline — push→pull `since=0` contains the row and `next` advances | `server/src/sync/handlers.rs`, `server/tests/sync.rs` | `push_then_pull_from_zero_includes_row_and_next_matches_snapshot_max` | One push with shift + settings + addition → `GET /sync?since=0` returns shift `a`, settings, addition, and `next == greatest(max(server_seq))` across all three user tables; `GET /sync?since=next` returns empty shift/settings/additions and the same `next`. |
| Existing 33 tests stay green | — | `cargo test` (full suite) | 37 passed, 0 failed, 0 ignored: 10 lib unit + 10 `tests/auth.rs` + 1 `tests/health.rs` + 16 `tests/sync.rs` (12 existing + 4 new) + 0 doc-tests. |

## Verification (actual runs)

Docker Postgres (`server-db-1`) healthy on `localhost:5433`, image `rust:1.99-bookworm`; cached volumes `gw-server-target:/target` and `gw-server-registry:/usr/local/cargo/registry` with `CARGO_TARGET_DIR=/target`:

```sh
docker run --rm --network host \
  -v D:/Ai/projects/godzinywyplaty/server:/src \
  -v gw-server-target:/target -v gw-server-registry:/usr/local/cargo/registry \
  -w /src -e CARGO_TARGET_DIR=/target \
  -e DATABASE_URL=postgres://gw:***@localhost:5433/gw \
  rust:1.99-bookworm cargo test
```

- Before handler change (new tests only): `tests/sync.rs` → **13 passed, 3 failed** — the two lock/ordering tests and the interleaved-pull test fail; the baseline test passes.
- After handler change: `tests/sync.rs` → **16 passed, 0 failed**; repeated 5× with `--test-threads=8` → 16 passed each time.
- Full suite: **37 passed, 0 failed, 0 ignored** (final run above).

## Notes

- `hashtext(user_id::text)` may collide across distinct users; a collision only adds serialization, never incorrectness. One user's pushes therefore allocate and commit `server_seq` in the same order, so any pull snapshot sees a prefix of that user's committed rows and `next` can never pass an unseen row.
- A pull waiting on the advisory lock may take its `REPEATABLE READ` snapshot before the lock holder commits; it then returns the old `next` (no row skipped) and the next pull delivers the row. Tests account for this by pulling again from the returned cursor.
- No other audit findings or files were touched; SV-1 is already fixed at the current HEAD.
