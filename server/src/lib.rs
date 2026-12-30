pub mod auth;
pub mod config;
pub mod error;
pub mod extract;
pub mod state;
pub mod sync;

use axum::{extract::State, http::StatusCode, routing::get, Json, Router};
use tower_http::trace::TraceLayer;

pub use config::Config;
pub use error::ApiError;
pub use state::AppState;

pub fn app(state: AppState) -> Router {
    Router::<AppState>::new()
        .route("/health", get(health))
        .merge(auth::routes())
        .merge(sync::routes())
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

#[derive(serde::Serialize)]
struct Health {
    ok: bool,
    db: bool,
}

async fn health(State(state): State<AppState>) -> impl axum::response::IntoResponse {
    match sqlx::query("select 1").execute(&state.pool).await {
        Ok(_) => (StatusCode::OK, Json(Health { ok: true, db: true })),
        Err(e) => {
            tracing::error!(error = %e, "health check: database unreachable");
            (
                StatusCode::SERVICE_UNAVAILABLE,
                Json(Health { ok: false, db: false }),
            )
        }
    }
}
