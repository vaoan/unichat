//! `texts.text` answered by the Rust core from the bundles, in the language the Java core uses: asked of it each time
//! with the window's own headers, and the call itself never reaching it; whatever it can't answer exactly goes on.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use common::{Says, core, core_with, exchange, saying_java_core};
use std::sync::Arc;

/// A Java core whose language is `language`: it answers `texts.language` itself and echoes anything else.
fn speaking(language: &'static str) -> Says {
    Arc::new(move |_, body: &str| {
        body.contains(r#""method":"language""#).then(|| (200, format!(r#"{{"ok":true,"value":"{language}"}}"#)))
    })
}

/// A window's call of `body`: the answer's head and body.
fn call(port: u16, body: &str) -> (String, String) {
    let request = format!(
        "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:{port}\r\nAuthorization: Bearer t\r\nX-Unichat-Window: w1\r\n\
         X-Unichat-Contract: {}\r\ncontent-length: {}\r\n\r\n{body}",
        unichat_contract::VERSION,
        body.len()
    );
    exchange(port, &request)
}

#[test]
fn a_text_comes_from_the_bundle_of_the_java_cores_language() {
    let (java, seen, _) = saying_java_core(speaking("es"));
    let core = core(java);
    let (head, body) = call(core.port, r#"{"role":"texts","method":"text","args":["language.name"]}"#);
    assert!(head.starts_with("HTTP/1.1 200"), "{head}");
    assert!(head.to_ascii_lowercase().contains("content-type: application/json; charset=utf-8"), "{head}");
    assert_eq!(body, r#"{"ok":true,"value":"Español"}"#);
    let seen = seen.lock().unwrap();
    assert!(seen.iter().all(|s| !s.contains(r#""method":"text""#)), "the call never reached the Java core: {seen:?}");
    assert!(seen.iter().any(|s| s.contains(r#""method":"language""#)), "its language was asked: {seen:?}");
}

#[test]
fn a_key_no_bundle_has_is_itself_escaped_as_jackson_does() {
    let (java, _, _) = saying_java_core(speaking("en"));
    let core = core(java);
    let (_, body) = call(core.port, r#"{"role":"texts","method":"text","args":["no \"such\"\u0001key"]}"#);
    assert_eq!(body, r#"{"ok":true,"value":"no \"such\"\u0001key"}"#);
}

#[test]
fn the_language_is_asked_with_the_windows_own_headers() {
    let headers: common::Seen = Arc::default();
    let kept = Arc::clone(&headers);
    let says: Says = Arc::new(move |head: &[String], body: &str| {
        kept.lock().unwrap().push(head.join("\n").to_ascii_lowercase());
        speaking("es")(head, body)
    });
    let (java, _, _) = saying_java_core(says);
    let core = core(java);
    call(core.port, r#"{"role":"texts","method":"text","args":["a"]}"#);
    let asked = headers.lock().unwrap().iter().find(|h| h.starts_with("post /rpc")).cloned().unwrap();
    for header in ["authorization: bearer t", "x-unichat-window: w1", &format!("host: 127.0.0.1:{java}")] {
        assert!(asked.contains(header), "{header} in {asked}");
    }
}

#[test]
fn when_the_java_core_refuses_the_ask_the_call_goes_to_it_as_it_came() {
    let refusing: Says =
        Arc::new(|_, body: &str| body.contains(r#""method":"language""#).then(|| (401, String::new())));
    let (java, seen, _) = saying_java_core(refusing);
    let core = core(java);
    let sent = r#"{"role":"texts","method":"text","args":["language.name"]}"#;
    let (_, body) = call(core.port, sent);
    assert!(body.ends_with(sent), "the Java core's own answer to it: {body}");
    assert!(seen.lock().unwrap().iter().any(|s| s.ends_with(sent)));
}

#[test]
fn a_call_without_the_values_the_contract_takes_goes_to_the_java_core() {
    let (java, seen, _) = saying_java_core(speaking("es"));
    let core = core(java);
    for sent in [
        r#"{"role":"texts","method":"text","args":[]}"#,
        r#"{"role":"texts","method":"text","args":[7]}"#,
        r#"{"role":"texts","method":"text","args":[null]}"#,
        r#"{"role":"texts","method":"text","args":["a","b"]}"#,
    ] {
        let (_, body) = call(core.port, sent);
        assert!(body.ends_with(sent), "{sent}: {body}");
    }
    assert!(seen.lock().unwrap().iter().all(|s| !s.contains(r#""method":"language""#)), "nothing asked for them");
}

#[test]
fn an_ask_answered_with_no_language_sends_the_call_on() {
    for said in [r#"{"ok":false,"error":{"type":"x","message":"y"}}"#, r#"{"ok":true,"value":7}"#, "not json"] {
        let says: Says =
            Arc::new(move |_, body: &str| body.contains(r#""method":"language""#).then(|| (200, said.into())));
        let (java, seen, _) = saying_java_core(says);
        let core = core(java);
        let sent = r#"{"role":"texts","method":"text","args":["language.name"]}"#;
        let (_, body) = call(core.port, sent);
        assert!(body.ends_with(sent), "{said}: {body}");
        assert!(seen.lock().unwrap().iter().any(|s| s.ends_with(sent)));
    }
}

#[test]
fn a_call_to_any_path_under_rpc_is_a_call_as_the_java_cores_contexts_go() {
    let (java, seen, _) = saying_java_core(speaking("es"));
    let core = core(java);
    let body = r#"{"role":"texts","method":"text","args":["language.name"]}"#;
    let request = format!(
        "POST /rpc/x?y=1 HTTP/1.1\r\nHost: 127.0.0.1:{}\r\nAuthorization: Bearer t\r\ncontent-length: {}\r\n\r\n{body}",
        core.port,
        body.len()
    );
    let (_, answer) = exchange(core.port, &request);
    assert_eq!(answer, r#"{"ok":true,"value":"Español"}"#);
    assert!(seen.lock().unwrap().iter().all(|s| !s.contains(r#""method":"text""#)));
}

#[test]
fn the_tally_says_what_was_ported_answered_forwarded_and_asked() {
    let (java, _, _) = saying_java_core(speaking("es"));
    let file = std::env::temp_dir().join(format!("unichat-tally-{}.txt", std::process::id()));
    let mut core = core_with(java, &["--tally", file.to_str().unwrap()]);
    call(core.port, r#"{"role":"texts","method":"text","args":["language.name"]}"#);
    call(core.port, r#"{"role":"texts","method":"text","args":[]}"#);
    call(core.port, r#"{"role":"chat","method":"chats","args":[]}"#);
    call(core.port, r#"{"role":"a\nforwarded texts.text 1","method":"x"}"#);
    drop(core.child.stdin.take());
    core.child.wait().unwrap();
    let tally = std::fs::read_to_string(&file).unwrap();
    std::fs::remove_file(&file).unwrap();
    for line in [
        "ported texts.text\n",
        "answered texts.text 1\n",
        "deferred texts.text 1\n",
        "forwarded chat.chats 1\n",
        "forwarded ? 1\n",
        "asked texts.language 1\n",
    ] {
        assert!(tally.contains(line), "{line:?} in {tally}");
    }
    assert!(!tally.contains("forwarded texts.text"), "{tally}");
}
