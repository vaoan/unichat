//! Where each request goes: refused when it isn't ours (`guard`), answered here when it is a call to a ported method
//! (`ported`), forwarded to the Java core otherwise, body and all, as it came.

use crate::forward::{Body, Upstream, forward, full, plain};
use crate::tally::{Kind, Tally};
use crate::{guard, ported, rpc};
use bytes::Bytes;
use http_body_util::BodyExt;
use hyper::body::Incoming;
use hyper::header::{CONTENT_LENGTH, CONTENT_TYPE, HeaderValue};
use hyper::{HeaderMap, Method, Request, Response, StatusCode};

/// The biggest call read here to see what it calls; a bigger one (a draft with a long text) goes on unread.
const READ_LIMIT: u64 = 64 * 1024;

/// What every connection shares: the Java core, this core's port, and the tally.
#[derive(Debug)]
pub struct Shared {
    pub up: Upstream,
    pub port: u16,
    pub tally: Tally,
}

/// The length a request says it has, when it says one that is read here.
fn readable_length(headers: &HeaderMap) -> Option<u64> {
    let n: u64 = headers.get(CONTENT_LENGTH)?.to_str().ok()?.trim().parse().ok()?;
    (n <= READ_LIMIT).then_some(n)
}

/// `req`'s answer.
pub async fn route(req: Request<Incoming>, shared: &Shared) -> Response<Body> {
    if !guard::ours(req.headers(), shared.port) {
        return plain(StatusCode::FORBIDDEN);
    }
    let is_call = req.method() == Method::POST && req.uri().path() == "/rpc";
    if !is_call || readable_length(req.headers()).is_none() {
        shared.tally.count(Kind::Forwarded, "?");
        return forward(req.map(BodyExt::boxed), &shared.up).await;
    }
    let (parts, body) = req.into_parts();
    let Ok(read) = body.collect().await.map(http_body_util::Collected::to_bytes) else {
        return plain(StatusCode::BAD_REQUEST); // the window went away mid-call
    };
    let call = rpc::read(&read);
    if let Some(call) = &call
        && let Some(answer) = ported::answered(call, &parts.headers, &shared.up, &shared.tally).await
    {
        shared.tally.count(Kind::Answered, &call.name());
        return json(answer);
    }
    shared.tally.count(Kind::Forwarded, &call.map_or_else(|| "?".to_owned(), |c| c.name()));
    forward(Request::from_parts(parts, full(read)), &shared.up).await
}

/// A call's answer, with the Java core's content type.
fn json(answer: String) -> Response<Body> {
    let mut r = Response::new(full(Bytes::from(answer)));
    r.headers_mut().insert(CONTENT_TYPE, HeaderValue::from_static("application/json; charset=utf-8"));
    r
}

#[cfg(test)]
mod tests {
    use super::readable_length;
    use hyper::HeaderMap;
    use hyper::header::{CONTENT_LENGTH, HeaderValue};

    #[test]
    fn only_a_call_that_says_a_small_length_is_read() {
        let with = |v: &str| {
            let mut h = HeaderMap::new();
            h.insert(CONTENT_LENGTH, HeaderValue::from_str(v).unwrap());
            h
        };
        assert_eq!(readable_length(&with("42")), Some(42));
        assert_eq!(readable_length(&with("65536")), Some(65536));
        assert_eq!(readable_length(&with("65537")), None);
        assert_eq!(readable_length(&with("x")), None);
        assert_eq!(readable_length(&HeaderMap::new()), None, "no length: the Java core says 413, unread");
    }
}
