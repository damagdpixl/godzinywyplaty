//! Handlers for `PUT /sync` and `GET /sync`. Contract: `docs/sync-contract.md`.

use axum::{
    extract::State,
    http::{header, HeaderMap},
    Json,
};
use chrono::{NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sqlx::{PgPool, Postgres, Transaction};
use uuid::Uuid;

use crate::{
    auth::tokens::{self, AccessError},
    error::ApiError,
    extract::{ApiJson, ApiQuery},
    state::AppState,
};

const MAX_SHIFTS: usize = 500;
const MAX_ADDITIONS: usize = 500;
const PAGE_ROWS: i64 = 500;
/// 2020-01-01T00:00:00Z — older than this is a broken clock, not an edit.
const MIN_TS_MS: i64 = 1_577_836_800_000;
/// Allowed client clock skew into the future.
const MAX_SKEW_MS: i64 = 5 * 60 * 1000;

#[derive(Debug, Deserialize, Serialize, sqlx::FromRow)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Shift {
    pub id: String,
    pub date: NaiveDate,
    pub start_min: i32,
    pub end_min: i32,
    #[serde(default)]
    pub break_min: i32,
    pub paid_break: bool,
    #[serde(default)]
    pub planned: bool,
    #[serde(default)]
    pub note: String,
    pub updated_at: i64,
    #[serde(default)]
    pub deleted: bool,
    #[serde(default, skip_serializing)]
    pub server_seq: i64,
}

#[derive(Debug, Deserialize, Serialize, sqlx::FromRow)]
#[serde(rename_all = "camelCase")]
pub(crate) struct SettingsDoc {
    pub payload: Value,
    pub updated_at: i64,
    #[serde(default, skip_serializing)]
    pub server_seq: i64,
}

#[derive(Debug, Deserialize, Serialize, sqlx::FromRow)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Addition {
    pub month: String,
    pub payload: Value,
    pub updated_at: i64,
    #[serde(default, skip_serializing)]
    pub server_seq: i64,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct PushRequest {
    #[serde(default)]
    pub shifts: Vec<Shift>,
    #[serde(default)]
    pub settings: Option<SettingsDoc>,
    #[serde(default)]
    pub additions: Vec<Addition>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct PushResponse {
    pub applied: Vec<String>,
    pub conflicts: Vec<String>,
    pub server_time: i64,
}

#[derive(Debug, Deserialize)]
pub(crate) struct PullQuery {
    #[serde(default)]
    pub since: i64,
    pub limit: Option<i64>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct PullResponse {
    pub shifts: Vec<Shift>,
    pub settings: Option<SettingsDoc>,
    pub additions: Vec<Addition>,
    pub next: i64,
    pub server_time: i64,
}

pub(crate) async fn push(
    State(st): State<AppState>,
    headers: HeaderMap,
    ApiJson(req): ApiJson<PushRequest>,
) -> Result<Json<PushResponse>, ApiError> {
    let user = live_user_from_bearer(&st.pool, &headers, &st.cfg.jwt_secret).await?;

    if req.shifts.len() > MAX_SHIFTS {
        return Err(ApiError::TooManyShifts);
    }
    if req.additions.len() > MAX_ADDITIONS {
        return Err(ApiError::TooManyAdditions);
    }
    let now = Utc::now().timestamp_millis();
    for ts in req
        .shifts
        .iter()
        .map(|s| s.updated_at)
        .chain(req.settings.iter().map(|s| s.updated_at))
        .chain(req.additions.iter().map(|a| a.updated_at))
    {
        check_timestamp(ts, now)?;
    }

    let mut tx = st.pool.begin().await?;
    // Serialize with pulls and with other pushes for this user before any `nextval` runs, so
    // `server_seq` values for one user commit in allocation order.
    lock_sync_user(&mut tx, user).await?;
    let mut applied = Vec::with_capacity(req.shifts.len());
    let mut conflicts = Vec::new();
    // Shortcut: one upsert per row; batch with unnest() if push latency ever matters.
    for shift in &req.shifts {
        let id: Option<String> = sqlx::query_scalar(SHIFT_UPSERT)
            .bind(user)
            .bind(&shift.id)
            .bind(shift.date)
            .bind(shift.start_min)
            .bind(shift.end_min)
            .bind(shift.break_min)
            .bind(shift.paid_break)
            .bind(shift.planned)
            .bind(&shift.note)
            .bind(shift.updated_at)
            .bind(shift.deleted)
            .fetch_optional(&mut *tx)
            .await?;
        match id {
            Some(id) => applied.push(id),
            None => conflicts.push(shift.id.clone()),
        }
    }

    if let Some(doc) = &req.settings {
        sqlx::query(SETTINGS_UPSERT)
            .bind(user)
            .bind(&doc.payload)
            .bind(doc.updated_at)
            .execute(&mut *tx)
            .await?;
    }
    for add in &req.additions {
        sqlx::query(ADDITION_UPSERT)
            .bind(user)
            .bind(&add.month)
            .bind(&add.payload)
            .bind(add.updated_at)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;

    Ok(Json(PushResponse {
        applied,
        conflicts,
        server_time: Utc::now().timestamp_millis(),
    }))
}

pub(crate) async fn pull(
    State(st): State<AppState>,
    headers: HeaderMap,
    ApiQuery(q): ApiQuery<PullQuery>,
) -> Result<Json<PullResponse>, ApiError> {
    let user = live_user_from_bearer(&st.pool, &headers, &st.cfg.jwt_secret).await?;
    let since = q.since.max(0);
    let limit = q.limit.unwrap_or(PAGE_ROWS).clamp(1, PAGE_ROWS);

    // One REPEATABLE READ snapshot for all three reads, taken under the same per-user lock as
    // push: a concurrent push cannot commit between the reads and the `next` cursor can only fold
    // rows from this snapshot, so it never advances past a row this response did not include.
    let mut tx = st.pool.begin().await?;
    sqlx::query("set transaction isolation level repeatable read, read only")
        .execute(&mut *tx)
        .await?;
    lock_sync_user(&mut tx, user).await?;

    let mut shifts: Vec<Shift> = sqlx::query_as(SHIFTS_PULL)
        .bind(user)
        .bind(since)
        .bind(limit + 1)
        .fetch_all(&mut *tx)
        .await?;
    let more = shifts.len() as i64 > limit;
    shifts.truncate(limit as usize);

    // Whole-document state rides on every page (one cursor), but is folded into `next` only
    // when the shift page is complete — a document seq beyond a full page would skip shifts.
    let settings: Option<SettingsDoc> = sqlx::query_as(SETTINGS_PULL)
        .bind(user)
        .bind(since)
        .fetch_optional(&mut *tx)
        .await?;
    let additions: Vec<Addition> = sqlx::query_as(ADDITIONS_PULL)
        .bind(user)
        .bind(since)
        .fetch_all(&mut *tx)
        .await?;

    let mut next = shifts.last().map(|s| s.server_seq).unwrap_or(since);
    if !more {
        if let Some(doc) = &settings {
            next = next.max(doc.server_seq);
        }
        next = additions.iter().fold(next, |n, a| n.max(a.server_seq));
    }
    tx.commit().await?;

    Ok(Json(PullResponse {
        shifts,
        settings,
        additions,
        next,
        server_time: Utc::now().timestamp_millis(),
    }))
}

fn check_timestamp(ts: i64, now: i64) -> Result<(), ApiError> {
    if ts < MIN_TS_MS || ts > now + MAX_SKEW_MS {
        Err(ApiError::InvalidTimestamp)
    } else {
        Ok(())
    }
}

/// Per-user serialization point shared by `push` and `pull`. `hashtext` can collide across users,
/// which only costs an extra wait; for one user it makes every push take the lock before its first
/// `nextval` and release it at commit, and keeps pull's three reads on one snapshot.
async fn lock_sync_user(
    tx: &mut Transaction<'_, Postgres>,
    user: Uuid,
) -> Result<(), sqlx::Error> {
    sqlx::query("select pg_advisory_xact_lock(hashtext($1))")
        .bind(user.to_string())
        .execute(&mut **tx)
        .await?;
    Ok(())
}

/// Same bearer check as `auth::handlers::me`, shared by both sync handlers.
fn user_id_from_bearer(headers: &HeaderMap, secret: &str) -> Result<Uuid, ApiError> {
    let bearer = headers
        .get(header::AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.strip_prefix("Bearer "))
        .ok_or(ApiError::TokenInvalid)?;
    match tokens::access_subject(secret, bearer) {
        Ok(id) => Ok(id),
        Err(AccessError::Expired) => Err(ApiError::TokenExpired),
        Err(AccessError::Invalid) => Err(ApiError::TokenInvalid),
    }
}

/// A valid JWT for a hard-deleted user must fail like `/me` does: 401, not an empty pull or a
/// foreign-key 500 on push.
async fn live_user_from_bearer(
    pool: &PgPool,
    headers: &HeaderMap,
    secret: &str,
) -> Result<Uuid, ApiError> {
    let user = user_id_from_bearer(headers, secret)?;
    let live: bool = sqlx::query_scalar(
        "select exists(select 1 from users where id = $1 and deleted_at is null)",
    )
    .bind(user)
    .fetch_one(pool)
    .await?;
    if !live {
        return Err(ApiError::TokenInvalid);
    }
    Ok(user)
}

const SHIFT_UPSERT: &str = r#"
insert into shifts (user_id, id, date, start_min, end_min, break_min, paid_break, planned, note, updated_at, deleted)
values ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11)
on conflict (user_id, id) do update set
    date = excluded.date,
    start_min = excluded.start_min,
    end_min = excluded.end_min,
    break_min = excluded.break_min,
    paid_break = excluded.paid_break,
    planned = excluded.planned,
    note = excluded.note,
    updated_at = excluded.updated_at,
    deleted = excluded.deleted,
    server_seq = nextval('server_seq')
where excluded.updated_at > shifts.updated_at
   or (excluded.updated_at = shifts.updated_at and (excluded.deleted or not shifts.deleted))
returning id
"#;

const SETTINGS_UPSERT: &str = r#"
insert into user_settings (user_id, payload, updated_at)
values ($1, $2, $3)
on conflict (user_id) do update set
    payload = excluded.payload,
    updated_at = excluded.updated_at,
    server_seq = nextval('server_seq')
where excluded.updated_at >= user_settings.updated_at
"#;

const ADDITION_UPSERT: &str = r#"
insert into month_additions (user_id, month, payload, updated_at)
values ($1, $2, $3, $4)
on conflict (user_id, month) do update set
    payload = excluded.payload,
    updated_at = excluded.updated_at,
    server_seq = nextval('server_seq')
where excluded.updated_at >= month_additions.updated_at
"#;

const SHIFTS_PULL: &str = r#"
select id, date, start_min, end_min, break_min, paid_break, planned, note, updated_at, deleted, server_seq
from shifts
where user_id = $1 and server_seq > $2
order by server_seq asc
limit $3
"#;

const SETTINGS_PULL: &str = r#"
select payload, updated_at, server_seq
from user_settings
where user_id = $1 and server_seq > $2
"#;

const ADDITIONS_PULL: &str = r#"
select month, payload, updated_at, server_seq
from month_additions
where user_id = $1 and server_seq > $2
order by server_seq asc
"#;
