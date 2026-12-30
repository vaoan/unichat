//! What the window does when the core fails, refuses it, signs out or goes, against a fake core of the test's own
//! (a real one can't be made to do these for one window alone): headless, on Slint's testing backend.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use common::{Shown, connect, window};
use serde_json::{Value, json};
use slint::ComponentHandle;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Arc, Mutex, mpsc};
use unichat_slint::link::Link;

/// How the fake core answers a call (`role.method`): the status and the JSON.
type Answers = fn(&str) -> (u16, Value);

/// What the fake core does with `/events`: refuse it, end it before it flows, or flow and then end when told.
#[derive(Clone, Copy)]
enum Events {
    Refused,
    EndedAtOnce,
    Flowing,
}

/// A fake core on the loopback address, and a way to say things on the events it serves.
struct Fake {
    link: Link,
    say: Arc<Mutex<Option<mpsc::Sender<Option<String>>>>>,
}

impl Fake {
    fn new(answers: Answers, events: Events) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let say: Arc<Mutex<Option<mpsc::Sender<Option<String>>>>> = Arc::default();
        let said = say.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming().map_while(Result::ok) {
                let said = said.clone();
                std::thread::spawn(move || answer(stream, answers, events, &said));
            }
        });
        Self { link: Link { address: format!("http://127.0.0.1:{port}/"), token: "t".into() }, say }
    }

    /// Says `data` on the events (`None` ends them).
    fn say(&self, data: Option<&str>) {
        let tx = self.say.lock().unwrap().clone().expect("the events are open");
        tx.send(data.map(str::to_string)).unwrap();
    }
}

fn answer(mut stream: TcpStream, answers: Answers, events: Events, say: &Mutex<Option<mpsc::Sender<Option<String>>>>) {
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
    if first.starts_with("GET /events") {
        let head = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n";
        match events {
            Events::Refused => {
                drop(stream.write_all(b"HTTP/1.1 426 X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"))
            }
            Events::EndedAtOnce => drop(stream.write_all(head.as_bytes())),
            Events::Flowing => {
                let (tx, rx) = mpsc::channel::<Option<String>>();
                *say.lock().unwrap() = Some(tx);
                stream.write_all(format!("{head}: ready\n\n").as_bytes()).unwrap();
                while let Ok(Some(data)) = rx.recv() {
                    stream.write_all(format!("data: {data}\n\n").as_bytes()).unwrap();
                }
            }
        }
        return;
    }
    let call: Value = serde_json::from_slice(&body).unwrap();
    let name = format!("{}.{}", call["role"].as_str().unwrap(), call["method"].as_str().unwrap());
    let (status, json) = answers(&name);
    let json = json.to_string();
    let reply = format!("HTTP/1.1 {status} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{json}", json.len());
    let _ = stream.write_all(reply.as_bytes());
}

fn ok(value: Value) -> (u16, Value) {
    (200, json!({"ok": true, "value": value}))
}

fn failed(message: &str) -> (u16, Value) {
    (200, json!({"ok": false, "error": {"type": "java.lang.IllegalStateException", "message": message}}))
}

/// A core signed in whose list and choices fail with its words.
fn failing(name: &str) -> (u16, Value) {
    match name {
        "texts.text" => ok(json!("words")),
        "welcome.signedIn" => ok(json!(true)),
        "chatList.rail" | "chatList.view" => failed("the list isn't ready"),
        "chatList.choose" => failed("not offered now"),
        _ => ok(Value::Null),
    }
}

/// A core signed out, which signs in when told.
fn signed_out(name: &str) -> (u16, Value) {
    match name {
        "texts.text" => ok(json!("words")),
        "welcome.signedIn" => ok(json!(false)),
        "chatList.rail" => ok(json!({"places": [inbox()], "networks": [], "below": [], "addAccount": inbox(),
                                     "settings": inbox()})),
        "chatList.view" => ok(json!({"title": "Inbox", "offersNewChat": false, "filters": [], "accounts": [],
                                     "favorites": [], "header": null, "rows": [], "empty": "Nothing",
                                     "offersRecover": false})),
        _ => ok(Value::Null),
    }
}

fn inbox() -> Value {
    json!({"id": "rail:inbox", "label": "Inbox", "active": true, "unread": 0, "badge": "", "a11y": "Inbox",
           "mark": "NONE", "ring": -1})
}

fn shown(fake: &Fake) -> Shown {
    connect(window(640.0), &fake.link, "slint-test-fake").unwrap()
}

#[test]
fn the_events_ending_is_said_in_the_window() {
    let fake = Fake::new(failing, Events::Flowing);
    let w = shown(&fake);
    assert!(!w.app.get_lost());
    fake.say(None);
    w.until("the window to say the connection was lost", |s| s.app.get_lost());
    assert_eq!(w.app.global::<unichat_slint::ui::Texts>().get_lost(), "words", "in the core's words");
}

#[test]
fn a_list_that_fails_is_said_in_the_cores_words_and_a_choice_too() {
    let fake = Fake::new(failing, Events::Flowing);
    let w = shown(&fake);
    w.until("the list's failure said", |s| s.app.get_problem() == "the list isn't ready");
    w.app.invoke_choose("view:UNREAD".into());
    w.until("the choice's failure said", |s| s.app.get_problem() == "not offered now");
}

#[test]
fn signed_out_it_says_so_and_signed_in_it_draws_the_list() {
    let fake = Fake::new(signed_out, Events::Flowing);
    let w = shown(&fake);
    assert!(w.app.get_signed_out(), "the core waits for a sign-in");
    assert!(common::says(&w.app, "words"), "in the core's words");
    assert!(common::labels(&w.app).is_empty(), "nothing of a session");
    fake.say(Some(r#"{"callback":"signedIn","method":"run","args":[]}"#));
    w.until("the list drawn once signed in", |s| !s.app.get_signed_out() && s.app.get_list_title() == "Inbox");
    fake.say(Some(r#"{"callback":"signedOut","method":"run","args":[]}"#));
    w.until("signed out again", |s| s.app.get_signed_out() && s.app.get_list_title().is_empty());
}

#[test]
fn the_list_is_drawn_again_when_the_core_says_it_changed() {
    let fake = Fake::new(signed_out, Events::Flowing);
    let w = shown(&fake);
    fake.say(Some(r#"{"callback":"signedIn","method":"run","args":[]}"#));
    w.until("the list drawn", |s| s.app.get_list_title() == "Inbox");
    w.app.set_list_title("".into());
    fake.say(Some(r#"{"callback":"list","method":"run","args":[]}"#));
    w.until("the list drawn again", |s| s.app.get_list_title() == "Inbox");
}

#[test]
fn a_core_that_refuses_the_windows_contract_is_not_drawn() {
    let fake =
        Fake::new(|_| (426, json!({"ok": false, "error": {"type": "contract", "message": "major"}})), Events::Flowing);
    let e = connect(window(640.0), &fake.link, "slint-test-fake").err().expect("refused");
    assert!(e.to_string().contains("426"), "{e}");
}

#[test]
fn a_role_that_fails_at_the_start_says_its_words() {
    let fake = Fake::new(|_| failed("signed out"), Events::Flowing);
    let e = connect(window(640.0), &fake.link, "slint-test-fake").err().expect("refused");
    assert_eq!(e.words(), Some("signed out"));
}

#[test]
fn events_refused_or_ended_before_they_flow_are_no_window() {
    for events in [Events::Refused, Events::EndedAtOnce] {
        let fake = Fake::new(failing, events);
        let e = connect(window(640.0), &fake.link, "slint-test-fake").err().expect("no events");
        assert!(e.to_string().starts_with("events: "), "{e}");
    }
}
