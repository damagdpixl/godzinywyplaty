use std::net::SocketAddr;
use std::sync::Arc;

use gw_server::{app, AppState, Config};
use sqlx::postgres::PgPoolOptions;

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "info,tower_http=debug".into()),
        )
        .init();

    let cfg = Config::from_env();
    let dev = std::env::var("GW_DEV_MODE").ok().as_deref() == Some("1");
    if let Err(e) = gw_server::config::check_jwt_secret(&cfg.jwt_secret, dev) {
        eprintln!("refusing to start: {e}");
        std::process::exit(1);
    }

    let pool = PgPoolOptions::new()
        .max_connections(10)
        .connect(&cfg.database_url)
        .await?;

    sqlx::migrate!("./migrations").run(&pool).await?;

    let listener = tokio::net::TcpListener::bind(&cfg.bind).await?;
    tracing::info!(addr = %cfg.bind, "gw-server listening");

    let state = AppState {
        pool,
        cfg: Arc::new(cfg),
    };
    // ConnectInfo supplies the TCP peer address for per-IP rate limits; without
    // `into_make_service_with_connect_info` the handlers cannot see the real peer.
    axum::serve(
        listener,
        app(state).into_make_service_with_connect_info::<SocketAddr>(),
    )
    .await?;
    Ok(())
}
