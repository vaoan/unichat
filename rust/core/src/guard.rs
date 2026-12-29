//! Who may speak to the core: only what is sent to its own address, and nothing a page of another site sends through
//! the browser. The same rule as the Java core's `WireServer.ours` (its Host and Origin).

use hyper::HeaderMap;
use hyper::header::{HOST, ORIGIN};

/// True when the request was sent to this core by its own address (`Host`) and, if a browser says where from
/// (`Origin`), from this core's own pages.
pub fn ours(headers: &HeaderMap, port: u16) -> bool {
    let own = [format!("127.0.0.1:{port}"), format!("localhost:{port}")];
    let host = headers.get(HOST).and_then(|v| v.to_str().ok());
    let host_ok = host.is_some_and(|h| own.iter().any(|o| o == h));
    let origin_ok = match headers.get(ORIGIN) {
        None => true,
        Some(v) => v.to_str().is_ok_and(|o| own.iter().any(|mine| o == format!("http://{mine}"))),
    };
    host_ok && origin_ok
}

#[cfg(test)]
mod tests {
    use super::ours;
    use hyper::HeaderMap;
    use hyper::header::{HOST, HeaderValue, ORIGIN};

    fn headers(host: Option<&str>, origin: Option<&str>) -> HeaderMap {
        let mut h = HeaderMap::new();
        if let Some(v) = host {
            h.insert(HOST, HeaderValue::from_str(v).unwrap());
        }
        if let Some(v) = origin {
            h.insert(ORIGIN, HeaderValue::from_str(v).unwrap());
        }
        h
    }

    #[test]
    fn its_own_address_by_either_name_is_ours() {
        assert!(ours(&headers(Some("127.0.0.1:4000"), None), 4000));
        assert!(ours(&headers(Some("localhost:4000"), Some("http://localhost:4000")), 4000));
    }

    #[test]
    fn another_host_or_none_is_refused() {
        assert!(!ours(&headers(Some("evil.example:4000"), None), 4000));
        assert!(!ours(&headers(Some("127.0.0.1:4001"), None), 4000));
        assert!(!ours(&headers(None, None), 4000));
    }

    #[test]
    fn a_page_of_another_site_is_refused_even_at_our_address() {
        assert!(!ours(&headers(Some("127.0.0.1:4000"), Some("https://evil.example")), 4000));
        assert!(!ours(&headers(Some("127.0.0.1:4000"), Some("http://127.0.0.1:4001")), 4000));
        assert!(!ours(&headers(Some("127.0.0.1:4000"), Some("null")), 4000));
    }
}
