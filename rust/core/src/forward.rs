//! What the Rust core doesn't answer itself yet goes to the Java core, request for request: same method, path, query,
//! headers and body, and its answer comes back as it streams (the events never end while the window reads them).
//! Only what names the hop changes: `Host` and `Origin` say the Java core's own address, as its guard requires, and
//! the hop-by-hop headers are left to each side's HTTP. Connections to the Java core are kept and reused: one per call
//! ran the computer out of ports.

use bytes::Bytes;
use http_body_util::combinators::BoxBody;
use http_body_util::{BodyExt, Full};
use hyper::body::Incoming;
use hyper::header::{HOST, HeaderName, HeaderValue, ORIGIN};
use hyper::{HeaderMap, Request, Response, StatusCode, Uri};
use hyper_util::client::legacy::Client;
use hyper_util::client::legacy::connect::HttpConnector;
use hyper_util::rt::TokioExecutor;
use std::time::Duration;

pub type Body = BoxBody<Bytes, hyper::Error>;

/// The Java core this one forwards to, on the loopback address only, and the connections kept open to it.
#[derive(Clone, Debug)]
pub struct Upstream {
    authority: String,
    client: Client<HttpConnector, Incoming>,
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

/// An answer of the core's own, with no body worth reading.
pub fn plain(status: StatusCode) -> Response<Body> {
    let mut r = Response::new(Full::new(Bytes::new()).map_err(|never| match never {}).boxed());
    *r.status_mut() = status;
    r
}

/// Sends `req` on to `up` and gives back its answer, streaming; 502 when the Java core can't be reached.
pub async fn forward(req: Request<Incoming>, up: &Upstream) -> Response<Body> {
    let (mut parts, body) = req.into_parts();
    drop_hop_by_hop(&mut parts.headers);
    let Ok(host) = HeaderValue::from_str(up.authority()) else { return plain(StatusCode::BAD_GATEWAY) };
    parts.headers.insert(HOST, host);
    if parts.headers.contains_key(ORIGIN) {
        let Ok(origin) = HeaderValue::from_str(&format!("http://{}", up.authority())) else {
            return plain(StatusCode::BAD_GATEWAY);
        };
        parts.headers.insert(ORIGIN, origin);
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
