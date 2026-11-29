//! `/sync` push/pull. Contract: `docs/sync-contract.md`.

pub(crate) mod handlers;

use axum::{routing::get, Router};

use crate::AppState;

pub fn routes() -> Router<AppState> {
    Router::new().route("/sync", get(handlers::pull).put(handlers::push))
}
