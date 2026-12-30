//! What the Rust core doesn't answer itself yet goes to the Java core, request for request: same method, path, query,
//! headers and body, and its answer comes back as it streams (the events never end while the window reads them).
//! Only what names the hop changes: `Host` and `Origin` say the Java core's own address, as its guard requires, and
//! the hop-by-hop headers are left to each side's HTTP. Connections to the Java core are kept and reused: one per call
//! ran the computer out of ports. A ported method that needs what the Java core keeps asks it ([`ask`]) with the
//! window's own headers, so the Java core's checks (token, contract, window) are the same for it.

use bytes::Bytes;
use http_body_util::combinators::BoxBody;
use http_body_util::{BodyExt, Full, Limited};
use hyper::header::{CONTENT_LENGTH, HOST, HeaderName, HeaderValue, ORIGIN};
use hyper::{HeaderMap, Method, Request, Response, StatusCode, Uri};
use hyper_util::client::legacy::Client;
use hyper_util::client::legacy::connect::HttpConnector;
use hyper_util::rt::TokioExecutor;
use std::time::Duration;

pub type Body = BoxBody<Bytes, hyper::Error>;

/// The Java core this one forwards to, on the loopback address only, and the connections kept open to it.
#[derive(Clone, Debug)]
pub struct Upstream {
    authority: String,
    client: Client<HttpConnector, Body>,
}

impl Upstream {
    /// `http://127.0.0.1:<port>/`, as the Java core's `WireServer.address()` says it; anything else is refused.
    pub fn parse(address: &str) -> Option<Self> {
        let port = address.strip_prefix("http://127.0.0.1:")?.strip_suffix('/')?;
        let port: u16 = port.parse().ok().filter(|p| *p != 0)?;
        let client = Client::builder(TokioExecutor::new()).pool_idle_timeout(Duration::from_secs(30)).build_http();
        Some(Self { authority: format!("127.0.0.1:{port}"), client })
    }

    pub fn authority(&self) -> &str {
        &self.authority
    }
}

/// Headers about one hop of a connection, never passed on (RFC 9110 §7.6.1): each side's HTTP sets its own.
const HOP_BY_HOP: [&str; 8] =
    ["connection", "keep-alive", "proxy-connection", "te", "trailer", "transfer-encoding", "upgrade", "http2-settings"];

fn drop_hop_by_hop(headers: &mut HeaderMap) {
    for name in HOP_BY_HOP {
        headers.remove(HeaderName::from_static(name));
    }
}

/// `bytes` as a body.
pub fn full(bytes: Bytes) -> Body {
    Full::new(bytes).map_err(|never| match never {}).boxed()
}

/// An answer of the core's own, with no body worth reading.
pub fn plain(status: StatusCode) -> Response<Body> {
    let mut r = Response::new(full(Bytes::new()));
    *r.status_mut() = status;
    r
}

/// `headers` as the Java core must get them: no hop-by-hop ones, and its own address as `Host` (and as `Origin`
/// when one was sent). False when its address can't be a header (never, for a parsed upstream).
fn to_java(headers: &mut HeaderMap, up: &Upstream) -> bool {
    drop_hop_by_hop(headers);
    let Ok(host) = HeaderValue::from_str(up.authority()) else { return false };
    headers.insert(HOST, host);
    if headers.contains_key(ORIGIN) {
        let Ok(origin) = HeaderValue::from_str(&format!("http://{}", up.authority())) else { return false };
        headers.insert(ORIGIN, origin);
    }
    true
}

/// The most an answer the Rust core asks for may be: a value a ported method needs, never a list of chats.
const ASKED_LIMIT: usize = 64 * 1024;

/// What `role.method()` gives in the Java core, asked with the window's `headers` as a window's own call: the value
/// of an `{"ok": true}` answer, or None for any other (refused, failed, not reached), which the caller then forwards
/// as it came, for the Java core to say exactly what it says to it.
pub async fn ask(headers: &HeaderMap, role: &str, method: &str, up: &Upstream) -> Option<serde_json::Value> {
    let (role, method) = (crate::rpc::json_string(role), crate::rpc::json_string(method));
    let body = format!("{{\"role\":{role},\"method\":{method},\"args\":[]}}");
    let mut req = Request::new(full(Bytes::from(body.clone())));
    *req.method_mut() = Method::POST;
    *req.uri_mut() = format!("http://{}/rpc", up.authority()).parse().ok()?;
    *req.headers_mut() = headers.clone();
    req.headers_mut().remove(CONTENT_LENGTH);
    req.headers_mut().insert(CONTENT_LENGTH, HeaderValue::from(body.len()));
    if !to_java(req.headers_mut(), up) {
        return None;
    }
    let answer = up.client.request(req).await.ok()?;
    if answer.status() != StatusCode::OK {
        return None;
    }
    let read = Limited::new(answer.into_body(), ASKED_LIMIT).collect().await.ok()?.to_bytes();
    let mut answer: serde_json::Value = serde_json::from_slice(&read).ok()?;
    if answer.get("ok") != Some(&serde_json::Value::Bool(true)) {
        return None;
    }
    answer.get_mut("value").map(serde_json::Value::take)
}

/// Sends `req` on to `up` and gives back its answer, streaming; 502 when the Java core can't be reached.
pub async fn forward(req: Request<Body>, up: &Upstream) -> Response<Body> {
    let (mut parts, body) = req.into_parts();
    if !to_java(&mut parts.headers, up) {
        return plain(StatusCode::BAD_GATEWAY);
    }
    let path = parts.uri.path_and_query().map_or("/", |p| p.as_str());
    let Ok(uri) = format!("http://{}{path}", up.authority()).parse::<Uri>() else {
        return plain(StatusCode::BAD_REQUEST);
    };
    parts.uri = uri;
    match up.client.request(Request::from_parts(parts, body)).await {
        Ok(answer) => {
            let (mut parts, body) = answer.into_parts();
            drop_hop_by_hop(&mut parts.headers);
            Response::from_parts(parts, body.boxed())
        }
        Err(_) => plain(StatusCode::BAD_GATEWAY),
    }
}

#[cfg(test)]
mod tests {
    use super::Upstream;

    #[test]
    fn only_a_loopback_address_with_a_port_is_an_upstream() {
        assert_eq!(Upstream::parse("http://127.0.0.1:8123/").unwrap().authority(), "127.0.0.1:8123");
        for bad in [
            "http://127.0.0.1:0/",
            "http://127.0.0.1:8123",
            "http://evil.example:8123/",
            "https://127.0.0.1:1/",
            "http://127.0.0.1:99999/",
            "http://127.0.0.1:x/",
            "",
        ] {
            assert!(Upstream::parse(bad).is_none(), "{bad} is no upstream");
        }
    }
}
