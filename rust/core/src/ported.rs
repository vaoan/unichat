//! The methods the Rust core answers itself, and how. Each answers only a call it can answer exactly as the Java core
//! would; anything else (values of the wrong kind or number, a refusal when it asks the Java core) goes on to the Java
//! core, which then says what it says. What a method needs that the Java core keeps (the person's language) is asked
//! of it at each call, never kept here: one owner, no copy to drift (`rust/CLAUDE.md`, "Shared state").

use crate::forward::{Upstream, ask};
use crate::rpc::{Call, answer, json_string};
use crate::tally::{Kind, Tally};
use crate::texts;
use hyper::HeaderMap;
use serde_json::Value;

/// Every method answered here, as `role.method`.
pub const PORTED: &[&str] = &["texts.text"];

/// Whether `call` gives its one overload in the contract the values it takes, as a list.
fn as_contracted(call: &Call) -> bool {
    let mut forms = unichat_contract::overloads(&call.role, &call.method);
    match (forms.next(), forms.next()) {
        (Some(one), None) => call.listed && one.types.len() == call.args.len(),
        _ => false,
    }
}

/// The answer's bytes when the Rust core answers `call` itself; None for the Java core to answer it.
pub async fn answered(call: &Call, headers: &HeaderMap, up: &Upstream, tally: &Tally) -> Option<String> {
    if !PORTED.contains(&call.name().as_str()) || !as_contracted(call) {
        return None;
    }
    match (call.role.as_str(), call.method.as_str()) {
        ("texts", "text") => text(call, headers, up, tally).await,
        _ => None,
    }
}

/// `texts.text(key)`: the key's text in the language the Java core uses now.
async fn text(call: &Call, headers: &HeaderMap, up: &Upstream, tally: &Tally) -> Option<String> {
    let Some(Value::String(key)) = call.args.first() else { return None };
    tally.count(Kind::Asked, "texts.language");
    let Value::String(language) = ask(headers, "texts", "language", up).await? else { return None };
    Some(answer(&json_string(&texts::text(&language, key))))
}

#[cfg(test)]
mod tests {
    use super::{PORTED, as_contracted};
    use crate::rpc::read;

    #[test]
    fn every_ported_method_is_in_the_contract_once() {
        for p in PORTED {
            let (role, method) = p.split_once('.').unwrap();
            assert_eq!(unichat_contract::overloads(role, method).count(), 1, "{p}");
        }
    }

    #[test]
    fn only_a_call_with_the_values_its_contract_takes_is_answered_here() {
        assert!(as_contracted(&read(br#"{"role":"texts","method":"text","args":["k"]}"#).unwrap()));
        assert!(!as_contracted(&read(br#"{"role":"texts","method":"text","args":[]}"#).unwrap()));
        assert!(!as_contracted(&read(br#"{"role":"texts","method":"text","args":["k","l"]}"#).unwrap()));
        assert!(!as_contracted(&read(br#"{"role":"texts","method":"text","args":{"0":"k"}}"#).unwrap()));
        assert!(!as_contracted(&read(br#"{"role":"texts","method":"nothing","args":[]}"#).unwrap()));
    }
}
