//! Token primitives: access JWT, opaque refresh tokens, e-mail codes.
//!
//! Only hashes are ever stored. The dev mailer prints the code; nothing here logs a secret.

use argon2::password_hash::rand_core::{OsRng, RngCore};
use chrono::{Duration, Utc};
use jsonwebtoken::{decode, encode, Algorithm, DecodingKey, EncodingKey, Header, Validation};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;

pub const CODE_TTL_MINUTES: i64 = 15;
pub const CODE_MAX_ATTEMPTS: i32 = 5;
/// A rotated token replayed inside this window is a client retry, not theft.
pub const REFRESH_GRACE_SECS: i64 = 60;

#[derive(Debug, Serialize, Deserialize)]
pub struct Claims {
    pub sub: Uuid,
    pub exp: i64,
}

pub enum AccessError {
    Expired,
    Invalid,
}

pub fn access_token(
    secret: &str,
    user: Uuid,
    ttl_secs: i64,
) -> Result<String, jsonwebtoken::errors::Error> {
    let claims = Claims {
        sub: user,
        exp: (Utc::now() + Duration::seconds(ttl_secs)).timestamp(),
    };
    encode(
        &Header::new(Algorithm::HS256),
        &claims,
        &EncodingKey::from_secret(secret.as_bytes()),
    )
}

pub fn access_subject(secret: &str, token: &str) -> Result<Uuid, AccessError> {
    decode::<Claims>(
        token,
        &DecodingKey::from_secret(secret.as_bytes()),
        &Validation::new(Algorithm::HS256),
    )
    .map(|data| data.claims.sub)
    .map_err(|e| match e.kind() {
        jsonwebtoken::errors::ErrorKind::ExpiredSignature => AccessError::Expired,
        _ => AccessError::Invalid,
    })
}

/// 32 random bytes, hex-encoded. Hex instead of base64 only to skip a dependency.
pub fn new_refresh() -> String {
    let mut raw = [0u8; 32];
    OsRng.fill_bytes(&mut raw);
    hex(&raw)
}

pub fn refresh_hash(token: &str) -> Option<Vec<u8>> {
    unhex(token).map(|raw| sha256(&raw).to_vec())
}

/// 6 digits, drawn from 4 random bytes. The tiny modulo bias is irrelevant at 10^6.
pub fn new_code() -> String {
    let mut raw = [0u8; 4];
    OsRng.fill_bytes(&mut raw);
    format!("{:06}", u32::from_be_bytes(raw) % 1_000_000)
}

/// sha256("<user id>:<code>") — the user id acts as the salt.
pub fn code_hash(user: Uuid, code: &str) -> Vec<u8> {
    let mut hasher = Sha256::new();
    hasher.update(user.as_bytes());
    hasher.update(b":");
    hasher.update(code.as_bytes());
    hasher.finalize().to_vec()
}

fn sha256(bytes: &[u8]) -> [u8; 32] {
    Sha256::digest(bytes).into()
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

fn unhex(s: &str) -> Option<Vec<u8>> {
    let bytes = s.as_bytes();
    if bytes.len() != 64 {
        return None;
    }
    let nibble = |c: u8| -> Option<u8> {
        match c {
            b'0'..=b'9' => Some(c - b'0'),
            b'a'..=b'f' => Some(c - b'a' + 10),
            b'A'..=b'F' => Some(c - b'A' + 10),
            _ => None,
        }
    };
    let mut out = Vec::with_capacity(32);
    for i in (0..64).step_by(2) {
        out.push(nibble(bytes[i])? << 4 | nibble(bytes[i + 1])?);
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn refresh_roundtrip_and_rejects_garbage() {
        let token = new_refresh();
        assert_eq!(token.len(), 64);
        assert!(refresh_hash(&token).is_some());
        assert!(refresh_hash("not-a-token").is_none());
        assert_ne!(refresh_hash(&token), refresh_hash(&new_refresh()));
    }

    #[test]
    fn access_token_roundtrip() {
        let user = Uuid::new_v4();
        let jwt = access_token("test-secret", user, 900).unwrap();
        assert!(matches!(access_subject("test-secret", &jwt), Ok(id) if id == user));
        assert!(matches!(
            access_subject("other-secret", &jwt),
            Err(AccessError::Invalid)
        ));
    }

    #[test]
    fn code_is_six_digits_and_salted() {
        let code = new_code();
        assert_eq!(code.len(), 6);
        assert!(code.chars().all(|c| c.is_ascii_digit()));
        assert_ne!(
            code_hash(Uuid::nil(), &code),
            code_hash(Uuid::new_v4(), &code)
        );
    }
}
