/// Runtime configuration. Every value has a dev default so `cargo run` works
/// against the bundled docker-compose stack with no env at all.
pub struct Config {
    pub database_url: String,
    pub jwt_secret: String,
    pub bind: String,
    pub access_ttl_secs: u64,
    pub refresh_ttl_secs: u64,
    pub public_base_url: String,
}

impl Config {
    pub fn from_env() -> Self {
        Self {
            database_url: var("DATABASE_URL", "postgres://gw:gw@localhost:5433/gw"),
            jwt_secret: var("JWT_SECRET", "dev-only-insecure-secret-change-me"),
            bind: var("BIND", "0.0.0.0:8081"),
            access_ttl_secs: secs("ACCESS_TTL_SECS", 900),
            refresh_ttl_secs: secs("REFRESH_TTL_SECS", 30 * 24 * 60 * 60),
            public_base_url: var("PUBLIC_BASE_URL", "http://localhost:8081"),
        }
    }
}

fn var(key: &str, default: &str) -> String {
    std::env::var(key).unwrap_or_else(|_| default.to_string())
}

fn secs(key: &str, default: u64) -> u64 {
    std::env::var(key)
        .ok()
        .and_then(|v| v.parse().ok())
        .unwrap_or(default)
}
