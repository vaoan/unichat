//! Every word the window shows of its own is the core's (`texts.text(key)`), in the person's language.

use crate::wire::{Failure, Wire};
use serde_json::{Value, json};

/// The keys this window asks for, each with where it shows.
pub const KEYS: [&str; 9] = [
    "window.title",      // the window's title
    "web.views",         // the rail, to a screen reader
    "web.chats",         // the chat list, to a screen reader
    "chatList.filters",  // the filters, to a screen reader
    "chatList.accounts", // the accounts, to a screen reader
    "chatList.newChat",  // the new chat button
    "recover.button",    // recovering from the cloud, on an empty list
    "web.lost",          // the events ended
    "login.welcome",     // signed out: the core waits for a sign-in
];

/// The texts, in the order of [`KEYS`].
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Texts {
    pub title: String,
    pub rail: String,
    pub chats: String,
    pub filters: String,
    pub accounts: String,
    pub new_chat: String,
    pub recover: String,
    pub lost: String,
    pub welcome: String,
}

/// Asks the core for each of [`KEYS`].
///
/// # Errors
/// The core couldn't be asked.
pub fn fetch(wire: &Wire) -> Result<Texts, Failure> {
    let mut got = Vec::with_capacity(KEYS.len());
    for key in KEYS {
        let value = wire.call("texts", "text", vec![json!(key)])?;
        got.push(text_of(&value));
    }
    Ok(from(got))
}

fn from(values: Vec<String>) -> Texts {
    let mut v = values.into_iter();
    let mut next = || v.next().unwrap_or_default();
    Texts {
        title: next(),
        rail: next(),
        chats: next(),
        filters: next(),
        accounts: next(),
        new_chat: next(),
        recover: next(),
        lost: next(),
        welcome: next(),
    }
}

/// A text's value from an answer: a string, or "" for anything else.
#[must_use]
pub fn text_of(value: &Value) -> String {
    value.as_str().unwrap_or_default().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn each_key_fills_its_place_in_order() {
        let t = from(KEYS.iter().map(|k| (*k).to_string()).collect());
        assert_eq!(t.title, "window.title");
        assert_eq!(t.rail, "web.views");
        assert_eq!(t.lost, "web.lost");
        assert_eq!(t.welcome, "login.welcome");
    }
}
