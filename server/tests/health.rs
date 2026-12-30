use std::sync::Arc;

use axum::{
    body::{to_bytes, Body},
    http::{Request, StatusCode},
};
use gw_server::{app, AppState, Config};
use sqlx::postgres::PgPoolOptions;
use tower::ServiceExt;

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

#[tokio::test]
async fn health_reports_db() {
    let url = database_url();

    let pool = PgPoolOptions::new()
        .max_connections(2)
        .connect(&url)
        .await
        .expect("connect to DATABASE_URL");
    sqlx::migrate!("./migrations")
        .run(&pool)
        .await
        .expect("run migrations");

    let cfg = Config {
        database_url: url,
        ..Config::from_env()
    };
    let state = AppState {
        pool,
        cfg: Arc::new(cfg),
    };

    let res = app(state)
        .oneshot(
            Request::builder()
                .uri("/health")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let body = to_bytes(res.into_body(), 1024).await.unwrap();
    let json: serde_json::Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(json["ok"], true);
    assert_eq!(json["db"], true);
}
