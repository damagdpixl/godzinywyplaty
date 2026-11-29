//! Auth module: routes + handlers for `docs/auth-contract.md`.
//!
//! Layout: `handlers` (HTTP), `tokens` (JWT / refresh / codes), `ratelimit` (auth_attempts).

pub mod handlers;
pub mod ratelimit;
pub mod tokens;

use axum::{
    routing::{delete, get, post},
    Router,
};

use crate::state::AppState;

pub fn routes() -> Router<AppState> {
    Router::new()
        .route("/auth/register", post(handlers::register))
        .route("/auth/verify", post(handlers::verify))
        .route("/auth/login", post(handlers::login))
        .route("/auth/refresh", post(handlers::refresh))
        .route("/auth/logout", post(handlers::logout))
        .route("/auth/reset/request", post(handlers::reset_request))
        .route("/auth/reset/confirm", post(handlers::reset_confirm))
        .route("/me", get(handlers::me))
        .route("/account", delete(handlers::delete_account))
}
