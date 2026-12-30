//! What the window does when the core goes or refuses it, against a fake core of the test's own (a real one can't be
//! made to end its events for one window alone): headless, on Slint's testing backend.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

use slint::ComponentHandle;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Arc, mpsc};
use std::time::{Duration, Instant};
use unichat_slint::link::Link;
use unichat_slint::ui::AppWindow;
use unichat_slint::window::{self, Update};
use unichat_slint::wire::Wire;

/// A core that answers every call with `rpc` (status and body) and ends the events right after they flow.
fn fake_core(rpc: &'static str) -> Link {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        for stream in listener.incoming().map_while(Result::ok) {
            std::thread::spawn(move || answer(stream, rpc));
        }
    });
    Link { address: format!("http://127.0.0.1:{port}/"), token: "t".into() }
}

fn answer(mut stream: TcpStream, rpc: &str) {
    let mut reader = BufReader::new(stream.try_clone().unwrap());
    let mut first = String::new();
    reader.read_line(&mut first).unwrap();
    let mut length = 0;
    loop {
        let mut line = String::new();
        reader.read_line(&mut line).unwrap();
        if line.trim().is_empty() {
            break;
        }
        if let Some(v) = line.to_ascii_lowercase().strip_prefix("content-length:") {
            length = v.trim().parse().unwrap();
        }
    }
    let mut body = vec![0; length];
    reader.read_exact(&mut body).unwrap();
    let reply = if first.starts_with("GET /events") {
        "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n: ready\n\n".to_string()
    } else {
        let (status, json) = rpc.split_once(' ').unwrap();
        format!("HTTP/1.1 {status} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{json}", json.len())
    };
    let _ = stream.write_all(reply.as_bytes());
}

fn started(link: &Link) -> (AppWindow, mpsc::Receiver<Update>, Result<(), String>) {
    i_slint_backend_testing::init_no_event_loop();
    let app = AppWindow::new().unwrap();
    let (tx, rx) = mpsc::channel::<Update>();
    let wire = Wire::new(link, "slint-test-lost").unwrap();
    let started = window::start(&app, wire, Arc::new(move |u| drop(tx.send(u)))).map(drop);
    (app, rx, started)
}

#[test]
fn the_events_ending_is_said_in_the_window() {
    let (app, updates, started) = started(&fake_core(r#"200 {"ok":true,"value":"words"}"#));
    started.unwrap();
    let end = Instant::now() + Duration::from_secs(30);
    while !app.get_lost() {
        assert!(Instant::now() < end, "waited for the window to say the connection was lost");
        if let Ok(u) = updates.recv_timeout(Duration::from_millis(50)) {
            u(&app);
        }
    }
    assert_eq!(app.global::<unichat_slint::ui::Texts>().get_lost(), "words", "in the core's words");
}

#[test]
fn a_core_that_refuses_the_windows_contract_is_not_drawn() {
    let (_, _, started) = started(&fake_core(r#"426 {"ok":false,"error":{"type":"contract","message":"major"}}"#));
    let e = started.unwrap_err();
    assert!(e.contains("426"), "{e}");
}

#[test]
fn a_role_that_fails_says_its_words() {
    let (_, _, started) = started(&fake_core(
        r#"200 {"ok":false,"error":{"type":"java.lang.IllegalStateException","message":"signed out"}}"#,
    ));
    let e = started.unwrap_err();
    assert!(e.contains("texts.text") && e.contains("signed out"), "{e}");
}
