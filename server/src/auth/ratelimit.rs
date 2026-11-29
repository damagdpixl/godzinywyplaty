//! Fixed-window counters in `auth_attempts`. Checked before Argon2 so a flood never reaches hashing.
//!
//! Rows are never pruned here; the table is small and `auth_attempts_key_at_idx` keeps counts cheap.
//! Add a periodic `delete from auth_attempts where at < now() - interval '7 days'` when traffic grows.

use sqlx::PgPool;

pub struct Rule {
    pub key: String,
    pub max: i64,
    pub window_secs: i64,
}

pub fn ip_key(ip: &str) -> String {
    format!("ip:{ip}")
}

/// The stored key is a hash: `auth_attempts` must never accumulate a plain address book.
pub fn email_key(email: &str) -> String {
    use sha2::{Digest, Sha256};
    let digest = Sha256::digest(email.trim().to_lowercase().as_bytes());
    format!("email:{}", hex(&digest))
}

/// Counts every rule, and records one hit per rule only when all are under the limit.
/// A blocked request is not recorded, so the window still drains.
pub async fn allow(pool: &PgPool, rules: &[Rule]) -> Result<bool, sqlx::Error> {
    for rule in rules {
        let (hits,): (i64,) = sqlx::query_as(
            "select count(*) from auth_attempts where key = $1 and at > now() - interval '1 second' * $2",
        )
        .bind(&rule.key)
        .bind(rule.window_secs)
        .fetch_one(pool)
        .await?;
        if hits >= rule.max {
            return Ok(false);
        }
    }
    for rule in rules {
        sqlx::query("insert into auth_attempts (key) values ($1)")
            .bind(&rule.key)
            .execute(pool)
            .await?;
    }
    Ok(true)
}

fn hex(raw: &[u8]) -> String {
    const DIGITS: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(raw.len() * 2);
    for b in raw {
        out.push(DIGITS[(b >> 4) as usize] as char);
        out.push(DIGITS[(b & 0xf) as usize] as char);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn email_key_hashes_and_normalises() {
        assert_eq!(email_key(" A@B.pl "), email_key("a@b.pl"));
        assert!(!email_key("a@b.pl").contains("a@b.pl"));
    }
}
