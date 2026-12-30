//! What the core did with each call, by `role.method`: answered itself, forwarded to the Java core, or asked of it to
//! answer one itself. Written, with the methods it ports, to the file `--tally` names when the core ends, so a test can
//! say that a ported method never reached the Java core (`RustCore.close` in the over-the-wire suite).

use std::collections::BTreeMap;
use std::sync::Mutex;

/// What is counted.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum Kind {
    /// A window's call the Rust core answered itself.
    Answered,
    /// A window's call forwarded to the Java core (`?` when it wasn't read: too big, or not a call).
    Forwarded,
    /// A call the Rust core made to the Java core, which keeps what that answer needed.
    Asked,
}

impl Kind {
    fn word(self) -> &'static str {
        match self {
            Kind::Answered => "answered",
            Kind::Forwarded => "forwarded",
            Kind::Asked => "asked",
        }
    }
}

/// The counts, safe to share between connections.
#[derive(Debug, Default)]
pub struct Tally {
    counts: Mutex<BTreeMap<(Kind, String), u64>>,
}

impl Tally {
    pub fn count(&self, kind: Kind, name: &str) {
        if let Ok(mut counts) = self.counts.lock() {
            *counts.entry((kind, name.to_owned())).or_default() += 1;
        }
    }

    /// One line per method ported (`ported texts.text`), then one per count (`answered texts.text 3`).
    pub fn lines(&self, ported: &[String]) -> String {
        let mut out: String = ported.iter().map(|p| format!("ported {p}\n")).collect();
        if let Ok(counts) = self.counts.lock() {
            for ((kind, name), n) in counts.iter() {
                out.push_str(&format!("{} {name} {n}\n", kind.word()));
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::{Kind, Tally};

    #[test]
    fn each_kind_is_counted_by_method_and_written_after_what_is_ported() {
        let t = Tally::default();
        t.count(Kind::Answered, "texts.text");
        t.count(Kind::Answered, "texts.text");
        t.count(Kind::Forwarded, "chat.chats");
        t.count(Kind::Asked, "texts.language");
        assert_eq!(
            t.lines(&["texts.text".into()]),
            "ported texts.text\nanswered texts.text 2\nforwarded chat.chats 1\nasked texts.language 1\n"
        );
    }
}
