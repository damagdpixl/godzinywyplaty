//! Auth integration tests. Each test gets an isolated database via `sqlx::test`.
//!
//! The dev mailer prints the code to stdout, which a test cannot read back, so after registering the
//! stored hash is replaced with a known code. Everything else goes through the HTTP surface.

use std::net::SocketAddr;
use std::sync::Arc;

use axum::{
    body::{to_bytes, Body},
    extract::ConnectInfo,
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
const DEFAULT_PEER: &str = "127.0.0.1";

fn test_app(pool: PgPool) -> Router {
    test_app_with_proxy(pool, false)
}

fn test_app_with_proxy(pool: PgPool, trust_proxy: bool) -> Router {
    let cfg = Config {
        database_url: String::new(),
        jwt_secret: "test-secret".into(),
        trust_proxy,
        ..Config::from_env()
    };
    app(AppState {
        pool,
        cfg: Arc::new(cfg),
    })
}

async fn response_json(response: axum::response::Response) -> (StatusCode, Value) {
    let status = response.status();
    let bytes = to_bytes(response.into_body(), 64 * 1024).await.unwrap();
    let json = if bytes.is_empty() {
        Value::Null
    } else {
        serde_json::from_slice(&bytes).unwrap_or(Value::Null)
    };
    (status, json)
}

/// Raw request helper for malformed inputs that the JSON `send` helper cannot build.
async fn raw_send(router: &Router, request: Request<Body>) -> (StatusCode, Value) {
    let response = router.clone().oneshot(request).await.unwrap();
    response_json(response).await
}

async fn send_from(
    router: &Router,
    method: &str,
    uri: &str,
    body: Option<Value>,
    bearer: Option<&str>,
    peer: Option<&str>,
    forwarded_for: Option<&str>,
) -> (StatusCode, Value) {
    let mut request = Request::builder().method(method).uri(uri);
    if body.is_some() {
        request = request.header(header::CONTENT_TYPE, "application/json");
    }
    if let Some(token) = bearer {
        request = request.header(header::AUTHORIZATION, format!("Bearer {token}"));
    }
    if let Some(xff) = forwarded_for {
        request = request.header("x-forwarded-for", xff);
    }
    let body = body
        .map(|value| Body::from(value.to_string()))
        .unwrap_or_else(Body::empty);
    let mut request = request.body(body).unwrap();
    let ip = peer.unwrap_or(DEFAULT_PEER);
    let addr: SocketAddr = format!("{ip}:40000").parse().expect("test peer address");
    request.extensions_mut().insert(ConnectInfo(addr));

    let response = router.clone().oneshot(request).await.unwrap();
    response_json(response).await
}

async fn send(
    router: &Router,
    method: &str,
    uri: &str,
    body: Option<Value>,
    bearer: Option<&str>,
) -> (StatusCode, Value) {
    send_from(router, method, uri, body, bearer, None, None).await
}

async fn send_with_peer(
    router: &Router,
    method: &str,
    uri: &str,
    body: Option<Value>,
    peer: &str,
    forwarded_for: Option<&str>,
) -> (StatusCode, Value) {
    send_from(router, method, uri, body, None, Some(peer), forwarded_for).await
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
async fn expired_rotated_refresh_revokes_family(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "expired-rotate@example.com";
    register_and_verify(&pool, &app, email, PASSWORD).await;

    let (status, body) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::OK);
    let first_refresh = body["refresh"].as_str().unwrap().to_string();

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

    // Expire only the rotated token; its revoked_at stays inside the 60 s grace window, so expiry
    // alone must trigger reuse detection instead of the old token_expired early return.
    let old_hash = tokens::refresh_hash(&first_refresh).unwrap();
    sqlx::query("update refresh_tokens set expires_at = now() - interval '1 hour' where token_hash = $1")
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

    // Reuse revoked the whole family, including the live successor.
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
}

#[sqlx::test]
async fn re_register_reissues_verify_code_for_unverified_account(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "stuck@example.com";

    let (status, first_body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);

    let (user_id,): (Uuid,) = sqlx::query_as("select id from users where email = $1")
        .bind(email)
        .fetch_one(&pool)
        .await
        .unwrap();
    // Expire the first code so the account is stuck like after the 15-minute TTL.
    sqlx::query(
        "update email_tokens set expires_at = now() - interval '1 minute'
         where user_id = $1 and kind = 'verify'",
    )
    .bind(user_id)
    .execute(&pool)
    .await
    .unwrap();

    let (status, again_body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    assert_eq!(again_body, first_body);

    let (unused,): (i64,) = sqlx::query_as(
        "select count(*) from email_tokens
         where user_id = $1 and kind = 'verify' and used_at is null",
    )
    .bind(user_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(unused, 1, "exactly one active verify code after re-register");
    let (fresh,): (i64,) = sqlx::query_as(
        "select count(*) from email_tokens
         where user_id = $1 and kind = 'verify' and used_at is null and expires_at > now()",
    )
    .bind(user_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(fresh, 1, "the reissued verify code must be unexpired");

    sqlx::query(
        "update email_tokens set code_hash = $1
         where user_id = $2 and kind = 'verify' and used_at is null",
    )
    .bind(tokens::code_hash(user_id, CODE))
    .bind(user_id)
    .execute(&pool)
    .await
    .unwrap();

    let (status, _) = send(
        &app,
        "POST",
        "/auth/verify",
        Some(json!({ "token": format!("{email}:{CODE}") })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (status, _) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::OK);

    // A verified account gets no new code on re-register.
    let (status, _) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    let (unused,): (i64,) = sqlx::query_as(
        "select count(*) from email_tokens
         where user_id = $1 and kind = 'verify' and used_at is null",
    )
    .bind(user_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(unused, 0);
}

#[sqlx::test]
async fn reset_confirm_verifies_email_and_allows_login(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "unverified-reset@example.com";

    let (status, _) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": email, "password": PASSWORD })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);

    // Never verified: the right password is still 403 not_verified.
    let (status, body) = login(&app, email, PASSWORD).await;
    assert_eq!(status, StatusCode::FORBIDDEN);
    assert_eq!(body["error"], "not_verified");

    let (status, _) = send(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": email })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);

    let (user_id,): (Uuid,) = sqlx::query_as("select id from users where email = $1")
        .bind(email)
        .fetch_one(&pool)
        .await
        .unwrap();
    sqlx::query(
        "update email_tokens set code_hash = $1
         where user_id = $2 and kind = 'reset' and used_at is null",
    )
    .bind(tokens::code_hash(user_id, CODE))
    .bind(user_id)
    .execute(&pool)
    .await
    .unwrap();

    let new_password = "brand new strong password";
    // A wrong reset code is still rejected.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/reset/confirm",
        Some(json!({ "token": format!("{email}:000000"), "password": "wrong code password" })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

    let (status, _) = send(
        &app,
        "POST",
        "/auth/reset/confirm",
        Some(json!({ "token": format!("{email}:{CODE}"), "password": new_password })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (status, body) = login(&app, email, new_password).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["user"]["verified"], true);
}

#[sqlx::test]
async fn verify_is_idempotent_only_for_the_same_code(pool: PgPool) {
    let app = test_app(pool.clone());
    let email = "verify-idem@example.com";
    register_and_verify(&pool, &app, email, PASSWORD).await;

    // Wrong code after verification must be rejected, not a false 204.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/verify",
        Some(json!({ "token": format!("{email}:000000") })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

    // The exact same token stays idempotent.
    let (status, _) = send(
        &app,
        "POST",
        "/auth/verify",
        Some(json!({ "token": format!("{email}:{CODE}") })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    // An unknown address with a valid-looking code is still 401.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/verify",
        Some(json!({ "token": format!("nobody@example.com:{CODE}") })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");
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

    // A second register must not create a user. For an unverified account it reissues a code
    // (covered by re_register_reissues_verify_code_for_unverified_account); the answer is identical.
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

    // Replaying DELETE /account with the same still-valid access token is 401 and adds no row.
    let (status, body) = send(&router, "DELETE", "/account", None, Some(&access)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "token_invalid");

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

#[sqlx::test]
async fn invalid_email_returns_documented_code(pool: PgPool) {
    let app = test_app(pool);

    for bad in ["a@b", "@@", "nope", "a b@example.com", "user@", "a@b..pl", "@example.com"] {
        let (status, body) = send(
            &app,
            "POST",
            "/auth/register",
            Some(json!({ "email": bad, "password": PASSWORD })),
            None,
        )
        .await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "register {bad:?}");
        assert_eq!(body["error"], "invalid_email", "register {bad:?}");
        assert!(body["message"].as_str().is_some_and(|m| !m.is_empty()));

        let (status, body) = send(
            &app,
            "POST",
            "/auth/reset/request",
            Some(json!({ "email": bad })),
            None,
        )
        .await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "reset/request {bad:?}");
        assert_eq!(body["error"], "invalid_email", "reset/request {bad:?}");
    }

    // A well-formed address with a short password is still weak_password, not invalid_email.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/register",
        Some(json!({ "email": "anna@example.com", "password": "short" })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "weak_password");

    // reset/request stays 202 for a well-formed address, known or not.
    let (status, body) = send(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": "nobody@example.com" })),
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    assert_eq!(body["status"], "sent");
}

#[sqlx::test]
async fn malformed_json_rejections_are_json_bad_request(pool: PgPool) {
    let app = test_app(pool);

    let malformed = Request::builder()
        .method("POST")
        .uri("/auth/login")
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from("{\"email\": "))
        .unwrap();
    let (status, body) = raw_send(&app, malformed).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_request");
    assert!(body["message"].as_str().is_some_and(|m| !m.is_empty()));

    let missing_content_type = Request::builder()
        .method("POST")
        .uri("/auth/login")
        .body(Body::from(
            json!({ "email": "anna@example.com", "password": PASSWORD }).to_string(),
        ))
        .unwrap();
    let (status, body) = raw_send(&app, missing_content_type).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_request");

    let missing_field = Request::builder()
        .method("POST")
        .uri("/auth/login")
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(json!({ "email": "anna@example.com" }).to_string()))
        .unwrap();
    let (status, body) = raw_send(&app, missing_field).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_request");

    let wrong_type = Request::builder()
        .method("POST")
        .uri("/auth/login")
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(
            json!({ "email": 7, "password": PASSWORD }).to_string(),
        ))
        .unwrap();
    let (status, body) = raw_send(&app, wrong_type).await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_request");
}

#[sqlx::test]
async fn login_ip_limit_uses_tcp_peer_not_forwarded_for(pool: PgPool) {
    let app = test_app(pool);

    // Every request rotates X-Forwarded-For and uses a different e-mail, so only the per-IP rule
    // can stop the sixth request. The key must come from the TCP peer, not the header.
    for i in 0..5 {
        let (status, body) = send_with_peer(
            &app,
            "POST",
            "/auth/login",
            Some(json!({ "email": format!("spoof-{i}@example.com"), "password": "wrong password" })),
            "203.0.113.7",
            Some(&format!("198.51.100.{i}")),
        )
        .await;
        assert_eq!(status, StatusCode::UNAUTHORIZED, "attempt {i}");
        assert_eq!(body["error"], "invalid_credentials");
    }
    let (status, body) = send_with_peer(
        &app,
        "POST",
        "/auth/login",
        Some(json!({ "email": "spoof-5@example.com", "password": "wrong password" })),
        "203.0.113.7",
        Some("198.51.100.200"),
    )
    .await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(body["error"], "rate_limited");
}

#[sqlx::test]
async fn trusted_proxy_uses_rightmost_forwarded_for_hop(pool: PgPool) {
    let app = test_app_with_proxy(pool, true);

    // One peer, one rightmost hop; changing only the attacker-supplied left hops must not mint
    // fresh buckets.
    for i in 0..5 {
        let (status, body) = send_with_peer(
            &app,
            "POST",
            "/auth/login",
            Some(json!({ "email": format!("proxy-{i}@example.com"), "password": "wrong password" })),
            "127.0.0.1",
            Some(&format!("10.0.0.{i}, 198.51.100.9")),
        )
        .await;
        assert_eq!(status, StatusCode::UNAUTHORIZED, "attempt {i}");
        assert_eq!(body["error"], "invalid_credentials");
    }
    let (status, body) = send_with_peer(
        &app,
        "POST",
        "/auth/login",
        Some(json!({ "email": "proxy-extra@example.com", "password": "wrong password" })),
        "127.0.0.1",
        Some("10.0.0.77, 198.51.100.9"),
    )
    .await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(body["error"], "rate_limited");

    // A different rightmost client IP is a different bucket.
    let (status, body) = send_with_peer(
        &app,
        "POST",
        "/auth/login",
        Some(json!({ "email": "proxy-other@example.com", "password": "wrong password" })),
        "127.0.0.1",
        Some("10.0.0.1, 198.51.100.10"),
    )
    .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "invalid_credentials");
}

#[sqlx::test]
async fn reset_request_has_per_ip_limit(pool: PgPool) {
    let app = test_app(pool);

    for i in 0..10 {
        let (status, body) = send_with_peer(
            &app,
            "POST",
            "/auth/reset/request",
            Some(json!({ "email": format!("reset-{i}@example.com") })),
            "203.0.113.8",
            None,
        )
        .await;
        assert_eq!(status, StatusCode::ACCEPTED, "request {i}");
        assert_eq!(body["status"], "sent");
    }
    let (status, body) = send_with_peer(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": "reset-over@example.com" })),
        "203.0.113.8",
        None,
    )
    .await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(body["error"], "rate_limited");

    // Another peer still has its own budget.
    let (status, body) = send_with_peer(
        &app,
        "POST",
        "/auth/reset/request",
        Some(json!({ "email": "reset-other@example.com" })),
        "203.0.113.9",
        None,
    )
    .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    assert_eq!(body["status"], "sent");
}
