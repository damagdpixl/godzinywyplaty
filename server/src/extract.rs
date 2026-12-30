//! Extractors that keep the wire contract even when axum rejects a request.
//!
//! `ApiJson`/`ApiQuery` turn deserialization failures into the documented
//! `{"error": "bad_request", "message": ...}` JSON response instead of axum's plain-text rejection.
//! `PeerAddr` reads the TCP peer address installed by `into_make_service_with_connect_info`;
//! `client_ip` only trusts `X-Forwarded-For` when `GW_TRUST_PROXY=1`.

use std::convert::Infallible;
use std::net::{IpAddr, SocketAddr};

use axum::{
    async_trait,
    extract::{ConnectInfo, FromRequest, FromRequestParts, Query, Request},
    http::{request::Parts, HeaderMap},
    Json,
};
use serde::de::DeserializeOwned;

use crate::error::ApiError;

/// `Json<T>` extractor whose rejection is the contract's `400 bad_request` JSON error.
pub struct ApiJson<T>(pub T);

#[async_trait]
impl<S, T> FromRequest<S> for ApiJson<T>
where
    T: DeserializeOwned,
    S: Send + Sync,
{
    type Rejection = ApiError;

    async fn from_request(req: Request, state: &S) -> Result<Self, Self::Rejection> {
        match Json::<T>::from_request(req, state).await {
            Ok(Json(value)) => Ok(ApiJson(value)),
            Err(rejection) => Err(ApiError::BadRequest(rejection.body_text())),
        }
    }
}

/// `Query<T>` extractor whose rejection is the contract's `400 bad_request` JSON error.
pub struct ApiQuery<T>(pub T);

#[async_trait]
impl<S, T> FromRequestParts<S> for ApiQuery<T>
where
    T: DeserializeOwned,
    S: Send + Sync,
{
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &S) -> Result<Self, Self::Rejection> {
        match Query::<T>::from_request_parts(parts, state).await {
            Ok(Query(value)) => Ok(ApiQuery(value)),
            Err(rejection) => Err(ApiError::BadRequest(rejection.body_text())),
        }
    }
}

/// The TCP peer address when the server is served with `into_make_service_with_connect_info`.
/// `None` only for in-process routers (tests) or an embedder that skipped connect info; those
/// requests share the `local` bucket, which is safe because it cannot be chosen by the caller.
pub struct PeerAddr(pub Option<SocketAddr>);

#[async_trait]
impl<S> FromRequestParts<S> for PeerAddr
where
    S: Send + Sync,
{
    type Rejection = Infallible;

    async fn from_request_parts(parts: &mut Parts, _state: &S) -> Result<Self, Self::Rejection> {
        Ok(PeerAddr(
            parts
                .extensions
                .get::<ConnectInfo<SocketAddr>>()
                .map(|info| info.0),
        ))
    }
}

/// Per-IP rate-limit key source.
///
/// Without `trust_proxy` the key is the TCP peer address, so a caller cannot rotate
/// `X-Forwarded-For` to mint fresh buckets. With `trust_proxy` (`GW_TRUST_PROXY=1`) the rightmost
/// `X-Forwarded-For` hop is used — the one a reverse proxy appends — but only when it parses as an
/// IP address; anything else falls back to the peer.
pub fn client_ip(peer: Option<SocketAddr>, headers: &HeaderMap, trust_proxy: bool) -> String {
    if trust_proxy {
        let forwarded = headers
            .get("x-forwarded-for")
            .and_then(|value| value.to_str().ok())
            .and_then(|value| value.rsplit(',').next())
            .and_then(|value| value.trim().parse::<IpAddr>().ok());
        if let Some(ip) = forwarded {
            return ip.to_string();
        }
    }
    peer.map(|addr| addr.ip().to_string())
        .unwrap_or_else(|| "local".to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::{Ipv4Addr, Ipv6Addr};

    fn peer(ip: &str) -> Option<SocketAddr> {
        Some(SocketAddr::new(ip.parse::<IpAddr>().unwrap(), 4242))
    }

    fn forwarded(value: &str) -> HeaderMap {
        let mut headers = HeaderMap::new();
        headers.insert("x-forwarded-for", value.parse().unwrap());
        headers
    }

    #[test]
    fn untrusted_proxy_ignores_forwarded_for() {
        let headers = forwarded("198.51.100.1, 192.0.2.9");
        assert_eq!(client_ip(peer("203.0.113.7"), &headers, false), "203.0.113.7");
    }

    #[test]
    fn trusted_proxy_uses_rightmost_forwarded_hop() {
        let headers = forwarded("198.51.100.1, 192.0.2.9");
        assert_eq!(client_ip(peer("127.0.0.1"), &headers, true), "192.0.2.9");
    }

    #[test]
    fn trusted_proxy_ignores_unparseable_forwarded_for() {
        let headers = forwarded("not-an-ip");
        assert_eq!(client_ip(peer("127.0.0.1"), &headers, true), "127.0.0.1");
        let headers = forwarded("198.51.100.1, also-not-an-ip");
        assert_eq!(client_ip(peer("127.0.0.1"), &headers, true), "127.0.0.1");
    }

    #[test]
    fn trusted_proxy_without_header_uses_peer() {
        assert_eq!(
            client_ip(peer("203.0.113.7"), &HeaderMap::new(), true),
            "203.0.113.7"
        );
    }

    #[test]
    fn missing_peer_falls_back_to_local() {
        assert_eq!(client_ip(None, &HeaderMap::new(), false), "local");
        assert_eq!(
            client_ip(None, &forwarded("192.0.2.9"), true),
            "192.0.2.9"
        );
        assert_eq!(client_ip(None, &HeaderMap::new(), true), "local");
    }

    #[test]
    fn ipv6_addresses_are_canonicalised() {
        let addr = IpAddr::V6(Ipv6Addr::LOCALHOST);
        assert_eq!(client_ip(Some(SocketAddr::new(addr, 1)), &HeaderMap::new(), false), "::1");
        let headers = forwarded("0:0:0:0:0:0:0:1");
        assert_eq!(client_ip(peer("127.0.0.1"), &headers, true), "::1");
    }

    #[test]
    fn ipv4_peer_maps_to_plain_address() {
        let addr = IpAddr::V4(Ipv4Addr::new(192, 0, 2, 10));
        assert_eq!(client_ip(Some(SocketAddr::new(addr, 80)), &HeaderMap::new(), false), "192.0.2.10");
    }
}
