//! The `texts` role's texts, from the Java core's own bundles (built in by `build.rs`): a key's text in a language as
//! Java's `I18n.t` gives it with nothing to fill in, that language's file first, then English's, then the key itself.

use crate::properties;
use std::collections::HashMap;
use std::sync::OnceLock;

include!(concat!(env!("OUT_DIR"), "/bundles.rs"));

/// Every bundle read, by language ("" is English).
fn bundles() -> &'static HashMap<&'static str, HashMap<String, String>> {
    static READ: OnceLock<HashMap<&'static str, HashMap<String, String>>> = OnceLock::new();
    READ.get_or_init(|| BUNDLES.iter().map(|(lang, text)| (*lang, properties::parse(text))).collect())
}

/// The text of `key` in `language` (`"es"`, `"en"`): a language with no file of its own is English, as in Java.
pub fn text(language: &str, key: &str) -> String {
    let own = if language == "en" { "" } else { language };
    let found = |lang: &str| bundles().get(lang).and_then(|b| b.get(key));
    found(own).or_else(|| found("")).cloned().unwrap_or_else(|| key.to_owned())
}

#[cfg(test)]
mod tests {
    use super::text;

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
