//! Fixed-window counters in `auth_attempts`. Checked before Argon2 so a flood never reaches hashing.
//!
//! `allow` takes a per-key advisory lock and performs the count + insert in one transaction, so
//! concurrent requests for the same key serialize and can never overshoot the cap. Stale rows are
//! pruned opportunistically in the same transaction: every rule window is at most
//! `MAX_RULE_WINDOW_SECS`, so anything older cannot affect any rule.

use sqlx::PgPool;

/// Longest rule window in this module (e-mail reset/register windows are one hour). A row older
/// than this is expired for every rule and is deleted by `allow`.
pub const MAX_RULE_WINDOW_SECS: i64 = 60 * 60;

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
///
/// The check and the inserts run in one transaction under a per-key advisory lock. Locking the
/// keys in sorted order keeps two multi-rule requests from deadlocking on each other's rule order.
pub async fn allow(pool: &PgPool, rules: &[Rule]) -> Result<bool, sqlx::Error> {
    if rules.is_empty() {
        return Ok(true);
    }
    let mut tx = pool.begin().await?;
    let mut keys: Vec<&str> = rules.iter().map(|rule| rule.key.as_str()).collect();
    keys.sort_unstable();
    keys.dedup();
    for key in keys {
        sqlx::query("select pg_advisory_xact_lock(hashtextextended($1, 0::bigint))")
            .bind(key)
            .execute(&mut *tx)
            .await?;
    }
    for rule in rules {
        let (hits,): (i64,) = sqlx::query_as(
            "select count(*) from auth_attempts where key = $1 and at > now() - interval '1 second' * $2",
        )
        .bind(&rule.key)
        .bind(rule.window_secs)
        .fetch_one(&mut *tx)
        .await?;
        if hits >= rule.max {
            tx.rollback().await?;
            return Ok(false);
        }
    }
    for rule in rules {
        sqlx::query("insert into auth_attempts (key) values ($1)")
            .bind(&rule.key)
            .execute(&mut *tx)
            .await?;
    }
    // Expired rows for the keys just checked (indexed), then a global sweep of rows older than
    // every possible rule window so abandoned keys cannot grow the table without bound.
    for rule in rules {
        sqlx::query(
            "delete from auth_attempts where key = $1 and at <= now() - interval '1 second' * $2",
        )
        .bind(&rule.key)
        .bind(rule.window_secs)
        .execute(&mut *tx)
        .await?;
    }
    let prune_secs = rules
        .iter()
        .map(|rule| rule.window_secs)
        .max()
        .unwrap_or(0)
        .max(MAX_RULE_WINDOW_SECS);
    sqlx::query("delete from auth_attempts where at <= now() - interval '1 second' * $1")
        .bind(prune_secs)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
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
