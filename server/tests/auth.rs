//! Auth integration tests. Each test gets an isolated database via `sqlx::test`.
//!
//! The dev mailer prints the code to stdout, which a test cannot read back, so after registering the
//! stored hash is replaced with a known code. Everything else goes through the HTTP surface.

use std::sync::Arc;

use axum::{
    body::{to_bytes, Body},
    http::{header, Request, StatusCode},
    Router,
};
use gw_server::{app, auth::tokens, AppState, Config};
use serde_json::{json, Value};
use sqlx::PgPool;
use tower::ServiceExt;
use uuid::Uuid;

const CODE: &str = "424242";
const PASSWORD: &str = "correct horse battery";

fn test_app(pool: PgPool) -> Router {
    let cfg = Config {
        database_url: String::new(),
        jwt_secret: "test-secret".into(),
        ..Config::from_env()
    };
    app(AppState {
        pool,
        cfg: Arc::new(cfg),
    })
}

async fn send(
    router: &Router,
    method: &str,
    uri: &str,
    body: Option<Value>,
    bearer: Option<&str>,
) -> (StatusCode, Value) {
    let mut request = Request::builder().method(method).uri(uri);
    if body.is_some() {
        request = request.header(header::CONTENT_TYPE, "application/json");
    }
    if let Some(token) = bearer {
        request = request.header(header::AUTHORIZATION, format!("Bearer {token}"));
    }
    let body = body
        .map(|value| Body::from(value.to_string()))
        .unwrap_or_else(Body::empty);

    let response = router
        .clone()
        .oneshot(request.body(body).unwrap())
        .await
        .unwrap();
    let status = response.status();
    let bytes = to_bytes(response.into_body(), 64 * 1024).await.unwrap();
    let json = if bytes.is_empty() {
        Value::Null
    } else {
        serde_json::from_slice(&bytes).unwrap_or(Value::Null)
    };
    (status, json)
}

async fn register_and_verify(pool: &PgPool, app: &Router, email: &str, password: &str) {
    let (status, body) = send(
        app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": password })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    assert_eq!(body["status"], "pending_verification");

    let (user_id,): (Uuid,) = sqlx::query_as("select id from users where email = $1")
        .bind(email)
        .fetch_one(pool)
        .await
        .unwrap();
    sqlx::query("update email_tokens set code_hash = $1 where user_id = $2 and kind = 'verify'")
        .bind(tokens::code_hash(user_id, CODE))
        .bind(user_id)
        .execute(pool)
        .await
        .unwrap();

    let (status, _) = send(
        app,
        "POST",
        "/auth/verify",
        Some(json!({ "token": format!("{email}:{CODE}") })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
}

async fn login(app: &Router, email: &str, password: &str) -> (StatusCode, Value) {
    send(
        app,
        "POST",
        "/auth/login",
        Some(json!({ "email": email, "password": password, "device": "test" })),
        None,
    )
    .await
}

#[sqlx::test]
async fn register_verify_login_me_refresh_reuse_logout(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "anna@example.com";
    register_and_verify(&pool, &app, email, PASSWORD).await;

    let (status, body) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["expires_in"], 900);
    assert_eq!(body["user"]["email"], email);
    assert_eq!(body["user"]["verified"], true);
    let access = body["access"].as_str().unwrap().to_string();
    let first_refresh = body["refresh"].as_str().unwrap().to_string();

    let (status, body) = send(&app, "GET", "/me", None, Some(&access)).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["email"], email);
    assert_eq!(body["verified"], true);

    let (status, body) = send(
        &app,
        "POST",
        "/auth/refresh",
        Some(json!({ "refresh": first_refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let second_refresh = body["refresh"].as_str().unwrap().to_string();
    assert_ne!(first_refresh, second_refresh);
    assert!(!body["access"].as_str().unwrap().is_empty());

    // Backdate the rotation so the replay lands outside the 60 s grace window.
    let old_hash = tokens::refresh_hash(&first_refresh).unwrap();
    sqlx::query(
        "update refresh_tokens set revoked_at = clock_timestamp() - interval '2 minutes'
         where token_hash = $1",
    )
    .bind(old_hash)
    .execute(&pool)
    .await
    .unwrap();

    let (status, body) = send(
        &app,
        "POST",
        "/auth/refresh",
        Some(json!({ "refresh": first_refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

    // Reuse revoked the whole family, including the token from the successful rotation.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/refresh",
        Some(json!({ "refresh": second_refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

    let (status, body) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::OK);
    let third_refresh = body["refresh"].as_str().unwrap().to_string();

    let (status, _) = send(
        &app,
        "POST",
        "/auth/logout",
        Some(json!({ "refresh": third_refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    let (status, _) = send(
        &app,
        "POST",
        "/auth/refresh",
        Some(json!({ "refresh": third_refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);

    // Unknown token is still a successful logout.
    let (status, _) = send(
        &app,
        "POST",
        "/auth/logout",
        Some(json!({ "refresh": "00".repeat(32) })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
}

#[sqlx::test]
async fn weak_password_is_rejected(pool: PgPool) {
    let app = test_app(pool);
    let (status, body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": "weak@example.com", "password": "short" })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "weak_password");
}

#[sqlx::test]
async fn register_and_reset_do_not_reveal_accounts(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "enum@example.com";

    let (first_status, first_body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    let (second_status, second_body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": "another password" })),
        None,
    )
    .await;
    assert_eq!(first_status, StatusCode::ACCEPTED);
    assert_eq!(second_status, StatusCode::ACCEPTED);
    assert_eq!(first_body, second_body);

    // A second register must not create a user or a new code.
    let (users,): (i64,) = sqlx::query_as("select count(*) from users where email = $1")
        .bind(email)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(users, 1);

    let (unknown_status, unknown_body) = login(&app, "nobody@example.com", PASSWORD).await;
    let (wrong_status, wrong_body) = login(&app, email, "wrong password here").await;
    assert_eq!(unknown_status, StatusCode::UNAUTHORIZED);
    assert_eq!(wrong_status, StatusCode::UNAUTHORIZED);
    assert_eq!(unknown_body, wrong_body);

    let (unknown_reset, unknown_reset_body) = send(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": "nobody@example.com" })),
        None,
    )
    .await;
    let (known_reset, known_reset_body) = send(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": email })),
        None,
    )
    .await;
    assert_eq!(unknown_reset, StatusCode::ACCEPTED);
    assert_eq!(known_reset, StatusCode::ACCEPTED);
    assert_eq!(unknown_reset_body, known_reset_body);
}

#[sqlx::test]
async fn login_rate_limit_kicks_in_after_five_tries(pool: PgPool) {
    let app = test_app(pool);
    let email = "flood@example.com";

    for _ in 0..5 {
        let (status, body) = login(&app, email, "not the password").await;
        assert_eq!(status, StatusCode::UNAUTHORIZED);
        assert_eq!(body["error"], "invalid_credentials");
    }
    let (status, body) = login(&app, email, "not the password").await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(body["error"], "rate_limited");
}

#[sqlx::test]
async fn reset_confirm_changes_password_and_revokes_family(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "reset@example.com";
    register_and_verify(&pool, &app, email, PASSWORD).await;

    let (status, body) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::OK);
    let refresh = body["refresh"].as_str().unwrap().to_string();

    let (status, body) = send(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": email })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    assert_eq!(body["status"], "sent");

    let (user_id,): (Uuid,) = sqlx::query_as("select id from users where email = $1")
        .bind(email)
        .fetch_one(&pool)
        .await
        .unwrap();
    sqlx::query("update email_tokens set code_hash = $1 where user_id = $2 and kind = 'reset'")
        .bind(tokens::code_hash(user_id, CODE))
        .bind(user_id)
        .execute(&pool)
        .await
        .unwrap();

    let new_password = "brand new strong password";
    let (status, _) = send(
        &app,
        "POST",
        "/auth/reset/confirm",
        Some(json!({ "token": format!("{email}:{CODE}"), "password": new_password })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (status, _) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    let (status, body) = login(&app, email, new_password).await;
    assert_eq!(status, StatusCode::OK);
    assert!(!body["refresh"].as_str().unwrap().is_empty());

    // The session that existed before the reset is gone.
    let (status, _) = send(
        &app,
        "POST",
        "/auth/refresh",
        Some(json!({ "refresh": refresh })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn delete_account_erases_user_and_rows(pool: PgPool) {
    let router = test_app(pool.clone());
    let email = "erase@example.com";
    register_and_verify(&pool, &router, email, PASSWORD).await;

    let (status, body) = send(
        &router,
        "POST",
        "/auth/login",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let access = body["access"].as_str().unwrap().to_string();

    let (status, _) = send(&router, "DELETE", "/account", None, Some(&access)).await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let left: (i64,) = sqlx::query_as("select count(*) from users where email = $1")
        .bind(email)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(left.0, 0, "user row must be gone");
    let audit: (i64,) = sqlx::query_as("select count(*) from erasure_log")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(audit.0, 1, "one audit row, id only");

    let (status, _) = send(&router, "GET", "/me", None, Some(&access)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    let (status, _) = send(
        &router,
        "POST",
        "/auth/login",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}
