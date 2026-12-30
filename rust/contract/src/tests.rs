//! The generated files are the contract's, as committed (`ContractTest`'s rule), and its types read and write every
//! example the contract gives.

use crate::generate;
use serde_json::Value;
use std::path::PathBuf;

fn contract() -> Value {
    let path =
        PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../src/main/resources/app/unichat/wire/contract.json");
    serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap()
}

fn generated_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("src/generated")
}

#[test]
fn the_generated_files_are_the_contracts_as_committed() {
    let files = generate::files(&contract()).unwrap();
    let dir = generated_dir();
    if std::env::var("UNICHAT_CONTRACT").as_deref() == Ok("write") {
        for entry in std::fs::read_dir(&dir).unwrap() {
            std::fs::remove_file(entry.unwrap().path()).unwrap();
        }
        for (name, text) in &files {
            std::fs::write(dir.join(name), text).unwrap();
        }
    }
    let mut committed: Vec<String> =
        std::fs::read_dir(&dir).unwrap().map(|e| e.unwrap().file_name().to_string_lossy().into_owned()).collect();
    committed.sort();
    assert_eq!(committed, files.keys().cloned().collect::<Vec<_>>(), "regenerate: UNICHAT_CONTRACT=write cargo test");
    for (name, text) in &files {
        // As committed: a Windows checkout may have turned its line ends into \r\n.
        let had = std::fs::read_to_string(dir.join(name)).unwrap().replace("\r\n", "\n");
        assert!(had == *text, "{name} isn't the contract's: UNICHAT_CONTRACT=write cargo test -p unichat-contract");
        assert!(text.lines().count() < 800, "{name} has 800 lines or more: fewer defs per file");
    }
}

/// `v` without the `@type` a record may carry (only a family's members need it, and their enum writes it).
fn untyped(v: &Value) -> Value {
    match v {
        Value::Object(m) => {
            Value::Object(m.iter().filter(|(k, _)| *k != "@type").map(|(k, v)| (k.clone(), untyped(v))).collect())
        }
        Value::Array(a) => Value::Array(a.iter().map(untyped).collect()),
        other => other.clone(),
    }
}

#[test]
fn every_example_of_the_contract_reads_into_its_type_and_back() {
    let c = contract();
    let examples = c["examples"].as_object().unwrap();
    let defs = c["$defs"].as_object().unwrap();
    assert_eq!(examples.len(), defs.len(), "an example for each type");
    for (name, example) in examples {
        let (_, round_trip) = crate::generated::examples::ROUND_TRIPS
            .iter()
            .find(|(def, _)| def == name)
            .unwrap_or_else(|| panic!("no type for {name}"));
        let again = round_trip(example.clone()).unwrap_or_else(|e| panic!("{name}: {e}: {example}"));
        assert_eq!(untyped(&again), untyped(example), "{name}");
    }
}

#[test]
fn a_familys_member_is_told_by_its_java_class() {
    let text = r#"{"@type":"app.unichat.api.MessageTree$Text","text":"hola","style":{"bold":true,"italic":false,"underline":false,"strike":false,"code":false,"scale":1.0,"color":null}}"#;
    let part: crate::MessageTreePart = serde_json::from_str(text).unwrap();
    assert!(matches!(part, crate::MessageTreePart::Text(_)), "{part:?}");
    let written = serde_json::to_value(&part).unwrap();
    assert_eq!(written["@type"], "app.unichat.api.MessageTree$Text");
}

#[test]
fn an_enum_goes_by_its_java_name() {
    assert_eq!(serde_json::to_string(&crate::KeyAction::CommandBar).unwrap(), r#""COMMAND_BAR""#);
    let mode: crate::PreferencesMode = serde_json::from_str(r#""SYSTEM""#).unwrap();
    assert_eq!(mode, crate::PreferencesMode::System);
}

#[test]
fn the_version_and_every_method_are_the_contracts() {
    let c = contract();
    assert_eq!(crate::VERSION, c["version"].as_str().unwrap());
    let overloads: usize = c["roles"]
        .as_object()
        .unwrap()
        .values()
        .flat_map(|r| r.as_object().unwrap().values())
        .map(|f| f.as_array().unwrap().len())
        .sum();
    assert_eq!(crate::METHODS.len(), overloads);
    let text: Vec<_> = crate::overloads("texts", "text").collect();
    assert_eq!(text.len(), 1);
    assert_eq!(text[0].types, ["java.lang.String"]);
    assert_eq!(crate::overloads("texts", "nothing").count(), 0);
}
