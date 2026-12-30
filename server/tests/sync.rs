//! `/sync` push/pull integration tests. Requires `DATABASE_URL`; fails loudly without it,
//! like `tests/health.rs`.

use std::collections::BTreeSet;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;

use tokio::time::{sleep, timeout, Duration};

use axum::{
    body::{to_bytes, Body},
    http::{header, Request, StatusCode},
    Router,
};
use chrono::Utc;
use gw_server::{app, AppState, Config};
use jsonwebtoken::{encode, Algorithm, EncodingKey, Header};
use serde_json::{json, Value};
use sqlx::{postgres::PgPoolOptions, PgPool};
use tower::ServiceExt;
use uuid::Uuid;

const SECRET: &str = "sync-test-secret";

fn test_state(pool: PgPool) -> AppState {
    AppState {
        pool,
        cfg: Arc::new(Config {
            database_url: String::new(),
            jwt_secret: SECRET.to_string(),
            bind: String::new(),
            trust_proxy: false,
            access_ttl_secs: 900,
            refresh_ttl_secs: 0,
            public_base_url: String::new(),
        }),
    }
}

fn token(user: Uuid) -> String {
    encode(
        &Header::new(Algorithm::HS256),
        &json!({ "sub": user, "exp": Utc::now().timestamp() + 900 }),
        &EncodingKey::from_secret(SECRET.as_bytes()),
    )
    .unwrap()
}

/// All database-backed suites require `DATABASE_URL`; failing loudly here is deliberate so a
/// run without Postgres can never look green while skipping the integration coverage.
fn database_url() -> String {
    std::env::var("DATABASE_URL").unwrap_or_else(|_| {
        panic!(
            "DATABASE_URL is not set: start the test database with `cd server && docker compose up -d db`, \
             then rerun with `DATABASE_URL=postgres://gw:gw@localhost:5433/gw cargo test` (see server/README.md)"
        )
    })
}

async fn setup() -> (PgPool, Router) {
    let url = database_url();
    let pool = PgPoolOptions::new()
        .max_connections(4)
        .connect(&url)
        .await
        .expect("connect to DATABASE_URL");
    sqlx::migrate!("./migrations")
        .run(&pool)
        .await
        .expect("run migrations");
    let router = app(test_state(pool.clone()));
    (pool, router)
}

async fn user(pool: &PgPool) -> Uuid {
    sqlx::query_scalar("insert into users (email, password_hash) values ($1, 'x') returning id")
        .bind(format!("{}@sync.test", Uuid::new_v4()))
        .fetch_one(pool)
        .await
        .expect("insert user")
}

fn shift(id: &str, updated_at: i64, deleted: bool) -> Value {
    json!({
        "id": id,
        "date": "2026-12-07",
        "startMin": 360,
        "endMin": 840,
        "breakMin": 0,
        "paidBreak": true,
        "planned": true,
        "note": "",
        "updatedAt": updated_at,
        "deleted": deleted,
    })
}

fn push_req(token: &str, body: Value) -> Request<Body> {
    Request::builder()
        .method("PUT")
        .uri("/sync")
        .header(header::AUTHORIZATION, format!("Bearer {token}"))
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(body.to_string()))
        .unwrap()
}

fn pull_req(token: &str, since: i64) -> Request<Body> {
    Request::builder()
        .method("GET")
        .uri(format!("/sync?since={since}"))
        .header(header::AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::empty())
        .unwrap()
}

async fn send(router: &Router, req: Request<Body>) -> (StatusCode, Value) {
    let res = router.clone().oneshot(req).await.unwrap();
    let status = res.status();
    let body = to_bytes(res.into_body(), 1 << 20).await.unwrap();
    (status, serde_json::from_slice(&body).unwrap_or(Value::Null))
}

fn sorted(v: &Value) -> Vec<String> {
    let mut out: Vec<String> = v
        .as_array()
        .expect("array")
        .iter()
        .map(|x| x.as_str().expect("string").to_string())
        .collect();
    out.sort();
    out
}

#[tokio::test]
async fn push_two_rows_then_pull_from_zero_returns_them() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let (status, body) = send(
        &router,
        push_req(
            &tok,
            json!({"shifts": [shift("a", now, false), shift("b", now, false)]}),
        ),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["a", "b"]);
    assert!(body["conflicts"].as_array().unwrap().is_empty());
    assert!(body["serverTime"].as_i64().unwrap() > 0);

    let (status, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(status, StatusCode::OK);
    let rows = body["shifts"].as_array().unwrap();
    let ids: Vec<&str> = rows.iter().map(|s| s["id"].as_str().unwrap()).collect();
    assert_eq!(ids, vec!["a", "b"]);
    assert_eq!(rows[0]["date"], "2026-12-07");
    assert_eq!(rows[0]["startMin"], 360);
    assert_eq!(rows[0]["deleted"], false);
    assert_eq!(body["settings"], Value::Null);
    assert_eq!(body["additions"], json!([]));
    assert!(body["next"].as_i64().unwrap() >= 2);
}

#[tokio::test]
async fn unchanged_repush_of_live_shift_is_applied() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["x"]);
    assert!(body["conflicts"].as_array().unwrap().is_empty());

    // The 1.3.1 client re-sends every local shift on every sync; an identical live row at the
    // same timestamp must be applied, not reported as a conflict.
    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["x"]);
    assert!(body["conflicts"].as_array().unwrap().is_empty());

    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["shifts"].as_array().unwrap().len(), 1);
    assert_eq!(body["shifts"][0]["updatedAt"], now);
}

#[tokio::test]
async fn stale_push_conflicts_and_keeps_existing() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let (status, _) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);

    let mut stale = shift("x", now - 60_000, false);
    stale["startMin"] = json!(400);
    let (status, body) = send(&router, push_req(&tok, json!({"shifts": [stale]}))).await;
    assert_eq!(status, StatusCode::OK);
    assert!(body["applied"].as_array().unwrap().is_empty());
    assert_eq!(sorted(&body["conflicts"]), vec!["x"]);

    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["shifts"][0]["startMin"], 360);
    assert_eq!(body["shifts"][0]["updatedAt"], now);
}

#[tokio::test]
async fn tie_with_deleted_wins() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, true)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["x"]);

    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["shifts"][0]["deleted"], true);

    // A same-millisecond edit must not resurrect a tombstone.
    let (_, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(sorted(&body["conflicts"]), vec!["x"]);
    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["shifts"][0]["deleted"], true);
}

#[tokio::test]
async fn other_users_rows_are_invisible() {
    let (pool, router) = setup().await;
    let tok_a = token(user(&pool).await);
    let tok_b = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    send(
        &router,
        push_req(&tok_a, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;

    let (status, body) = send(&router, pull_req(&tok_b, 0)).await;
    assert_eq!(status, StatusCode::OK);
    assert!(body["shifts"].as_array().unwrap().is_empty());
    assert_eq!(body["next"], 0);

    // Same shift id for another user is a separate row, not a conflict.
    let (status, body) = send(
        &router,
        push_req(&tok_b, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["x"]);

    let (_, body) = send(&router, pull_req(&tok_a, 0)).await;
    assert_eq!(body["shifts"].as_array().unwrap().len(), 1);
    assert_eq!(body["shifts"][0]["updatedAt"], now);
}

#[tokio::test]
async fn cursor_advances_and_second_pull_is_empty() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    send(
        &router,
        push_req(
            &tok,
            json!({"shifts": [shift("a", now, false), shift("b", now, false)]}),
        ),
    )
    .await;

    let (_, first) = send(&router, pull_req(&tok, 0)).await;
    let next = first["next"].as_i64().unwrap();
    assert!(next > 0);
    assert_eq!(first["shifts"].as_array().unwrap().len(), 2);

    let (_, second) = send(&router, pull_req(&tok, next)).await;
    assert!(second["shifts"].as_array().unwrap().is_empty());
    assert_eq!(second["next"].as_i64().unwrap(), next);
    assert_eq!(second["settings"], Value::Null);
}

#[tokio::test]
async fn invalid_timestamp_rejects_whole_request() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("future", now + 10 * 60_000, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "invalid_timestamp");

    // 2017, before the 2020-01-01 floor.
    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("past", 1_500_000_000_000, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "invalid_timestamp");

    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert!(body["shifts"].as_array().unwrap().is_empty());
}

#[tokio::test]
async fn more_than_500_shifts_is_rejected() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();
    let shifts: Vec<Value> = (0..501)
        .map(|i| shift(&format!("s{i}"), now, false))
        .collect();

    let (status, body) = send(&router, push_req(&tok, json!({"shifts": shifts}))).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "too_many_shifts");
}

#[tokio::test]
async fn more_than_500_additions_is_rejected() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();
    let additions: Vec<Value> = (0..501)
        .map(|i| {
            json!({
                "month": format!("2026-{:02}", (i % 12) + 1),
                "payload": {},
                "updatedAt": now,
            })
        })
        .collect();

    let (status, body) = send(&router, push_req(&tok, json!({"additions": additions}))).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "too_many_additions");
}

#[tokio::test]
async fn deleted_user_token_is_rejected() {
    let (pool, router) = setup().await;
    let user_id = user(&pool).await;
    let tok = token(user_id);
    let now = Utc::now().timestamp_millis();

    sqlx::query("delete from users where id = $1")
        .bind(user_id)
        .execute(&pool)
        .await
        .unwrap();

    let (status, body) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("x", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

    let (status, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");
}

#[tokio::test]
async fn malformed_query_is_json_bad_request() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let req = Request::builder()
        .method("GET")
        .uri("/sync?since=abc")
        .header(header::AUTHORIZATION, format!("Bearer {tok}"))
        .body(Body::empty())
        .unwrap();
    let (status, body) = send(&router, req).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_request");
    assert!(body["message"].as_str().is_some_and(|m| !m.is_empty()));
}

#[tokio::test]
async fn pull_pages_at_500_rows_and_cursor_continues() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let batch: Vec<Value> = (0..500)
        .map(|i| shift(&format!("p{i}"), now, false))
        .collect();
    let (status, body) = send(&router, push_req(&tok, json!({"shifts": batch}))).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["applied"].as_array().unwrap().len(), 500);

    let (status, _) = send(
        &router,
        push_req(&tok, json!({"shifts": [shift("p500", now, false)]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);

    let (_, page) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(page["shifts"].as_array().unwrap().len(), 500);
    let next = page["next"].as_i64().unwrap();

    let (_, rest) = send(&router, pull_req(&tok, next)).await;
    let ids: Vec<&str> = rest["shifts"]
        .as_array()
        .unwrap()
        .iter()
        .map(|s| s["id"].as_str().unwrap())
        .collect();
    assert_eq!(ids, vec!["p500"]);
    assert!(rest["next"].as_i64().unwrap() > next);
}

#[tokio::test]
async fn settings_and_additions_last_write_wins() {
    let (pool, router) = setup().await;
    let tok = token(user(&pool).await);
    let now = Utc::now().timestamp_millis();

    let settings = |updated_at: i64, rate: &str| {
        json!({"settings": {"payload": {"rate": rate}, "updatedAt": updated_at}})
    };
    let additions = |updated_at: i64, bonus: i64| {
        json!({"additions": [{"month": "2026-12", "payload": {"bonus": bonus}, "updatedAt": updated_at}]})
    };

    let (status, _) = send(
        &router,
        push_req(
            &tok,
            json!({
                "settings": {"payload": {"rate": "30"}, "updatedAt": now},
                "additions": [{"month": "2026-12", "payload": {"bonus": 1}, "updatedAt": now}],
            }),
        ),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["settings"]["payload"]["rate"], "30");
    assert_eq!(body["additions"][0]["payload"]["bonus"], 1);

    // Older documents must not overwrite.
    let (status, _) = send(
        &router,
        push_req(&tok, settings(now - 1000, "31")),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    send(&router, push_req(&tok, additions(now - 1000, 2))).await;
    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["settings"]["payload"]["rate"], "30");
    assert_eq!(body["additions"][0]["payload"]["bonus"], 1);

    // Newer documents win.
    send(&router, push_req(&tok, settings(now + 1000, "32"))).await;
    send(&router, push_req(&tok, additions(now + 1000, 3))).await;
    let (_, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(body["settings"]["payload"]["rate"], "32");
    assert_eq!(body["additions"][0]["payload"]["bonus"], 3);
}

#[tokio::test]
async fn push_then_pull_from_zero_includes_row_and_next_matches_snapshot_max() {
    let (pool, router) = setup().await;
    let user_id = user(&pool).await;
    let tok = token(user_id);
    let now = Utc::now().timestamp_millis();

    let (status, body) = send(
        &router,
        push_req(
            &tok,
            json!({
                "shifts": [shift("a", now, false)],
                "settings": {"payload": {"rate": "30"}, "updatedAt": now},
                "additions": [{"month": "2026-12", "payload": {"bonus": 1}, "updatedAt": now}],
            }),
        ),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["a"]);

    let max_seq: i64 = sqlx::query_scalar(
        "select greatest(
            (select coalesce(max(server_seq), 0) from shifts where user_id = $1),
            (select coalesce(max(server_seq), 0) from user_settings where user_id = $1),
            (select coalesce(max(server_seq), 0) from month_additions where user_id = $1)
        )",
    )
    .bind(user_id)
    .fetch_one(&pool)
    .await
    .expect("query max server_seq");
    assert!(max_seq > 0);

    let (status, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(status, StatusCode::OK);
    let rows = body["shifts"].as_array().unwrap();
    assert_eq!(rows.len(), 1);
    assert_eq!(rows[0]["id"], "a");
    assert_eq!(body["settings"]["payload"]["rate"], "30");
    assert_eq!(body["additions"][0]["payload"]["bonus"], 1);
    let next = body["next"].as_i64().unwrap();
    assert_eq!(next, max_seq);
    assert!(next > 0);

    let (_, rest) = send(&router, pull_req(&tok, next)).await;
    assert!(rest["shifts"].as_array().unwrap().is_empty());
    assert_eq!(rest["settings"], Value::Null);
    assert!(rest["additions"].as_array().unwrap().is_empty());
    assert_eq!(rest["next"].as_i64().unwrap(), next);
}

/// A raw transaction stands in for an in-flight push that already holds a lower `server_seq` but
/// has not committed. A second push must wait on the per-user advisory lock: if it commits first,
/// a pull can observe its higher seq and advance `next` past the uncommitted lower row.
#[tokio::test]
async fn push_waits_for_inflight_push_lock_and_pull_sees_both_rows() {
    let (pool, router) = setup().await;
    let user_id = user(&pool).await;
    let tok = token(user_id);
    let now = Utc::now().timestamp_millis();

    let mut tx_a = pool.begin().await.unwrap();
    sqlx::query("select pg_advisory_xact_lock(hashtext($1))")
        .bind(user_id.to_string())
        .execute(&mut *tx_a)
        .await
        .unwrap();
    let seq_a: i64 = sqlx::query_scalar(
        "insert into shifts (user_id, id, date, start_min, end_min, break_min, paid_break, planned, note, updated_at, deleted)
         values ($1, 'a', '2026-12-07', 360, 840, 0, true, true, '', $2, false)
         returning server_seq",
    )
    .bind(user_id)
    .bind(now)
    .fetch_one(&mut *tx_a)
    .await
    .unwrap();

    let router_b = router.clone();
    let tok_b = tok.clone();
    let mut push_b = tokio::spawn(async move {
        send(
            &router_b,
            push_req(&tok_b, json!({"shifts": [shift("b", now, false)]})),
        )
        .await
    });
    assert!(
        timeout(Duration::from_millis(750), &mut push_b).await.is_err(),
        "push b committed while push a (lower server_seq) was still uncommitted"
    );

    tx_a.commit().await.unwrap();
    let (status, body) = push_b.await.unwrap();
    assert_eq!(status, StatusCode::OK);
    assert_eq!(sorted(&body["applied"]), vec!["b"]);

    let (status, body) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(status, StatusCode::OK);
    let ids: Vec<&str> = body["shifts"]
        .as_array()
        .unwrap()
        .iter()
        .map(|s| s["id"].as_str().unwrap())
        .collect();
    assert_eq!(ids, vec!["a", "b"]);
    let next = body["next"].as_i64().unwrap();
    assert!(next > seq_a);
    let (_, rest) = send(&router, pull_req(&tok, next)).await;
    assert!(rest["shifts"].as_array().unwrap().is_empty());
    assert_eq!(rest["next"].as_i64().unwrap(), next);
}

#[tokio::test]
async fn pull_waits_for_inflight_push_lock_and_delivers_committed_row() {
    let (pool, router) = setup().await;
    let user_id = user(&pool).await;
    let tok = token(user_id);
    let now = Utc::now().timestamp_millis();

    let mut tx_a = pool.begin().await.unwrap();
    sqlx::query("select pg_advisory_xact_lock(hashtext($1))")
        .bind(user_id.to_string())
        .execute(&mut *tx_a)
        .await
        .unwrap();
    let seq_a: i64 = sqlx::query_scalar(
        "insert into shifts (user_id, id, date, start_min, end_min, break_min, paid_break, planned, note, updated_at, deleted)
         values ($1, 'a', '2026-12-07', 360, 840, 0, true, true, '', $2, false)
         returning server_seq",
    )
    .bind(user_id)
    .bind(now)
    .fetch_one(&mut *tx_a)
    .await
    .unwrap();

    let router_pull = router.clone();
    let tok_pull = tok.clone();
    let mut pull = tokio::spawn(async move { send(&router_pull, pull_req(&tok_pull, 0)).await });
    assert!(
        timeout(Duration::from_millis(750), &mut pull).await.is_err(),
        "pull returned while a push with an uncommitted lower server_seq was in flight"
    );

    tx_a.commit().await.unwrap();
    let (status, first) = pull.await.unwrap();
    assert_eq!(status, StatusCode::OK);
    let mut since = first["next"].as_i64().unwrap();
    assert!(since <= seq_a, "pull advanced next past an uncommitted row");
    let mut seen: Vec<String> = first["shifts"]
        .as_array()
        .unwrap()
        .iter()
        .map(|s| s["id"].as_str().unwrap().to_string())
        .collect();
    // The waiting pull's REPEATABLE READ snapshot can predate the commit it waited for; it then
    // returns the old cursor and the next pull must deliver the row without a skip.
    if !seen.iter().any(|id| id == "a") {
        let (status, second) = send(&router, pull_req(&tok, since)).await;
        assert_eq!(status, StatusCode::OK);
        seen.extend(
            second["shifts"]
                .as_array()
                .unwrap()
                .iter()
                .map(|s| s["id"].as_str().unwrap().to_string()),
        );
        since = second["next"].as_i64().unwrap();
    }
    assert_eq!(seen, vec!["a"]);
    assert!(since >= seq_a);
    let (_, rest) = send(&router, pull_req(&tok, since)).await;
    assert!(rest["shifts"].as_array().unwrap().is_empty());
    assert_eq!(rest["next"].as_i64().unwrap(), since);
}

#[tokio::test]
async fn incremental_pulls_with_interleaved_pushes_never_miss_rows() {
    let (pool, router) = setup().await;
    let user_id = user(&pool).await;
    let tok = token(user_id);
    let now = Utc::now().timestamp_millis();

    const PUSHERS: usize = 3;
    const BATCHES: usize = 5;
    const PER_BATCH: usize = 4;

    let remaining = Arc::new(AtomicUsize::new(PUSHERS));
    let mut pushers = Vec::new();
    for p in 0..PUSHERS {
        let router = router.clone();
        let tok = tok.clone();
        let remaining = remaining.clone();
        pushers.push(tokio::spawn(async move {
            for batch in 0..BATCHES {
                let updated_at = now + (p as i64) * 1000 + batch as i64;
                let shifts: Vec<Value> = (0..PER_BATCH)
                    .map(|i| shift(&format!("p{p}-b{batch}-{i}"), updated_at, false))
                    .collect();
                let (status, body) = send(
                    &router,
                    push_req(
                        &tok,
                        json!({
                            "shifts": shifts,
                            "settings": {"payload": {"p": p, "batch": batch}, "updatedAt": updated_at},
                            "additions": [{"month": "2026-12", "payload": {"p": p, "batch": batch}, "updatedAt": updated_at}],
                        }),
                    ),
                )
                .await;
                assert_eq!(status, StatusCode::OK);
                assert_eq!(body["applied"].as_array().unwrap().len(), PER_BATCH);
            }
            remaining.fetch_sub(1, Ordering::SeqCst);
        }));
    }

    let mut since = 0i64;
    let mut seen = BTreeSet::new();
    let mut idle_after_pushes = 0;
    loop {
        let (status, body) = send(&router, pull_req(&tok, since)).await;
        assert_eq!(status, StatusCode::OK);
        for s in body["shifts"].as_array().unwrap() {
            seen.insert(s["id"].as_str().unwrap().to_string());
        }
        let next = body["next"].as_i64().unwrap();
        assert!(next >= since, "cursor must not move backwards");
        let progressed = next > since;
        since = next;
        if remaining.load(Ordering::SeqCst) == 0 && !progressed {
            idle_after_pushes += 1;
            // A pull that waited on the last push can hold a snapshot from before its commit;
            // two consecutive empty pulls after every pusher finished prove the cursor is caught up.
            if idle_after_pushes >= 2 {
                break;
            }
        } else {
            idle_after_pushes = 0;
        }
        if !progressed {
            sleep(Duration::from_millis(5)).await;
        }
    }
    for handle in pushers {
        handle.await.unwrap();
    }

    let expected: BTreeSet<String> = (0..PUSHERS)
        .flat_map(|p| {
            (0..BATCHES)
                .flat_map(move |batch| (0..PER_BATCH).map(move |i| format!("p{p}-b{batch}-{i}")))
        })
        .collect();
    assert_eq!(
        seen, expected,
        "incremental pulls missed rows pushed concurrently"
    );

    let (_, full) = send(&router, pull_req(&tok, 0)).await;
    assert_eq!(
        full["shifts"].as_array().unwrap().len(),
        PUSHERS * BATCHES * PER_BATCH
    );
}
