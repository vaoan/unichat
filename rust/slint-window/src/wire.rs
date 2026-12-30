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

/// What the core said on `/events`.
#[derive(Debug, PartialEq)]
pub enum Heard {
    /// A callback of this window's, by its id: the method called and its arguments.
    Callback { id: String, method: String, args: Vec<Value> },
    /// The core served or withdrew roles (signing in or out): callbacks of the roles gone went with them.
    Roles,
    /// The events ended: the core went, or dropped this window.
    Ended,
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
    pub fn new(link: &Link, window: &str) -> Result<Self, String> {
        let fits = (1..=64).contains(&window.len())
            && window.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-');
        if !fits {
            return Err(format!("{window:?} is not a window's id: [A-Za-z0-9_-], 1 to 64"));
        }
        let config = ureq::Agent::config_builder().proxy(None).max_redirects(0).http_status_as_error(false).build();
        let base = if link.address.ends_with('/') { link.address.clone() } else { format!("{}/", link.address) };
        Ok(Self { agent: config.into(), base, token: link.token.clone(), window: window.to_string() })
    }

    /// The window's id, as the core keeps its place.
    #[must_use]
    pub fn window(&self) -> &str {
        &self.window
    }

    /// Calls `method` of `role` with `args`, and gives its value.
    ///
    /// # Errors
    /// The core couldn't be reached, refused the call, or the role failed (its words).
    pub fn call(&self, role: &str, method: &str, args: Vec<Value>) -> Result<Value, String> {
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
            .map_err(|e| format!("{role}.{method}: {e}"))?;
        let status = answer.status();
        // A chat list is megabytes for a big account: no limit of the client's own on an answer.
        let text = answer
            .body_mut()
            .with_config()
            .limit(u64::MAX)
            .read_to_string()
            .map_err(|e| format!("{role}.{method}: {e}"))?;
        if !status.is_success() {
            return Err(format!("{role}.{method}: the core answered {status}: {text}"));
        }
        let answer: Value = serde_json::from_str(&text).map_err(|e| format!("{role}.{method}: {e}"))?;
        value_of(answer).map_err(|e| format!("{role}.{method}: {e}"))
    }

    /// Opens the events and gives once they flow (the core's `: ready`); every one heard after goes to `heard`, on a
    /// thread of its own, in order, and last [`Heard::Ended`].
    ///
    /// # Errors
    /// The core refused the events or ended before they flowed.
    pub fn events(&self, heard: impl FnMut(Heard) + Send + 'static) -> Result<(), String> {
        let address = format!("{}events?window={}&contract={}", self.base, self.window, CONTRACT);
        let answer = self
            .agent
            .get(address)
            .header("Authorization", format!("Bearer {}", self.token))
            .header("X-Unichat-Contract", CONTRACT)
            .header("X-Unichat-Window", &self.window)
            .call()
            .map_err(|e| format!("events: {e}"))?;
        if !answer.status().is_success() {
            return Err(format!("events: the core answered {}", answer.status()));
        }
        let mut lines = BufReader::new(answer.into_body().into_with_config().limit(u64::MAX).reader()).lines();
        loop {
            match lines.next() {
                Some(Ok(line)) if line.starts_with(": ready") => break,
                Some(Ok(_)) => {}
                Some(Err(e)) => return Err(format!("events: {e}")),
                None => return Err("events: the core ended them before they flowed".to_string()),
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
            .map_err(|e| format!("events: {e}"))?;
        Ok(())
    }
}

/// The value of an answer `{"ok": true, "value"}`, or the role's failure's words.
fn value_of(answer: Value) -> Result<Value, String> {
    if answer.get("ok").and_then(Value::as_bool) == Some(true) {
        return Ok(answer.get("value").cloned().unwrap_or(Value::Null));
    }
    let error = answer.get("error");
    let kind = error.and_then(|e| e.get("type")).and_then(Value::as_str).unwrap_or("unknown");
    let message = error.and_then(|e| e.get("message")).and_then(Value::as_str).unwrap_or("");
    Err(format!("{kind}: {message}"))
}

/// One line of the events: `data: {…}` is news, anything else (`: ping`, blank) none.
fn parse_event(line: &str) -> Option<Heard> {
    let event: Value = serde_json::from_str(line.strip_prefix("data: ")?).ok()?;
    if event.get("event").and_then(Value::as_str) == Some("roles") {
        return Some(Heard::Roles);
    }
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
        assert_eq!(
            value_of(json!({"ok": false, "error": {"type": "java.lang.IllegalStateException", "message": "no"}})),
            Err("java.lang.IllegalStateException: no".to_string())
        );
    }

    #[test]
    fn events_are_callbacks_and_role_changes_and_pings_are_nothing() {
        assert_eq!(
            parse_event(r#"data: {"callback":"list","method":"run","args":[]}"#),
            Some(Heard::Callback { id: "list".into(), method: "run".into(), args: vec![] })
        );
        assert_eq!(parse_event(r#"data: {"event":"roles"}"#), Some(Heard::Roles));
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
