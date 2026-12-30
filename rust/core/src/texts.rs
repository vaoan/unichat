//! The `texts` role's texts, from the Java core's own bundles (built in by `build.rs`): a key's text in a language as
//! Java's `I18n.t` gives it with nothing to fill in, that language's file first, then English's, then the key itself.
//! A file Java can't read makes `I18n.t` throw: here it gives nothing, and the Java core answers with its error.

use crate::properties::{self, Malformed};
use std::collections::HashMap;
use std::sync::OnceLock;

include!(concat!(env!("OUT_DIR"), "/bundles.rs"));

type Bundle = Result<HashMap<String, String>, Malformed>;

/// Every bundle read, by language ("" is English).
fn bundles() -> &'static HashMap<&'static str, Bundle> {
    static READ: OnceLock<HashMap<&'static str, Bundle>> = OnceLock::new();
    READ.get_or_init(|| BUNDLES.iter().map(|(lang, text)| (*lang, properties::parse(text))).collect())
}

/// The text of `key` in `language` (`"es"`, `"en"`): a language with no file of its own is English, as in Java.
/// None when a file it reads is one Java can't read either (English's only when the language lacks the key).
pub fn text(language: &str, key: &str) -> Option<String> {
    text_in(bundles(), language, key)
}

/// [`text`] from `bundles`.
fn text_in(bundles: &HashMap<&str, Bundle>, language: &str, key: &str) -> Option<String> {
    // A language's texts: empty for one with no file, None for a file Java can't read.
    let bundle = |lang: &str| match bundles.get(lang) {
        None => Some(None),
        Some(Ok(b)) => Some(Some(b)),
        Some(Err(Malformed)) => None,
    };
    let own = if language == "en" { "" } else { language };
    if let Some(found) = bundle(own)?.and_then(|b| b.get(key)) {
        return Some(found.clone());
    }
    Some(bundle("")?.and_then(|b| b.get(key)).cloned().unwrap_or_else(|| key.to_owned()))
}

#[cfg(test)]
mod tests {
    use super::{BUNDLES, Bundle, bundles, text_in};
    use crate::properties::{Malformed, parse};
    use std::collections::HashMap;

    fn text(language: &str, key: &str) -> String {
        super::text(language, key).unwrap()
    }

    #[test]
    fn every_bundle_shipped_is_one_java_reads() {
        assert!(BUNDLES.len() >= 2, "English and Spanish at least");
        for (lang, read) in bundles() {
            assert!(read.is_ok(), "messages{lang} can't be read as Java reads it");
        }
    }

    #[test]
    fn a_file_java_cant_read_gives_nothing_once_it_is_read() {
        let with = |es: Bundle, en: Bundle| HashMap::from([("es", es), ("", en)]);
        let broken = with(Err(Malformed), parse("a=A"));
        assert_eq!(text_in(&broken, "es", "a"), None, "Java's I18n.t throws on its own file");
        let english_broken = with(parse("a=á"), Err(Malformed));
        assert_eq!(text_in(&english_broken, "es", "a").as_deref(), Some("á"), "English never read");
        assert_eq!(text_in(&english_broken, "es", "b"), None, "English read for a key Spanish lacks");
    }

    #[test]
    fn a_text_is_its_languages_own() {
        assert_eq!(text("es", "language.name"), "Español");
        assert_eq!(text("en", "language.name"), "English");
    }

    #[test]
    fn a_language_without_a_file_or_a_key_it_lacks_is_english() {
        assert_eq!(text("fr", "language.name"), "English");
        assert_eq!(text("", "language.name"), "English");
    }

    #[test]
    fn a_key_no_bundle_has_is_itself() {
        assert_eq!(text("es", "no.such.key"), "no.such.key");
        assert_eq!(text("es", ""), "");
    }

    #[test]
    fn placeholders_stay_as_written_with_nothing_to_fill_them() {
        assert_eq!(text("es", "settings.profile.server"), "Servidor: {0}");
        assert_eq!(text("es", "keys.or"), " o ", "its \\u0020 escapes read");
    }
}
