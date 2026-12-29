//! `/sync` push/pull integration tests. Needs `DATABASE_URL`; skipped without it,
//! like `tests/health.rs`.

use std::sync::Arc;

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

async fn setup() -> Option<(PgPool, Router)> {
    let Ok(url) = std::env::var("DATABASE_URL") else {
        eprintln!("skipping sync test: DATABASE_URL is not set");
        return None;
    };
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
    Some((pool, router))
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
async fn pull_pages_at_500_rows_and_cursor_continues() {
    let Some((pool, router)) = setup().await else {
        return;
    };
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
    let Some((pool, router)) = setup().await else {
        return;
    };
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
