//! The window's one way to the core (`docs/PROTOCOL.md`): calls on `/rpc` and the events on `/events`. Every request
//! says which contract the window was built for, which window it is and that it takes files as handles. Only the
//! loopback address the link names is spoken to: no proxy, no redirect.

use crate::link::Link;
use serde_json::{Value, json};
use std::io::{BufRead, BufReader};

/// The contract this window was built for (`major.minor`, from `contract.json` at build time).
pub const CONTRACT: &str = env!("UNICHAT_CONTRACT");

/// A connection to the core, as the window `window`.
#[derive(Clone)]
pub struct Wire {
    agent: ureq::Agent,
    base: String,
    token: String,
    window: String,
}

/// What the core said on `/events` (its `roles` news is left out: signing in and out are `welcome`'s callbacks).
#[derive(Debug, PartialEq)]
pub enum Heard {
    /// A callback of this window's, by its id: the method called and its arguments.
    Callback { id: String, method: String, args: Vec<Value> },
    /// The events ended: the core went, or dropped this window.
    Ended,
}

/// Why a call or the events failed.
#[derive(Debug, PartialEq)]
pub enum Failure {
    /// The role failed: the exception's type and the core's words for it, which the person reads.
    Role { kind: String, message: String },
    /// The core couldn't be reached, refused the request, or answered something else.
    Wire(String),
}

impl Failure {
    /// The core's words for the person, when it gave any.
    #[must_use]
    pub fn words(&self) -> Option<&str> {
        match self {
            Self::Role { message, .. } if !message.is_empty() => Some(message),
            _ => None,
        }
    }
}

impl std::fmt::Display for Failure {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Role { kind, message } => write!(f, "{kind}: {message}"),
            Self::Wire(why) => f.write_str(why),
        }
    }
}

/// A parameter the core calls back, by an id the window chose.
#[must_use]
pub fn callback(id: &str) -> Value {
    json!({ "callback": id })
}

impl Wire {
    /// The core at `link`, spoken to as the window `window`.
    ///
    /// # Errors
    /// `window` isn't a window's id (`[A-Za-z0-9_-]{1,64}`, the protocol's).
    pub fn new(link: &Link, window: &str) -> Result<Self, Failure> {
        let fits = (1..=64).contains(&window.len())
            && window.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-');
        if !fits {
            return Err(Failure::Wire(format!("{window:?} is not a window's id: [A-Za-z0-9_-], 1 to 64")));
        }
        let config = ureq::Agent::config_builder().proxy(None).max_redirects(0).http_status_as_error(false).build();
        let base = if link.address.ends_with('/') { link.address.clone() } else { format!("{}/", link.address) };
        Ok(Self { agent: config.into(), base, token: link.token.clone(), window: window.to_string() })
    }

    /// Calls `method` of `role` with `args`, and gives its value.
    ///
    /// # Errors
    /// The core couldn't be reached, refused the call, or the role failed (its words).
    pub fn call(&self, role: &str, method: &str, args: Vec<Value>) -> Result<Value, Failure> {
        let wire = |e: &dyn std::fmt::Display| Failure::Wire(format!("{role}.{method}: {e}"));
        let body = json!({ "role": role, "method": method, "args": args }).to_string();
        let mut answer = self
            .agent
            .post(format!("{}rpc", self.base))
            .header("Authorization", format!("Bearer {}", self.token))
            .header("X-Unichat-Contract", CONTRACT)
            .header("X-Unichat-Window", &self.window)
            .header("X-Unichat-Files", "handles")
            .content_type("application/json")
            .send(body)
            .map_err(|e| wire(&e))?;
        let status = answer.status();
        // A chat list is megabytes for a big account: no limit of the client's own (10 MB) on an answer.
        let text = answer.body_mut().with_config().limit(u64::MAX).read_to_string().map_err(|e| wire(&e))?;
        if !status.is_success() {
            return Err(wire(&format!("the core answered {status}: {text}")));
        }
        let answer: Value = serde_json::from_str(&text).map_err(|e| wire(&e))?;
        value_of(answer)
    }

    /// Opens the events and gives once they flow (the core's `: ready`); every one heard after goes to `heard`, on a
    /// thread of its own, in order, and last [`Heard::Ended`].
    ///
    /// # Errors
    /// The core refused the events or ended before they flowed.
    pub fn events(&self, heard: impl FnMut(Heard) + Send + 'static) -> Result<(), Failure> {
        let wire = |e: &dyn std::fmt::Display| Failure::Wire(format!("events: {e}"));
        let address = format!("{}events?window={}&contract={}", self.base, self.window, CONTRACT);
        let answer = self
            .agent
            .get(address)
            .header("Authorization", format!("Bearer {}", self.token))
            .header("X-Unichat-Contract", CONTRACT)
            .header("X-Unichat-Window", &self.window)
            .call()
            .map_err(|e| wire(&e))?;
        if !answer.status().is_success() {
            return Err(wire(&format!("the core answered {}", answer.status())));
        }
        let mut lines = BufReader::new(answer.into_body().into_with_config().limit(u64::MAX).reader()).lines();
        loop {
            match lines.next() {
                Some(Ok(line)) if line.starts_with(": ready") => break,
                Some(Ok(_)) => {}
                Some(Err(e)) => return Err(wire(&e)),
                None => return Err(wire(&"the core ended them before they flowed")),
            }
        }
        std::thread::Builder::new()
            .name("unichat-events".into())
            .spawn(move || {
                let mut heard = heard;
                for line in lines.map_while(Result::ok) {
                    if let Some(h) = parse_event(&line) {
                        heard(h);
                    }
                }
                heard(Heard::Ended);
            })
            .map_err(|e| wire(&e))?;
        Ok(())
    }
}

/// The value of an answer `{"ok": true, "value"}`, or the role's failure.
fn value_of(answer: Value) -> Result<Value, Failure> {
    if answer.get("ok").and_then(Value::as_bool) == Some(true) {
        return Ok(answer.get("value").cloned().unwrap_or(Value::Null));
    }
    let error = answer.get("error");
    let text = |name: &str| error.and_then(|e| e.get(name)).and_then(Value::as_str).unwrap_or("").to_string();
    Err(Failure::Role { kind: text("type"), message: text("message") })
}

/// One line of the events: a callback's `data: {…}` is news, anything else (`: ping`, blank, roles) none.
fn parse_event(line: &str) -> Option<Heard> {
    let event: Value = serde_json::from_str(line.strip_prefix("data: ")?).ok()?;
    let id = event.get("callback")?.as_str()?.to_string();
    let method = event.get("method").and_then(Value::as_str).unwrap_or("").to_string();
    let args = event.get("args").and_then(Value::as_array).cloned().unwrap_or_default();
    Some(Heard::Callback { id, method, args })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_answer_gives_its_value_or_the_roles_words() {
        assert_eq!(value_of(json!({"ok": true, "value": [1]})), Ok(json!([1])));
        assert_eq!(value_of(json!({"ok": true})), Ok(Value::Null));
        let failed =
            value_of(json!({"ok": false, "error": {"type": "java.lang.IllegalStateException", "message": "no"}}));
        assert_eq!(failed, Err(Failure::Role { kind: "java.lang.IllegalStateException".into(), message: "no".into() }));
        assert_eq!(failed.unwrap_err().words(), Some("no"), "the core's words, for the person");
        assert_eq!(Failure::Wire("refused".into()).words(), None);
        assert_eq!(Failure::Role { kind: "x".into(), message: String::new() }.words(), None);
    }

    #[test]
    fn events_are_callbacks_and_role_changes_and_pings_are_nothing() {
        assert_eq!(
            parse_event(r#"data: {"callback":"list","method":"run","args":[]}"#),
            Some(Heard::Callback { id: "list".into(), method: "run".into(), args: vec![] })
        );
        assert_eq!(parse_event(r#"data: {"event":"roles"}"#), None, "welcome's callbacks tell signing in and out");
        assert_eq!(parse_event(": ping"), None);
        assert_eq!(parse_event(""), None);
        assert_eq!(parse_event("data: not json"), None);
    }

    #[test]
    fn the_contract_is_the_cores_major_and_minor() {
        let parts: Vec<&str> = CONTRACT.split('.').collect();
        assert_eq!(parts.len(), 2, "{CONTRACT}");
        assert!(parts.iter().all(|p| p.parse::<u32>().is_ok()), "{CONTRACT}");
    }

    #[test]
    fn a_window_id_is_the_protocols() {
        let link = Link { address: "http://127.0.0.1:9/".into(), token: "t".into() };
        assert!(Wire::new(&link, "slint-1_a").is_ok());
        for wrong in ["", "a b", "a&b=c", &"x".repeat(65)] {
            assert!(Wire::new(&link, wrong).is_err(), "{wrong:?}");
        }
    }

    #[test]
    fn a_callback_is_passed_by_its_id() {
        assert_eq!(callback("list"), json!({"callback": "list"}));
    }
}
