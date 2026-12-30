//! A `.properties` file read as Java's `Properties.load(Reader)` reads it, so a text is the same in both cores: comments
//! (`#`, `!`), lines continued by an odd run of `\` at their end, a key ending at its first unescaped `=`, `:` or
//! blank, and the escapes `\t`, `\n`, `\r`, `\f`, `\uXXXX` (any other `\x` is `x`). The last of a key said twice wins.
//! A `\u` without four hex digits fails the whole file, as Java's `load` throws; so does a surrogate left alone, which
//! a Java string holds and a Rust one can't (the core then leaves its texts to the Java core).

use std::collections::HashMap;

/// A file Java's `Properties` refuses (a malformed `\uXXXX`), or with a text Rust can't hold (a lone surrogate).
#[derive(Debug, PartialEq, Eq)]
pub struct Malformed;

/// Blanks as Java's `Properties` counts them.
fn blank(c: char) -> bool {
    matches!(c, ' ' | '\t' | '\x0c')
}

/// Every key and its text in `text`.
pub fn parse(text: &str) -> Result<HashMap<String, String>, Malformed> {
    let mut out = HashMap::new();
    for line in logical_lines(text) {
        let (key, value) = split(&line);
        out.insert(unescape(key)?, unescape(value)?);
    }
    Ok(out)
}

/// Whether `line` ends in an odd run of backslashes: it goes on in the next one.
fn continues(line: &str) -> bool {
    line.chars().rev().take_while(|c| *c == '\\').count() % 2 == 1
}

/// The file's logical lines, blanks before each part taken off, comments and blank lines left out; each continued line
/// joined to the next without the `\` that continued it.
fn logical_lines(text: &str) -> Vec<String> {
    let mut lines = Vec::new();
    let mut natural = text.split('\n').map(|l| l.strip_suffix('\r').unwrap_or(l)).flat_map(|l| l.split('\r'));
    while let Some(first) = natural.next() {
        let first = first.trim_start_matches(blank);
        if first.is_empty() || first.starts_with('#') || first.starts_with('!') {
            continue;
        }
        let mut line = first.to_string();
        while continues(&line) {
            line.pop();
            match natural.next() {
                Some(next) => line.push_str(next.trim_start_matches(blank)),
                None => break,
            }
        }
        lines.push(line);
    }
    lines
}

/// The key and the value of a logical line, both still escaped.
fn split(line: &str) -> (&str, &str) {
    let mut escaped = false;
    let mut end = line.len();
    let mut separator = None;
    for (i, c) in line.char_indices() {
        if escaped {
            escaped = false;
        } else if c == '\\' {
            escaped = true;
        } else if c == '=' || c == ':' {
            end = i;
            separator = Some(true);
            break;
        } else if blank(c) {
            end = i;
            separator = Some(false);
            break;
        }
    }
    let key = &line[..end];
    let Some(hard) = separator else { return (key, "") };
    let mut rest = line[end + 1..].trim_start_matches(blank);
    if !hard && let Some(after) = rest.strip_prefix(['=', ':']) {
        rest = after.trim_start_matches(blank);
    }
    (key, rest)
}

/// `s` with its escapes read; `\uXXXX` pairs make one character, as in Java's UTF-16 strings.
fn unescape(s: &str) -> Result<String, Malformed> {
    let mut units: Vec<u16> = Vec::with_capacity(s.len());
    let mut chars = s.chars();
    while let Some(c) = chars.next() {
        let c = if c == '\\' {
            match chars.next() {
                Some('t') => '\t',
                Some('n') => '\n',
                Some('r') => '\r',
                Some('f') => '\x0c',
                Some('u') => {
                    let hex: String = chars.by_ref().take(4).collect();
                    if hex.len() != 4 || !hex.bytes().all(|b| b.is_ascii_hexdigit()) {
                        return Err(Malformed); // Java: "Malformed \\uxxxx encoding."
                    }
                    units.push(u16::from_str_radix(&hex, 16).map_err(|_| Malformed)?);
                    continue;
                }
                Some(other) => other,
                None => continue,
            }
        } else {
            c
        };
        let mut buf = [0u16; 2];
        units.extend_from_slice(c.encode_utf16(&mut buf));
    }
    String::from_utf16(&units).map_err(|_| Malformed)
}

#[cfg(test)]
mod tests {
    use super::{Malformed, parse};

    fn one(text: &str, key: &str) -> String {
        parse(text).unwrap().get(key).cloned().unwrap_or_else(|| panic!("no {key} in {text:?}"))
    }

    #[test]
    fn a_key_ends_at_equals_colon_or_a_blank() {
        assert_eq!(one("a=b", "a"), "b");
        assert_eq!(one("a : b", "a"), "b");
        assert_eq!(one("a b", "a"), "b");
        assert_eq!(one("  a   =   b c  ", "a"), "b c  ");
        assert_eq!(one("a", "a"), "");
        assert_eq!(one("a = = b", "a"), "= b");
    }

    #[test]
    fn comments_and_blank_lines_are_left_out() {
        let p = parse("# a=1\n  ! b=2\n\n   \nc=3\n").unwrap();
        assert_eq!(p.len(), 1);
        assert_eq!(p["c"], "3");
    }

    #[test]
    fn an_odd_run_of_backslashes_continues_the_line() {
        assert_eq!(one("a=one \\\n    two", "a"), "one two");
        assert_eq!(one("a=one\\\\\nb=two", "a"), "one\\");
        assert_eq!(one("a=x\\\r\n  # not a comment", "a"), "x# not a comment");
    }

    #[test]
    fn escapes_are_read_as_java_reads_them() {
        assert_eq!(one("a=tab\\tnew\\nline\\r\\f\\q\\\\", "a"), "tab\tnew\nline\r\x0cq\\");
        assert_eq!(one("a=\\u00e9 \\uD83D\\uDE00", "a"), "é 😀");
        assert_eq!(one("a\\=b=c", "a=b"), "c");
        assert_eq!(one("a\\ b=c", "a b"), "c");
    }

    #[test]
    fn a_file_java_refuses_or_rust_cant_hold_is_malformed() {
        for bad in ["a=\\u12", "a=\\u12g4", "a=\\u+123", "a=x\\uD83Dy", "a=\\uDE00"] {
            assert_eq!(parse(bad), Err(Malformed), "{bad}");
        }
    }

    #[test]
    fn the_last_of_a_key_said_twice_wins_and_line_ends_of_any_kind_count() {
        assert_eq!(one("a=1\r\na=2\ra=3", "a"), "3");
        assert_eq!(one("a=¿Qué tal? {0}", "a"), "¿Qué tal? {0}");
    }
}
