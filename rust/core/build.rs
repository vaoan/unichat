//! Builds the texts' bundles into the core from where the Java core reads them (`src/main/resources/app/unichat/i18n`):
//! one place for both cores' texts, never a copy. Each `messages_<lang>.properties` found is a language, as Java's
//! `I18n.available` finds them; `messages.properties` is English.

use std::fmt::Write as _;
use std::path::PathBuf;

fn main() {
    let dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default())
        .join("../../src/main/resources/app/unichat/i18n");
    println!("cargo::rerun-if-changed={}", dir.display());
    let mut found: Vec<(String, PathBuf)> = Vec::new();
    let entries = std::fs::read_dir(&dir).unwrap_or_else(|e| panic!("the texts' bundles at {}: {e}", dir.display()));
    for entry in entries.flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        let lang = match name.as_str() {
            "messages.properties" => Some(String::new()),
            _ => name.strip_prefix("messages_").and_then(|n| n.strip_suffix(".properties")).map(str::to_owned),
        };
        if let Some(lang) = lang {
            println!("cargo::rerun-if-changed={}", entry.path().display());
            found.push((lang, entry.path()));
        }
    }
    found.sort();
    let mut out = String::from("/// Each bundle by language (\"\" is English), as the Java core's files say it.\n");
    out.push_str("pub const BUNDLES: &[(&str, &str)] = &[\n");
    for (lang, path) in &found {
        let _ = writeln!(out, "    ({lang:?}, include_str!({:?})),", path.display().to_string());
    }
    out.push_str("];\n");
    let target = PathBuf::from(std::env::var("OUT_DIR").unwrap_or_default()).join("bundles.rs");
    std::fs::write(&target, out).unwrap_or_else(|e| panic!("{}: {e}", target.display()));
}
