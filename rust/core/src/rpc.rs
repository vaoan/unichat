//! A `POST /rpc` call as the Java core reads it (`{"role", "method", "args"}`), and an answer written as the Java
//! core's Jackson writes it (`{"ok":true,"value":…}`), so a window can't tell which core answered.

use serde_json::Value;

/// A call to a role's method, read from its body.
#[derive(Debug, PartialEq)]
pub struct Call {
    pub role: String,
    pub method: String,
    /// Its values; none when it sent none (Java's `path("args")` of nothing is empty).
    pub args: Vec<Value>,
    /// Whether `args` was a list (or absent): only then are they the values Java reads one by one.
    pub listed: bool,
}

impl Call {
    /// `role.method`, as the tally names it.
    pub fn name(&self) -> String {
        format!("{}.{}", self.role, self.method)
    }
}

/// The call in `body`: None when it isn't a JSON object naming its role and method as text.
pub fn read(body: &[u8]) -> Option<Call> {
    let Ok(Value::Object(call)) = serde_json::from_slice::<Value>(body) else { return None };
    let role = call.get("role")?.as_str()?.to_owned();
    let method = call.get("method")?.as_str()?.to_owned();
    let (args, listed) = match call.get("args") {
        None => (Vec::new(), true),
        Some(Value::Array(a)) => (a.clone(), true),
        Some(_) => (Vec::new(), false),
    };
    Some(Call { role, method, args, listed })
}

const HEX: &[u8; 16] = b"0123456789ABCDEF";

/// `\uXXXX` for the UTF-16 unit `u`, its digits in capitals as Jackson writes them.
fn push_unit(out: &mut String, u: u16) {
    out.push_str("\\u");
    for shift in [12, 8, 4, 0] {
        out.push(char::from(HEX[usize::from((u >> shift) & 0xf)]));
    }
}

/// `s` as a JSON string, escaped as Jackson escapes it: `"` and `\`, the controls with a short name as that
/// (`\b \t \n \f \r`), every other control as `\u00XX`, and a character past the first plane as its two
/// surrogates (`\uD83C\uDF89`), all in capitals; anything else as it is, in UTF-8.
pub fn json_string(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    out.push('"');
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\x08' => out.push_str("\\b"),
            '\t' => out.push_str("\\t"),
            '\n' => out.push_str("\\n"),
            '\x0c' => out.push_str("\\f"),
            '\r' => out.push_str("\\r"),
            c if (c as u32) < 0x20 || (c as u32) > 0xffff => {
                let mut units = [0u16; 2];
                for u in c.encode_utf16(&mut units) {
                    push_unit(&mut out, *u);
                }
            }
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

/// The answer of a call that gave `value` (already JSON), as the Java core writes it.
pub fn answer(value: &str) -> String {
    format!("{{\"ok\":true,\"value\":{value}}}")
}

#[cfg(test)]
mod tests {
    use super::{Call, answer, json_string, read};
    use serde_json::json;

    #[test]
    fn a_call_is_its_role_method_and_values() {
        let c = read(br#"{"role":"texts","method":"text","args":["a.b"],"types":["java.lang.String"]}"#).unwrap();
        assert_eq!(c, Call { role: "texts".into(), method: "text".into(), args: vec![json!("a.b")], listed: true });
        assert_eq!(c.name(), "texts.text");
        assert_eq!(read(br#"{"role":"texts","method":"language"}"#).unwrap().args, Vec::<serde_json::Value>::new());
        assert!(!read(br#"{"role":"texts","method":"text","args":{"0":"a"}}"#).unwrap().listed);
    }

    #[test]
    fn what_names_no_role_and_method_as_text_is_no_call() {
        for body in [&b"[]"[..], b"{}", b"{\"role\":1,\"method\":\"text\"}", b"{\"role\":\"texts\"}", b"not json", b""]
        {
            assert!(read(body).is_none(), "{}", String::from_utf8_lossy(body));
        }
    }

    #[test]
    fn a_text_is_escaped_as_jackson_escapes_it() {
        assert_eq!(json_string("plain"), r#""plain""#);
        assert_eq!(json_string("a\"b\\c"), r#""a\"b\\c""#);
        assert_eq!(json_string("\x08\t\n\x0c\r"), r#""\b\t\n\f\r""#);
        assert_eq!(json_string("\x00\x1f\x7f"), "\"\\u0000\\u001F\x7f\"");
        assert_eq!(json_string("¿Qué? / </script> \u{2028}"), "\"¿Qué? / </script> \u{2028}\"");
    }

    #[test]
    fn a_character_past_the_first_plane_is_its_surrogates_escaped_as_jackson_writes_it() {
        // Jackson's UTF-8 writer doesn't join a surrogate pair: 🎉 is \uD83C\uDF89, not its four bytes.
        assert_eq!(json_string("🎉"), r#""\uD83C\uDF89""#);
        assert_eq!(json_string("a😀b"), r#""a\uD83D\uDE00b""#);
    }

    #[test]
    fn an_answer_is_ok_then_its_value() {
        assert_eq!(answer(r#""hola""#), r#"{"ok":true,"value":"hola"}"#);
    }
}
