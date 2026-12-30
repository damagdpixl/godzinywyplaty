use axum::{
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use serde_json::json;

/// Stable error codes from `docs/auth-contract.md` (+ `invalid_timestamp` from
/// `docs/sync-contract.md`). The message is human text and may change.
#[derive(Debug)]
pub enum ApiError {
    InvalidCredentials,
    EmailTaken,
    WeakPassword,
    InvalidEmail,
    /// Malformed JSON/query input rejected by an extractor; `message` comes from the rejection.
    BadRequest(String),
    TokenExpired,
    TokenInvalid,
    RateLimited,
    NotVerified,
    InvalidTimestamp,
    TooManyShifts,
    TooManyAdditions,
    Internal,
}

impl ApiError {
    pub fn status(&self) -> StatusCode {
        match self {
            Self::InvalidCredentials | Self::TokenExpired | Self::TokenInvalid => {
                StatusCode::UNAUTHORIZED
            }
            Self::EmailTaken => StatusCode::CONFLICT,
            Self::RateLimited => StatusCode::TOO_MANY_REQUESTS,
            Self::NotVerified => StatusCode::FORBIDDEN,
            Self::WeakPassword
            | Self::InvalidEmail
            | Self::BadRequest(_)
            | Self::InvalidTimestamp
            | Self::TooManyShifts
            | Self::TooManyAdditions => StatusCode::BAD_REQUEST,
            Self::Internal => StatusCode::INTERNAL_SERVER_ERROR,
        }
    }

    pub fn code(&self) -> &'static str {
        match self {
            Self::InvalidCredentials => "invalid_credentials",
            Self::EmailTaken => "email_taken",
            Self::WeakPassword => "weak_password",
            Self::InvalidEmail => "invalid_email",
            Self::BadRequest(_) => "bad_request",
            Self::TokenExpired => "token_expired",
            Self::TokenInvalid => "token_invalid",
            Self::RateLimited => "rate_limited",
            Self::NotVerified => "not_verified",
            Self::InvalidTimestamp => "invalid_timestamp",
            Self::TooManyShifts => "too_many_shifts",
            Self::TooManyAdditions => "too_many_additions",
            Self::Internal => "server_error",
        }
    }

    fn message(&self) -> String {
        match self {
            Self::InvalidCredentials => "invalid email or password".to_string(),
            Self::EmailTaken => "email already taken".to_string(),
            Self::WeakPassword => "password must be at least 10 characters".to_string(),
            Self::InvalidEmail => "invalid email address".to_string(),
            Self::BadRequest(detail) => detail.clone(),
            Self::TokenExpired => "token expired".to_string(),
            Self::TokenInvalid => "invalid token".to_string(),
            Self::RateLimited => "too many requests".to_string(),
            Self::NotVerified => "email not verified".to_string(),
            Self::InvalidTimestamp => "timestamp out of range".to_string(),
            Self::TooManyShifts => "at most 500 shifts per request".to_string(),
            Self::TooManyAdditions => "at most 500 additions per request".to_string(),
            Self::Internal => "internal server error".to_string(),
        }
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let status = self.status();
        if status.is_server_error() {
            tracing::error!(?self, "request failed");
        }
        (status, Json(json!({ "error": self.code(), "message": self.message() }))).into_response()
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(e: sqlx::Error) -> Self {
        tracing::error!(error = %e, "database error");
        Self::Internal
    }
}

impl From<jsonwebtoken::errors::Error> for ApiError {
    fn from(e: jsonwebtoken::errors::Error) -> Self {
        match e.kind() {
            jsonwebtoken::errors::ErrorKind::ExpiredSignature => Self::TokenExpired,
            _ => Self::TokenInvalid,
        }
    }
}
