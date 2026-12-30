//! What the core's tests share: a stand-in Java core, the core started in front of it, and a window's raw HTTP.

// Test helpers: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used, dead_code)]

use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

/// What the stand-in Java core saw: each request's head and body.
pub type Seen = Arc<Mutex<Vec<String>>>;
/// How many connections the stand-in Java core was opened.
pub type Opened = Arc<std::sync::atomic::AtomicUsize>;

/// What a stand-in Java core says to a call of its own choosing, given its head's lines and its body: a status and a
/// body; None for the usual echo.
pub type Says = Arc<dyn Fn(&[String], &str) -> Option<(u16, String)> + Send + Sync>;

/// A stand-in Java core: answers `/events` with one event and then holds the stream open; anything else with what it
/// was sent (its request line, Host, Origin and body) as the body.
pub fn java_core() -> (u16, Seen) {
    let (port, seen, _) = counted_java_core();
    (port, seen)
}

pub fn counted_java_core() -> (u16, Seen, Opened) {
    saying_java_core(Arc::new(|_: &[String], _: &str| None))
}

/// A stand-in Java core that answers as `says` says, or as [`java_core`] does when it says nothing.
pub fn saying_java_core(says: Says) -> (u16, Seen, Opened) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let seen: Seen = Arc::default();
    let opened: Opened = Arc::default();
    let (log, count) = (Arc::clone(&seen), Arc::clone(&opened));
    thread::spawn(move || {
        for stream in listener.incoming() {
            count.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
            let (log, says) = (Arc::clone(&log), Arc::clone(&says));
            thread::spawn(move || {
                let stream = stream.unwrap();
                let mut reader = BufReader::new(stream.try_clone().unwrap());
                // As the Java core's HTTP does: one request after another on a connection, until it closes.
                while answer(&stream, &mut reader, &log, &says) {}
            });
        }
    });
    (port, seen, opened)
}

/// Answers one request read from `reader`; false once the connection has nothing more.
fn answer(mut stream: &TcpStream, reader: &mut BufReader<TcpStream>, seen: &Seen, says: &Says) -> bool {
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
    let chunked = head.iter().any(|l| l.eq_ignore_ascii_case("transfer-encoding: chunked"));
    let body = if chunked { read_chunks(reader) } else { read_exactly(reader, length) };
    let wanted =
        |name: &str| head.iter().find(|l| l.to_ascii_lowercase().starts_with(name)).cloned().unwrap_or_default();
    let told = format!("{} | {} | {} | {body}", head[0], wanted("host:"), wanted("origin:"));
    seen.lock().unwrap().push(told.clone());
    if let Some((status, said)) = says(&head, &body) {
        write!(stream, "HTTP/1.1 {status} X\r\ncontent-length: {}\r\n\r\n{said}", said.len()).unwrap();
        return true;
    }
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

fn read_exactly(reader: &mut BufReader<TcpStream>, length: usize) -> String {
    let mut body = vec![0; length];
    reader.read_exact(&mut body).unwrap();
    String::from_utf8(body).unwrap()
}

/// A chunked body, as HTTP/1.1 sends one: each chunk's length in hex on a line, the chunk, until a chunk of 0.
fn read_chunks(reader: &mut BufReader<TcpStream>) -> String {
    let mut body = String::new();
    loop {
        let mut size = String::new();
        reader.read_line(&mut size).unwrap();
        let size = usize::from_str_radix(size.trim(), 16).unwrap();
        let chunk = read_exactly(reader, size);
        let mut end = String::new();
        reader.read_line(&mut end).unwrap();
        if size == 0 {
            return body;
        }
        body.push_str(&chunk);
    }
}

/// The core started on `java`'s port; killed when dropped.
pub struct Core {
    pub child: Child,
    pub port: u16,
}

impl Drop for Core {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

pub fn core(java: u16) -> Core {
    core_with(java, &[])
}

/// The core started on `java`'s port with `more` arguments too.
pub fn core_with(java: u16, more: &[&str]) -> Core {
    let mut child = Command::new(env!("CARGO_BIN_EXE_unichat-core"))
        .args(["--forward-to", &format!("http://127.0.0.1:{java}/")])
        .args(more)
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
pub fn send(port: u16, request: &str, until: &str) -> String {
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

/// Sends `request` on a connection of its own and reads one whole answer back: its head, and its body by its length.
pub fn exchange(port: u16, request: &str) -> (String, String) {
    let mut s = TcpStream::connect(("127.0.0.1", port)).unwrap();
    s.set_read_timeout(Some(Duration::from_secs(10))).unwrap();
    s.write_all(request.as_bytes()).unwrap();
    let mut reader = BufReader::new(s);
    let (mut head, mut length) = (String::new(), 0usize);
    loop {
        let mut line = String::new();
        assert!(reader.read_line(&mut line).unwrap() > 0, "the answer ended in its head: {head}");
        if line == "\r\n" {
            break;
        }
        if let Some(v) = line.to_ascii_lowercase().strip_prefix("content-length: ") {
            length = v.trim().parse().unwrap();
        }
        head.push_str(&line);
    }
    let mut body = vec![0; length];
    reader.read_exact(&mut body).unwrap();
    (head, String::from_utf8(body).unwrap())
}
