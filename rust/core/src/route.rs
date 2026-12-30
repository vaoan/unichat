//! Where each request goes: refused when it isn't ours (`guard`), answered here when it is a call to a ported method
//! (`ported`), forwarded to the Java core otherwise, body and all, as it came. A call is a `POST` to any path that
//! starts with `/rpc`, as the Java core's `HttpServer` takes its contexts by prefix.

use crate::forward::{Body, Upstream, forward, full, plain};
use crate::tally::{Kind, Tally};
use crate::{guard, ported, rpc};
use bytes::Bytes;
use http_body_util::BodyExt;
use hyper::body::Incoming;
use hyper::header::{CONTENT_LENGTH, CONTENT_TYPE, HeaderValue};
use hyper::{HeaderMap, Method, Request, Response, StatusCode};
use std::time::Duration;

/// The biggest call read here to see what it calls; a bigger one (a draft with a long text) goes on unread.
const READ_LIMIT: u64 = 64 * 1024;
/// How long a call read here may take to arrive once its head has: one that stops halfway holds nothing for good.
const BODY_PATIENCE: Duration = Duration::from_secs(10);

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
    let is_call = req.method() == Method::POST && req.uri().path().starts_with("/rpc");
    if !is_call || readable_length(req.headers()).is_none() {
        shared.tally.count(if is_call { Kind::Unread } else { Kind::Forwarded }, "?");
        return forward(req.map(BodyExt::boxed), &shared.up).await;
    }
    let (parts, body) = req.into_parts();
    let Some(read) = read_within(body, BODY_PATIENCE).await else {
        return plain(StatusCode::REQUEST_TIMEOUT); // it stopped coming, or its window went away mid-call
    };
    let call = rpc::read(&read);
    if let Some(call) = &call
        && let Some(method) = ported::Ported::of(call)
    {
        if let Some(answer) = ported::answered(method, call, &parts.headers, &shared.up, &shared.tally).await {
            shared.tally.count(Kind::Answered, method.name());
            return json(answer);
        }
        shared.tally.count(Kind::Deferred, method.name());
        return forward(Request::from_parts(parts, full(read)), &shared.up).await;
    }
    shared.tally.count(Kind::Forwarded, &counted(call.as_ref()));
    forward(Request::from_parts(parts, full(read)), &shared.up).await
}

/// All of `body` if it comes within `patience`; None when it doesn't, or breaks off.
async fn read_within<B: hyper::body::Body>(body: B, patience: Duration) -> Option<Bytes> {
    let collected = tokio::time::timeout(patience, body.collect()).await.ok()?;
    Some(collected.ok()?.to_bytes())
}

/// The name a call is counted by: its `role.method` when the contract has that method, else `?`. What a stranger
/// writes as a role never goes into the tally, nor makes it grow.
fn counted(call: Option<&rpc::Call>) -> String {
    match call {
        Some(c) if unichat_contract::overloads(&c.role, &c.method).next().is_some() => c.name(),
        _ => "?".to_owned(),
    }
}

/// A call's answer, with the Java core's content type.
fn json(answer: String) -> Response<Body> {
    let mut r = Response::new(full(Bytes::from(answer)));
    r.headers_mut().insert(CONTENT_TYPE, HeaderValue::from_static("application/json; charset=utf-8"));
    r
}

#[cfg(test)]
mod tests {
    use super::{counted, read_within, readable_length};
    use crate::rpc::read;
    use bytes::Bytes;
    use http_body_util::Full;
    use hyper::HeaderMap;
    use hyper::body::{Body, Frame, SizeHint};
    use hyper::header::{CONTENT_LENGTH, HeaderValue};
    use std::pin::Pin;
    use std::task::{Context, Poll};
    use std::time::Duration;

    /// A body that never comes: a window that sent its head and stopped.
    struct Stalled;

    impl Body for Stalled {
        type Data = Bytes;
        type Error = std::convert::Infallible;

        fn poll_frame(self: Pin<&mut Self>, _: &mut Context<'_>) -> Poll<Option<Result<Frame<Bytes>, Self::Error>>> {
            Poll::Pending
        }

        fn size_hint(&self) -> SizeHint {
            SizeHint::with_exact(10)
        }
    }

    #[tokio::test]
    async fn a_body_that_stops_coming_is_given_up_on() {
        assert_eq!(read_within(Stalled, Duration::ZERO).await, None);
        let whole = read_within(Full::new(Bytes::from_static(b"{}")), Duration::from_secs(3600)).await;
        assert_eq!(whole, Some(Bytes::from_static(b"{}")));
    }

    #[test]
    fn only_a_method_of_the_contract_is_counted_by_its_name() {
        let named = |body: &[u8]| counted(read(body).as_ref());
        assert_eq!(named(br#"{"role":"chat","method":"chats"}"#), "chat.chats");
        assert_eq!(named(br#"{"role":"made up","method":"x"}"#), "?");
        assert_eq!(named(br#"{"role":"a\nforwarded texts.text 1\nx","method":"text"}"#), "?", "no line of its own");
        assert_eq!(named(b"not a call"), "?");
    }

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
