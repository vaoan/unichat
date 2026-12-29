//! The core as a program: started with `--forward-to` a stand-in Java core, spoken to over raw HTTP like a window.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

/// What the stand-in Java core saw: each request's head and body.
type Seen = Arc<Mutex<Vec<String>>>;
/// How many connections the stand-in Java core was opened.
type Opened = Arc<std::sync::atomic::AtomicUsize>;

/// A stand-in Java core: answers `/events` with one event and then holds the stream open; anything else with what it
/// was sent (its request line, Host, Origin and body) as the body.
fn java_core() -> (u16, Seen) {
    let (port, seen, _) = counted_java_core();
    (port, seen)
}

fn counted_java_core() -> (u16, Seen, Opened) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let seen: Seen = Arc::default();
    let opened: Opened = Arc::default();
    let (log, count) = (Arc::clone(&seen), Arc::clone(&opened));
    thread::spawn(move || {
        for stream in listener.incoming() {
            count.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
            let log = Arc::clone(&log);
            thread::spawn(move || {
                let stream = stream.unwrap();
                let mut reader = BufReader::new(stream.try_clone().unwrap());
                // As the Java core's HTTP does: one request after another on a connection, until it closes.
                while answer(&stream, &mut reader, &log) {}
            });
        }
    });
    (port, seen, opened)
}

/// Answers one request read from `reader`; false once the connection has nothing more.
fn answer(mut stream: &TcpStream, reader: &mut BufReader<TcpStream>, seen: &Seen) -> bool {
    let mut head = Vec::new();
    let mut length = 0usize;
    loop {
        let mut line = String::new();
        if reader.read_line(&mut line).unwrap_or(0) == 0 {
            return false;
        }
        let line = line.trim_end().to_string();
        if line.is_empty() {
            break;
        }
        if let Some(v) = line.to_ascii_lowercase().strip_prefix("content-length: ") {
            length = v.parse().unwrap();
        }
        head.push(line);
    }
    let mut body = vec![0; length];
    reader.read_exact(&mut body).unwrap();
    let wanted =
        |name: &str| head.iter().find(|l| l.to_ascii_lowercase().starts_with(name)).cloned().unwrap_or_default();
    let told =
        format!("{} | {} | {} | {}", head[0], wanted("host:"), wanted("origin:"), String::from_utf8(body).unwrap());
    seen.lock().unwrap().push(told.clone());
    if head[0].starts_with("GET /events") {
        let event = "data: {\"event\":\"roles\"}\n\n";
        write!(stream, "HTTP/1.1 200 OK\r\ncontent-type: text/event-stream\r\ntransfer-encoding: chunked\r\n\r\n")
            .unwrap();
        write!(stream, "{:x}\r\n{event}\r\n", event.len()).unwrap();
        stream.flush().unwrap();
        thread::sleep(Duration::from_secs(30)); // a stream a window reads for as long as it's open
        return false;
    }
    write!(stream, "HTTP/1.1 200 OK\r\ncontent-length: {}\r\nx-unichat: yes\r\n\r\n{told}", told.len()).unwrap();
    true
}

/// The core started on `java`'s port; killed when dropped.
struct Core {
    child: Child,
    port: u16,
}

impl Drop for Core {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

fn core(java: u16) -> Core {
    let mut child = Command::new(env!("CARGO_BIN_EXE_unichat-core"))
        .args(["--forward-to", &format!("http://127.0.0.1:{java}/")])
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .spawn()
        .unwrap();
    let mut first = String::new();
    BufReader::new(child.stdout.take().unwrap()).read_line(&mut first).unwrap();
    let port = first.trim().strip_prefix("listening http://127.0.0.1:").unwrap().strip_suffix('/').unwrap();
    Core { port: port.parse().unwrap(), child }
}

/// Sends `request` (its head; `\r\n` line ends) to the core and reads what comes back until `until` is in it.
fn send(port: u16, request: &str, until: &str) -> String {
    let mut s = TcpStream::connect(("127.0.0.1", port)).unwrap();
    s.set_read_timeout(Some(Duration::from_secs(10))).unwrap();
    s.write_all(request.as_bytes()).unwrap();
    let mut got = Vec::new();
    let mut buf = [0u8; 4096];
    while !String::from_utf8_lossy(&got).contains(until) {
        let n = s.read(&mut buf).unwrap();
        assert!(n > 0, "the answer ended before {until:?}: {}", String::from_utf8_lossy(&got));
        got.extend_from_slice(&buf[..n]);
    }
    String::from_utf8_lossy(&got).into_owned()
}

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
