/// Runtime configuration. Every value has a dev default so `cargo run` works
/// against the bundled docker-compose stack with no env at all.
pub struct Config {
    pub database_url: String,
    pub jwt_secret: String,
    pub bind: String,
    /// `GW_TRUST_PROXY=1`: key per-IP limits on the rightmost `X-Forwarded-For` hop. Only enable
    /// when the server is behind a proxy (Caddy, cloudflared) that appends the real peer address.
    pub trust_proxy: bool,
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
            trust_proxy: var("GW_TRUST_PROXY", "0") == "1",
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

/// Refuses a secret that would make HS256 tokens forgeable.
///
/// An empty secret is always rejected (an empty HMAC key still signs). Outside `GW_DEV_MODE=1`
/// the repo's known dev default, a `CHANGE_ME` placeholder and anything shorter than 32 chars
/// are rejected too, so a deployed server can never boot with a guessable key.
pub fn check_jwt_secret(secret: &str, dev_mode: bool) -> Result<(), String> {
    if secret.is_empty() {
        return Err("JWT_SECRET must not be empty".to_string());
    }
    if !dev_mode {
        if secret == "dev-only-insecure-secret-change-me" {
            return Err("JWT_SECRET must not be the development default".to_string());
        }
        if secret.contains("CHANGE_ME") {
            return Err("JWT_SECRET still contains a CHANGE_ME placeholder".to_string());
        }
        if secret.len() < 32 {
            return Err("JWT_SECRET must be at least 32 characters".to_string());
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_secret_is_always_rejected() {
        assert!(check_jwt_secret("", false).is_err());
        assert!(check_jwt_secret("", true).is_err());
    }

    #[test]
    fn default_secret_is_rejected_outside_dev_mode() {
        assert!(check_jwt_secret("dev-only-insecure-secret-change-me", false).is_err());
    }

    #[test]
    fn short_secret_is_rejected_outside_dev_mode() {
        assert!(check_jwt_secret("short", false).is_err());
        assert!(check_jwt_secret("0123456789012345678901234567890", false).is_err());
    }

    #[test]
    fn change_me_placeholder_is_rejected_outside_dev_mode() {
        assert!(check_jwt_secret("CHANGE_ME_64_RANDOM_CHARS", false).is_err());
        assert!(check_jwt_secret("prefix-CHANGE_ME-0123456789012345678901234567890", false).is_err());
    }

    #[test]
    fn default_secret_is_allowed_in_dev_mode() {
        assert!(check_jwt_secret("dev-only-insecure-secret-change-me", true).is_ok());
    }

    #[test]
    fn strong_secret_is_accepted() {
        assert!(check_jwt_secret("01234567890123456789012345678901", false).is_ok());
    }
}
