//! The core as a program: started with `--forward-to` a stand-in Java core, spoken to over raw HTTP like a window.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use common::{core, counted_java_core, exchange, java_core, send};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpStream;
use std::process::Command;
use std::thread;
use std::time::Duration;

#[test]
fn a_call_goes_to_the_java_core_as_sent_and_its_answer_comes_back() {
    let (java, seen) = java_core();
    let core = core(java);
    let body = r#"{"role":"chat","method":"chats","args":[]}"#;
    let request = format!(
        "POST /rpc?x=1 HTTP/1.1\r\nHost: 127.0.0.1:{p}\r\nOrigin: http://127.0.0.1:{p}\r\nAuthorization: Bearer t\r\n\
         content-length: {}\r\n\r\n{body}",
        body.len(),
        p = core.port
    );
    let got = send(core.port, &request, body);
    assert!(got.starts_with("HTTP/1.1 200"), "{got}");
    assert!(got.to_ascii_lowercase().contains("x-unichat: yes"), "the Java core's headers come back: {got}");
    let told = seen.lock().unwrap()[0].clone();
    assert_eq!(
        told,
        format!("POST /rpc?x=1 HTTP/1.1 | host: 127.0.0.1:{java} | origin: http://127.0.0.1:{java} | {body}")
    );
}

#[test]
fn events_stream_through_while_the_java_core_holds_them_open() {
    let (java, _) = java_core();
    let core = core(java);
    let got = send(
        core.port,
        &format!("GET /events?token=t HTTP/1.1\r\nHost: localhost:{}\r\n\r\n", core.port),
        "{\"event\":\"roles\"}",
    );
    assert!(got.contains("text/event-stream"), "{got}");
}

#[test]
fn another_sites_request_is_refused_and_never_reaches_the_java_core() {
    let (java, seen) = java_core();
    let core = core(java);
    for head in [
        "Host: evil.example\r\n".to_string(),
        format!("Host: 127.0.0.1:{}\r\nOrigin: https://evil.example\r\n", core.port),
    ] {
        let got = send(core.port, &format!("POST /session HTTP/1.1\r\n{head}content-length: 0\r\n\r\n"), "\r\n\r\n");
        assert!(got.starts_with("HTTP/1.1 403"), "{got}");
    }
    assert!(seen.lock().unwrap().is_empty());
}

#[test]
fn the_core_ends_when_its_input_does() {
    let (java, _) = java_core();
    let mut core = core(java);
    drop(core.child.stdin.take());
    for _ in 0..100 {
        if core.child.try_wait().unwrap().is_some() {
            return;
        }
        thread::sleep(Duration::from_millis(50));
    }
    panic!("the core outlived its input");
}

#[test]
fn without_a_java_core_it_says_how_to_start_it() {
    let out = Command::new(env!("CARGO_BIN_EXE_unichat-core")).output().unwrap();
    assert_eq!(out.status.code(), Some(2));
    assert!(String::from_utf8_lossy(&out.stderr).contains("--forward-to"));
}

#[test]
fn calls_one_after_another_reuse_the_connection_to_the_java_core() {
    // A connection per call ran the Mac out of ports in the over-the-wire suite ("Can't assign requested address").
    let (java, _, opened) = counted_java_core();
    let core = core(java);
    let mut window = TcpStream::connect(("127.0.0.1", core.port)).unwrap();
    window.set_read_timeout(Some(Duration::from_secs(10))).unwrap();
    let mut reader = BufReader::new(window.try_clone().unwrap());
    for i in 0..50 {
        let body = format!("{{\"n\":{i}}}");
        write!(
            window,
            "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:{}\r\ncontent-length: {}\r\n\r\n{body}",
            core.port,
            body.len()
        )
        .unwrap();
        let mut length = 0usize;
        loop {
            let mut line = String::new();
            reader.read_line(&mut line).unwrap();
            if line == "\r\n" {
                break;
            }
            if let Some(v) = line.to_ascii_lowercase().strip_prefix("content-length: ") {
                length = v.trim().parse().unwrap();
            }
        }
        let mut answer = vec![0; length];
        reader.read_exact(&mut answer).unwrap();
        assert!(String::from_utf8_lossy(&answer).ends_with(&body));
    }
    let n = opened.load(std::sync::atomic::Ordering::SeqCst);
    assert!(n <= 2, "50 calls opened {n} connections to the Java core");
}

#[test]
fn a_call_too_big_to_read_goes_on_unread_with_all_its_body() {
    let (java, seen) = java_core();
    let core = core(java);
    let body = format!(r#"{{"role":"texts","method":"text","args":["{}"]}}"#, "x".repeat(70 * 1024));
    let request =
        format!("POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:{}\r\ncontent-length: {}\r\n\r\n{body}", core.port, body.len());
    let (head, answer) = exchange(core.port, &request);
    assert!(head.starts_with("HTTP/1.1 200"), "{head}");
    assert!(answer.ends_with(&body), "the Java core got it whole");
    assert!(seen.lock().unwrap()[0].ends_with(&body));
}

#[test]
fn a_chunked_call_goes_on_unread_with_all_its_body() {
    let (java, seen) = java_core();
    let core = core(java);
    let (one, two) = (r#"{"role":"texts","#, r#""method":"text","args":["a"]}"#);
    let request = format!(
        "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:{}\r\ntransfer-encoding: chunked\r\n\r\n{:x}\r\n{one}\r\n{:x}\r\n{two}\r\n0\r\n\r\n",
        core.port,
        one.len(),
        two.len()
    );
    let (_, answer) = exchange(core.port, &request);
    assert!(answer.ends_with(&format!("{one}{two}")), "{answer}");
    assert!(seen.lock().unwrap()[0].ends_with(&format!("{one}{two}")));
}

#[test]
fn a_call_whose_body_breaks_off_is_answered_408_and_never_reaches_the_java_core() {
    let (java, seen) = java_core();
    let core = core(java);
    let mut window = TcpStream::connect(("127.0.0.1", core.port)).unwrap();
    window.set_read_timeout(Some(Duration::from_secs(10))).unwrap();
    write!(window, "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:{}\r\ncontent-length: 100\r\n\r\n{{\"role\"", core.port)
        .unwrap();
    window.shutdown(std::net::Shutdown::Write).unwrap();
    let mut got = String::new();
    BufReader::new(window).read_line(&mut got).unwrap();
    assert!(got.starts_with("HTTP/1.1 408"), "{got}");
    assert!(seen.lock().unwrap().is_empty());
}
