//! Auth endpoints. Wire format: `docs/auth-contract.md`.
//!
//! Rules enforced here: no account enumeration, rate limit before Argon2, refresh rotation with
//! family-wide revocation on replay, one active e-mail code per kind.

use argon2::{
    password_hash::{rand_core::OsRng, PasswordHash, SaltString},
    Algorithm, Argon2, Params, PasswordHasher, PasswordVerifier, Version,
};
use axum::{
    extract::State,
    http::{header, HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use chrono::{DateTime, Duration, Utc};
use serde::Deserialize;
use serde_json::json;
use sqlx::{FromRow, PgPool};
use uuid::Uuid;

use crate::{
    error::ApiError,
    extract::{client_ip, ApiJson, PeerAddr},
    state::AppState,
};

use super::{
    ratelimit::{self, Rule},
    tokens,
};

const LOGIN_MAX: i64 = 5;
const LOGIN_WINDOW_SECS: i64 = 15 * 60;
const RESET_MAX: i64 = 3;
const RESET_IP_MAX: i64 = 10;
const RESET_WINDOW_SECS: i64 = 60 * 60;
const REGISTER_MAX: i64 = 10;
const REGISTER_WINDOW_SECS: i64 = 60 * 60;
const PASSWORD_MIN_CHARS: usize = 10;
const PASSWORD_MAX_BYTES: usize = 256;

#[derive(Deserialize)]
pub struct RegisterBody {
    email: String,
    password: String,
}

#[derive(Deserialize)]
pub struct VerifyBody {
    token: String,
}

#[derive(Deserialize)]
pub struct LoginBody {
    email: String,
    password: String,
    #[serde(default)]
    device: Option<String>,
}

#[derive(Deserialize)]
pub struct RefreshBody {
    refresh: String,
}

#[derive(Deserialize)]
pub struct ResetRequestBody {
    email: String,
}

#[derive(Deserialize)]
pub struct ResetConfirmBody {
    token: String,
    password: String,
}

#[derive(FromRow)]
struct RefreshRow {
    id: Uuid,
    user_id: Uuid,
    family: Uuid,
    issued_at: DateTime<Utc>,
    expires_at: DateTime<Utc>,
    revoked_at: Option<DateTime<Utc>>,
}

#[derive(FromRow)]
struct CodeRow {
    id: Uuid,
    code_hash: Vec<u8>,
    expires_at: DateTime<Utc>,
    used_at: Option<DateTime<Utc>>,
    attempts: i32,
}

pub async fn register(
    State(state): State<AppState>,
    PeerAddr(peer): PeerAddr,
    headers: HeaderMap,
    ApiJson(body): ApiJson<RegisterBody>,
) -> Result<impl IntoResponse, ApiError> {
    let email = normalize_email(&body.email);
    if !valid_email(&email) {
        return Err(ApiError::InvalidEmail);
    }
    if !valid_password(&body.password) {
        return Err(ApiError::WeakPassword);
    }
    let ip = ratelimit::ip_key(&client_ip(peer, &headers, state.cfg.trust_proxy));
    let allowed = ratelimit::allow(
        &state.pool,
        &[Rule {
            key: ip,
            max: REGISTER_MAX,
            window_secs: REGISTER_WINDOW_SECS,
        }],
    )
    .await?;
    if !allowed {
        return Err(ApiError::RateLimited);
    }

    let hash = hash_password(&body.password)?;
    let mut tx = state.pool.begin().await?;
    let created: Option<(Uuid,)> = sqlx::query_as(
        "insert into users (email, password_hash) values ($1, $2)
         on conflict (email) do nothing returning id",
    )
    .bind(&email)
    .bind(&hash)
    .fetch_optional(&mut *tx)
    .await?;

    if let Some((user_id,)) = created {
        let code = tokens::new_code();
        sqlx::query(
            "insert into email_tokens (user_id, kind, code_hash, expires_at)
             values ($1, 'verify', $2, clock_timestamp() + interval '1 minute' * $3)",
        )
        .bind(user_id)
        .bind(tokens::code_hash(user_id, &code))
        .bind(tokens::CODE_TTL_MINUTES)
        .execute(&mut *tx)
        .await?;
        tx.commit().await?;
        dev_mail(&email, "verify", &code);
    } else {
        // Re-registering an unverified address reissues a fresh code (there is no resend route),
        // keeping the same 202 answer. A verified account gets no new code.
        let existing: Option<(Uuid, Option<DateTime<Utc>>)> = sqlx::query_as(
            "select id, email_verified_at from users where email = $1 and deleted_at is null",
        )
        .bind(&email)
        .fetch_optional(&mut *tx)
        .await?;
        if let Some((user_id, verified_at)) = existing {
            if verified_at.is_none() {
                let code = tokens::new_code();
                sqlx::query(
                    "update email_tokens set used_at = clock_timestamp()
                     where user_id = $1 and kind = 'verify' and used_at is null",
                )
                .bind(user_id)
                .execute(&mut *tx)
                .await?;
                sqlx::query(
                    "insert into email_tokens (user_id, kind, code_hash, expires_at)
                     values ($1, 'verify', $2, clock_timestamp() + interval '1 minute' * $3)",
                )
                .bind(user_id)
                .bind(tokens::code_hash(user_id, &code))
                .bind(tokens::CODE_TTL_MINUTES)
                .execute(&mut *tx)
                .await?;
                tx.commit().await?;
                dev_mail(&email, "verify", &code);
            }
        }
    }
    // An existing address gets the same answer: register never confirms an account.
    Ok((
        StatusCode::ACCEPTED,
        Json(json!({ "status": "pending_verification" })),
    ))
}

pub async fn verify(
    State(state): State<AppState>,
    ApiJson(body): ApiJson<VerifyBody>,
) -> Result<impl IntoResponse, ApiError> {
    let (email, code) = parse_code_token(&body.token)?;
    let user: Option<(Uuid,)> =
        sqlx::query_as("select id from users where email = $1 and deleted_at is null")
            .bind(normalize_email(email))
            .fetch_optional(&state.pool)
            .await?;
    let Some((user_id,)) = user else {
        return Err(ApiError::TokenInvalid);
    };

    let mut tx = state.pool.begin().await?;
    let row: Option<CodeRow> = sqlx::query_as(
        "select id, code_hash, expires_at, used_at, attempts from email_tokens
         where user_id = $1 and kind = 'verify' order by expires_at desc limit 1",
    )
    .bind(user_id)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(row) = row else {
        return Err(ApiError::TokenInvalid);
    };
    // Only the exact same code is idempotent. A wrong code on an already-used row must not
    // return 204 (that would be a false success and an account-existence oracle).
    if row.code_hash != tokens::code_hash(user_id, code) {
        if row.used_at.is_none() && row.attempts < tokens::CODE_MAX_ATTEMPTS {
            sqlx::query("update email_tokens set attempts = attempts + 1 where id = $1")
                .bind(row.id)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
        }
        return Err(ApiError::TokenInvalid);
    }
    if row.used_at.is_some() {
        return Ok(StatusCode::NO_CONTENT); // idempotent: verifying twice with the same code is not an error
    }
    if row.expires_at <= Utc::now() {
        return Err(ApiError::TokenExpired);
    }
    if row.attempts >= tokens::CODE_MAX_ATTEMPTS {
        return Err(ApiError::TokenInvalid);
    }

    sqlx::query("update email_tokens set used_at = now() where id = $1")
        .bind(row.id)
        .execute(&mut *tx)
        .await?;
    sqlx::query(
        "update users set email_verified_at = coalesce(email_verified_at, now()) where id = $1",
    )
    .bind(user_id)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn login(
    State(state): State<AppState>,
    PeerAddr(peer): PeerAddr,
    headers: HeaderMap,
    ApiJson(body): ApiJson<LoginBody>,
) -> Result<impl IntoResponse, ApiError> {
    let email = normalize_email(&body.email);
    let allowed = ratelimit::allow(
        &state.pool,
        &[
            Rule {
                key: ratelimit::ip_key(&client_ip(peer, &headers, state.cfg.trust_proxy)),
                max: LOGIN_MAX,
                window_secs: LOGIN_WINDOW_SECS,
            },
            Rule {
                key: ratelimit::email_key(&email),
                max: LOGIN_MAX,
                window_secs: LOGIN_WINDOW_SECS,
            },
        ],
    )
    .await?;
    if !allowed {
        return Err(ApiError::RateLimited);
    }

    let found: Option<(Uuid, String, Option<DateTime<Utc>>)> = sqlx::query_as(
        "select id, password_hash, email_verified_at from users
         where email = $1 and deleted_at is null",
    )
    .bind(&email)
    .fetch_optional(&state.pool)
    .await?;

    let Some((user_id, hash, verified_at)) = found else {
        // Same Argon2 work as a real check, so a missing account costs the same.
        let salt = SaltString::generate(&mut OsRng);
        let _ = hasher().hash_password(body.password.as_bytes(), &salt);
        return Err(ApiError::InvalidCredentials);
    };
    if !password_matches(&body.password, &hash)? {
        return Err(ApiError::InvalidCredentials);
    }
    if verified_at.is_none() {
        return Err(ApiError::NotVerified);
    }

    let (access, refresh) = issue_tokens(
        &state.pool,
        &state.cfg,
        user_id,
        None,
        body.device.as_deref(),
    )
    .await?;
    Ok(Json(json!({
        "access": access,
        "refresh": refresh,
        "expires_in": state.cfg.access_ttl_secs,
        "user": { "id": user_id, "email": email, "verified": true },
    })))
}

pub async fn refresh(
    State(state): State<AppState>,
    ApiJson(body): ApiJson<RefreshBody>,
) -> Result<impl IntoResponse, ApiError> {
    let Some(hash) = tokens::refresh_hash(&body.refresh) else {
        return Err(ApiError::TokenInvalid);
    };
    let mut tx = state.pool.begin().await?;
    let row: Option<RefreshRow> = sqlx::query_as(
        "select t.id, t.user_id, t.family, t.issued_at, t.expires_at, t.revoked_at
         from refresh_tokens t join users u on u.id = t.user_id
         where t.token_hash = $1 and u.deleted_at is null
         for update of t",
    )
    .bind(&hash)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(row) = row else {
        return Err(ApiError::TokenInvalid);
    };

    if let Some(revoked_at) = row.revoked_at {
        // This token was already rotated. A live successor means rotation, not family revocation;
        // within the grace window it is a retry (client lost the response), otherwise it is theft.
        // Expiry is checked here, after the revoked branch: an expired rotated token still counts
        // as reuse and revokes the whole family.
        let (live_successor,): (bool,) = sqlx::query_as(
            "select exists(select 1 from refresh_tokens
                           where family = $1 and issued_at > $2 and revoked_at is null)",
        )
        .bind(row.family)
        .bind(row.issued_at)
        .fetch_one(&mut *tx)
        .await?;
        let fresh = Utc::now() - revoked_at <= Duration::seconds(tokens::REFRESH_GRACE_SECS);
        if !live_successor || !fresh || row.expires_at <= Utc::now() {
            revoke_family(&mut tx, row.family).await?;
            tx.commit().await?;
            return Err(ApiError::TokenInvalid);
        }
    } else {
        if row.expires_at <= Utc::now() {
            return Err(ApiError::TokenExpired);
        }
        sqlx::query("update refresh_tokens set revoked_at = clock_timestamp() where id = $1")
            .bind(row.id)
            .execute(&mut *tx)
            .await?;
    }

    let access = tokens::access_token(
        &state.cfg.jwt_secret,
        row.user_id,
        state.cfg.access_ttl_secs as i64,
    )?;
    let refresh = insert_refresh_token(
        &mut tx,
        row.user_id,
        row.family,
        None,
        state.cfg.refresh_ttl_secs,
    )
    .await?;
    tx.commit().await?;
    Ok(Json(json!({
        "access": access,
        "refresh": refresh,
        "expires_in": state.cfg.access_ttl_secs,
    })))
}

pub async fn logout(
    State(state): State<AppState>,
    ApiJson(body): ApiJson<RefreshBody>,
) -> Result<impl IntoResponse, ApiError> {
    if let Some(hash) = tokens::refresh_hash(&body.refresh) {
        sqlx::query(
            "update refresh_tokens set revoked_at = clock_timestamp()
             where family = (select family from refresh_tokens where token_hash = $1)
               and revoked_at is null",
        )
        .bind(hash)
        .execute(&state.pool)
        .await?;
    }
    Ok(StatusCode::NO_CONTENT) // unknown token is still a successful logout
}

pub async fn reset_request(
    State(state): State<AppState>,
    PeerAddr(peer): PeerAddr,
    headers: HeaderMap,
    ApiJson(body): ApiJson<ResetRequestBody>,
) -> Result<impl IntoResponse, ApiError> {
    let email = normalize_email(&body.email);
    if !valid_email(&email) {
        return Err(ApiError::InvalidEmail);
    }
    let allowed = ratelimit::allow(
        &state.pool,
        &[
            Rule {
                key: ratelimit::email_key(&email),
                max: RESET_MAX,
                window_secs: RESET_WINDOW_SECS,
            },
            Rule {
                key: ratelimit::ip_key(&client_ip(peer, &headers, state.cfg.trust_proxy)),
                max: RESET_IP_MAX,
                window_secs: RESET_WINDOW_SECS,
            },
        ],
    )
    .await?;
    if !allowed {
        return Err(ApiError::RateLimited);
    }

    let user: Option<(Uuid,)> =
        sqlx::query_as("select id from users where email = $1 and deleted_at is null")
            .bind(&email)
            .fetch_optional(&state.pool)
            .await?;
    if let Some((user_id,)) = user {
        let code = tokens::new_code();
        sqlx::query(
            "update email_tokens set used_at = now()
             where user_id = $1 and kind = 'reset' and used_at is null",
        )
        .bind(user_id)
        .execute(&state.pool)
        .await?;
        sqlx::query(
            "insert into email_tokens (user_id, kind, code_hash, expires_at)
             values ($1, 'reset', $2, clock_timestamp() + interval '1 minute' * $3)",
        )
        .bind(user_id)
        .bind(tokens::code_hash(user_id, &code))
        .bind(tokens::CODE_TTL_MINUTES)
        .execute(&state.pool)
        .await?;
        dev_mail(&email, "reset", &code);
    }
    Ok((StatusCode::ACCEPTED, Json(json!({ "status": "sent" }))))
}

pub async fn reset_confirm(
    State(state): State<AppState>,
    ApiJson(body): ApiJson<ResetConfirmBody>,
) -> Result<impl IntoResponse, ApiError> {
    if !valid_password(&body.password) {
        return Err(ApiError::WeakPassword);
    }
    let (email, code) = parse_code_token(&body.token)?;
    let user: Option<(Uuid,)> =
        sqlx::query_as("select id from users where email = $1 and deleted_at is null")
            .bind(normalize_email(email))
            .fetch_optional(&state.pool)
            .await?;
    let Some((user_id,)) = user else {
        return Err(ApiError::TokenInvalid);
    };

    let mut tx = state.pool.begin().await?;
    let row: Option<CodeRow> = sqlx::query_as(
        "select id, code_hash, expires_at, used_at, attempts from email_tokens
         where user_id = $1 and kind = 'reset' order by expires_at desc limit 1",
    )
    .bind(user_id)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(row) = row else {
        return Err(ApiError::TokenInvalid);
    };
    if row.used_at.is_some() {
        return Err(ApiError::TokenInvalid); // reset codes are single use, no idempotency
    }
    if row.expires_at <= Utc::now() {
        return Err(ApiError::TokenExpired);
    }
    if row.attempts >= tokens::CODE_MAX_ATTEMPTS {
        return Err(ApiError::TokenInvalid);
    }
    if row.code_hash != tokens::code_hash(user_id, code) {
        sqlx::query("update email_tokens set attempts = attempts + 1 where id = $1")
            .bind(row.id)
            .execute(&mut *tx)
            .await?;
        tx.commit().await?;
        return Err(ApiError::TokenInvalid);
    }

    let hash = hash_password(&body.password)?;
    // Possession of the reset code proves mailbox control, so the address counts as verified.
    sqlx::query(
        "update users set password_hash = $1, email_verified_at = coalesce(email_verified_at, now())
         where id = $2",
    )
    .bind(&hash)
    .bind(user_id)
    .execute(&mut *tx)
    .await?;
    sqlx::query("update email_tokens set used_at = now() where id = $1")
        .bind(row.id)
        .execute(&mut *tx)
        .await?;
    sqlx::query(
        "update refresh_tokens set revoked_at = clock_timestamp()
         where user_id = $1 and revoked_at is null",
    )
    .bind(user_id)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn me(
    State(state): State<AppState>,
    headers: HeaderMap,
) -> Result<impl IntoResponse, ApiError> {
    let bearer = headers
        .get(header::AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.strip_prefix("Bearer "))
        .ok_or(ApiError::TokenInvalid)?;
    let user_id = match tokens::access_subject(&state.cfg.jwt_secret, bearer) {
        Ok(id) => id,
        Err(tokens::AccessError::Expired) => return Err(ApiError::TokenExpired),
        Err(tokens::AccessError::Invalid) => return Err(ApiError::TokenInvalid),
    };
    let row: Option<(String, Option<DateTime<Utc>>)> = sqlx::query_as(
        "select email, email_verified_at from users where id = $1 and deleted_at is null",
    )
    .bind(user_id)
    .fetch_optional(&state.pool)
    .await?;
    let Some((email, verified_at)) = row else {
        return Err(ApiError::TokenInvalid);
    };
    Ok(Json(json!({
        "id": user_id,
        "email": email,
        "verified": verified_at.is_some(),
    })))
}

async fn issue_tokens(
    pool: &PgPool,
    cfg: &crate::config::Config,
    user_id: Uuid,
    family: Option<Uuid>,
    device: Option<&str>,
) -> Result<(String, String), ApiError> {
    let access = tokens::access_token(&cfg.jwt_secret, user_id, cfg.access_ttl_secs as i64)?;
    let mut tx = pool.begin().await?;
    let refresh = insert_refresh_token(
        &mut tx,
        user_id,
        family.unwrap_or_else(Uuid::new_v4),
        device,
        cfg.refresh_ttl_secs,
    )
    .await?;
    tx.commit().await?;
    Ok((access, refresh))
}

/// Inserts a fresh refresh token; returns the only copy of the plaintext.
async fn insert_refresh_token(
    tx: &mut sqlx::Transaction<'_, sqlx::Postgres>,
    user_id: Uuid,
    family: Uuid,
    device: Option<&str>,
    ttl_secs: u64,
) -> Result<String, ApiError> {
    let refresh = tokens::new_refresh();
    let hash = tokens::refresh_hash(&refresh).expect("new_refresh is valid hex");
    sqlx::query(
        "insert into refresh_tokens (user_id, token_hash, family, issued_at, expires_at, user_agent)
         values ($1, $2, $3, clock_timestamp(),
                 clock_timestamp() + interval '1 second' * $4, $5)",
    )
    .bind(user_id)
    .bind(hash)
    .bind(family)
    .bind(ttl_secs as i64)
    .bind(device.map(|d| d.chars().take(512).collect::<String>()))
    .execute(&mut **tx)
    .await?;
    Ok(refresh)
}

async fn revoke_family(
    tx: &mut sqlx::Transaction<'_, sqlx::Postgres>,
    family: Uuid,
) -> Result<(), ApiError> {
    sqlx::query(
        "update refresh_tokens set revoked_at = clock_timestamp()
         where family = $1 and revoked_at is null",
    )
    .bind(family)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

fn hasher() -> Argon2<'static> {
    // OWASP baseline: m = 19456 KiB, t = 2, p = 1.
    let params = Params::new(19_456, 2, 1, None).expect("valid argon2 params");
    Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
}

fn hash_password(password: &str) -> Result<String, ApiError> {
    let salt = SaltString::generate(&mut OsRng);
    hasher()
        .hash_password(password.as_bytes(), &salt)
        .map(|hash| hash.to_string())
        .map_err(|e| {
            tracing::error!(error = %e, "argon2 hash failed");
            ApiError::Internal
        })
}

fn password_matches(password: &str, phc: &str) -> Result<bool, ApiError> {
    let parsed = PasswordHash::new(phc).map_err(|e| {
        tracing::error!(error = %e, "stored password hash is not PHC");
        ApiError::Internal
    })?;
    Ok(hasher()
        .verify_password(password.as_bytes(), &parsed)
        .is_ok())
}

fn valid_password(password: &str) -> bool {
    password.chars().count() >= PASSWORD_MIN_CHARS && password.len() <= PASSWORD_MAX_BYTES
}

/// Syntactically valid address: one `@`, non-empty local/domain, no whitespace or control
/// characters, an ASCII local part, and a dotted domain whose labels are non-empty and do not
/// start/end with `-`. Domain labels may contain non-ASCII Unicode letters so existing IDN
/// addresses (e.g. `user@пример.рф`) can still reset their password; the local part stays ASCII.
/// This rejects `a@b`, `@@`, `nope` before they reach `users` or rate-limit keys. Possession of
/// the mailbox is still proven separately by the verification code.
fn valid_email(email: &str) -> bool {
    if email.is_empty() || email.len() > 254 {
        return false;
    }
    if email.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return false;
    }
    let Some((local, domain)) = email.split_once('@') else {
        return false;
    };
    if local.is_empty() || local.len() > 64 || domain.is_empty() || domain.contains('@') {
        return false;
    }
    if !local
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'%' | b'+' | b'-'))
    {
        return false;
    }
    if local.starts_with('.') || local.ends_with('.') || local.contains("..") {
        return false;
    }
    if !domain.contains('.') {
        return false;
    }
    domain.split('.').all(|label| {
        !label.is_empty()
            && label.len() <= 63
            && !label.starts_with('-')
            && !label.ends_with('-')
            && label
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || c == '-' || (!c.is_ascii() && c.is_alphabetic()))
    })
}

fn normalize_email(email: &str) -> String {
    email.trim().to_lowercase()
}

/// The mail carries `<email>:<code>`; the user types only the six digits.
fn parse_code_token(token: &str) -> Result<(&str, &str), ApiError> {
    let (email, code) = token.rsplit_once(':').ok_or(ApiError::TokenInvalid)?;
    if email.is_empty() || code.len() != 6 || !code.chars().all(|c| c.is_ascii_digit()) {
        return Err(ApiError::TokenInvalid);
    }
    Ok((email, code))
}

/// shortcut: stdout mailer; swap for a provider before any non-dev deployment.
fn dev_mail(email: &str, kind: &str, code: &str) {
    println!("[gw-mail] {kind} code for {email}: {code}");
}

/// `DELETE /account` — RODO hard delete. Cascades shifts, tokens and settings; keeps an audit row
/// with the user id only (no email), so a backup restore cannot resurrect the account.
pub async fn delete_account(
    State(state): State<AppState>,
    headers: HeaderMap,
) -> Result<StatusCode, ApiError> {
    let bearer = headers
        .get(header::AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.strip_prefix("Bearer "))
        .ok_or(ApiError::TokenInvalid)?;
    let user_id = match tokens::access_subject(&state.cfg.jwt_secret, bearer) {
        Ok(id) => id,
        Err(tokens::AccessError::Expired) => return Err(ApiError::TokenExpired),
        Err(tokens::AccessError::Invalid) => return Err(ApiError::TokenInvalid),
    };
    let mut tx = state.pool.begin().await?;
    // Lock and require a live user: a replay (or concurrent replay) of DELETE /account must get
    // the same 401 as /me and must not append another erasure row.
    let live: Option<(Uuid,)> = sqlx::query_as(
        "select id from users where id = $1 and deleted_at is null for update",
    )
    .bind(user_id)
    .fetch_optional(&mut *tx)
    .await?;
    if live.is_none() {
        return Err(ApiError::TokenInvalid);
    }
    sqlx::query("insert into erasure_log (user_id) values ($1)")
        .bind(user_id)
        .execute(&mut *tx)
        .await?;
    sqlx::query("delete from users where id = $1")
        .bind(user_id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

#[cfg(test)]
mod tests {
    use super::valid_email;

    #[test]
    fn valid_email_accepts_normal_addresses() {
        for email in [
            "anna@example.com",
            "user+tag@sub.example.co.uk",
            "first.last_1@example-domain.pl",
            "a%b@example.org",
        ] {
            assert!(valid_email(email), "expected valid: {email}");
        }
    }

    #[test]
    fn valid_email_rejects_malformed_addresses() {
        for email in [
            "",
            "a@b",
            "@@",
            "nope",
            "a b@example.com",
            "a@example.com ",
            "@example.com",
            "user@",
            "user@@example.com",
            "a@b..pl",
            "a@.example.com",
            "a@example.com.",
            "a@-example.com",
            "a@example-.com",
            "a@exa mple.com",
            ".user@example.com",
            "user.@example.com",
            "us..er@example.com",
        ] {
            assert!(!valid_email(email), "expected invalid: {email:?}");
        }
    }

    #[test]
    fn valid_email_accepts_idn_domain_labels() {
        for email in [
            "user@пример.рф",
            "anna@münchen.de",
            "jan@żółć.pl",
            "a@sub.пример.рф",
        ] {
            assert!(valid_email(email), "expected valid IDN: {email}");
        }
        // The local part stays ASCII; emoji and punctuation are not letters.
        for email in [
            "иван@example.com",
            "a@exa😀mple.com",
            "a@пример..рф",
            "a@-пример.рф",
            "a@пример-.рф",
        ] {
            assert!(!valid_email(email), "expected invalid: {email:?}");
        }
    }

    #[test]
    fn valid_email_length_bounds() {
        let local64 = "a".repeat(64);
        let domain = format!("{}.com", "b".repeat(63));
        assert!(valid_email(&format!("{local64}@{domain}")));
        assert!(!valid_email(&format!("{}@{domain}", "a".repeat(65))));
        assert!(!valid_email(&format!("a@{}", "b".repeat(64))));
    }
}
