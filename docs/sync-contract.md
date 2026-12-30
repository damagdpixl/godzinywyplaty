# Sync contract (v1)

Companion to `docs/auth-contract.md`. The server never trusts a client clock for ordering; the client
never trusts the server for identity.

## Cursor

Every synced row carries a server-assigned `server_seq` (bigint from a sequence). The client stores the
largest `server_seq` it has seen and sends it back as `since`. `updated_at` (client ms, bigint) is only a
conflict tiebreaker, never an ordering key.

## Push

`PUT /sync`
```json
{
  "shifts": [
    {"id":"uuid","date":"2026-12-07","startMin":360,"endMin":840,"breakMin":0,
     "paidBreak":true,"planned":true,"note":"","updatedAt":1765000000000,"deleted":false}
  ],
  "settings": {"payload": { …Settings JSON… }, "updatedAt": 1765000000000},
  "additions": [{"month":"2026-12","payload": { …MonthAdditions… }, "updatedAt": 1765000000000}]
}
```
→ `200`
```json
{"applied": ["<shift id>", …], "conflicts": ["<shift id>", …], "serverTime": 1765000000123}
```
Rules:
- Every error is `{"error": "<code>", "message": "<human text>"}`. Malformed JSON, a wrong field
  type, missing/wrong `Content-Type` or a non-integer `since` on pull is `400 bad_request`.
- Reject the whole request with `400 too_many_shifts` when `shifts` has more than 500 rows.
- Reject the whole request with `400 too_many_additions` when `additions` has more than 500 rows.
- Reject the whole request with `400 invalid_timestamp` if any `updatedAt` is more than 5 minutes in the
  future (clock skew) or before 2020-01-01.
- A row is applied only when `incoming.updated_at >= existing.updated_at`; on a tie the **deleted**
  row wins (a deletion beats an edit that happened in the same millisecond).
- Every applied row gets a fresh `server_seq`.
- An id that exists locally but is not in `applied` and not in `conflicts` was rejected — the client keeps
  it dirty and retries.
- `settings` and `additions` are whole-document last-write-wins, same rule.

## Pull

`GET /sync?since=<server_seq>` (0 for a full pull; `since` must be an integer, a bad value is
`400 bad_request`)
```json
{"serverTime": 1765000000123, "next": 418,
 "shifts": [ …full rows including deleted:true… ],
 "settings": { … } | null,
 "additions": [ … ]}
```
- Rows are ordered by `server_seq` ascending; `next` is the last `server_seq` in the response (or `since`
  when nothing changed).
- The client applies tombstones by deleting locally, then persists `next`.
- Page size: 500 rows; if `next` equals the last row's seq and more rows exist, the client calls again.

## Client merge

1. `push` first, then `pull` (so the pull includes our own writes).
2. Local dirty = `updatedAt > lastPushedAt` or `pendingDeletion`.
3. On pull: a row with `updated_at` newer than the local one wins; a tie keeps the local row.
4. Deletions are local tombstones rather than row removal, so a pull from another device cannot resurrect
   a shift.
5. If the push fails with 5xx/IO: keep everything dirty, retry with backoff, never drop data.
6. If the pull fails: keep the old cursor, retry later.

## Not in v1

- Partial-field merge; multi-user sharing; attachments; server-side payroll calculation.
