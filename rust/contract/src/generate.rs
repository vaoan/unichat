//! Writes `src/generated/` from the contract: the version, the served roles' methods, and one Rust type per `$defs`
//! entry (a record as a struct, an enum as an enum, a family as an enum tagged by `@type`). Test-only: `cargo test`
//! compares what it writes with the files committed.

use serde_json::{Map, Value};
use std::collections::BTreeMap;
use std::fmt::Write as _;

/// The `$defs` written in each types file, so that none passes the repo's 800 lines.
const DEFS_PER_FILE: usize = 40;

/// What a generated file says first: it isn't to be edited by hand.
const HEAD: &str =
    "// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.\n";

/// Every generated file, by its name in `src/generated/`.
pub fn files(contract: &Value) -> Result<BTreeMap<String, String>, String> {
    let defs = contract.get("$defs").and_then(Value::as_object).ok_or("no $defs")?;
    let version = contract.get("version").and_then(Value::as_str).ok_or("no version")?;
    let mut out = BTreeMap::new();
    let names: Vec<&String> = defs.keys().collect();
    let chunks: Vec<&[&String]> = names.chunks(DEFS_PER_FILE).collect();
    let mut modules = String::new();
    for (i, chunk) in chunks.iter().enumerate() {
        let module = format!("types_{}", i + 1);
        let mut text = format!("{HEAD}\n#[allow(unused_imports)]\nuse super::*;\n");
        for name in *chunk {
            text.push('\n');
            text.push_str(&definition(name, &defs[name.as_str()], defs)?);
        }
        out.insert(format!("{module}.rs"), text);
        let _ = writeln!(modules, "mod {module};\npub use {module}::*;");
    }
    out.insert("methods.rs".into(), methods(contract)?);
    out.insert("examples.rs".into(), examples(defs)?);
    let module = format!(
        "{HEAD}//! The contract's types, its version and its served roles' methods.\n\n\
         /// The contract's version, `major.minor`: what a window sends in `X-Unichat-Contract`.\n\
         pub const VERSION: &str = \"{version}\";\n\n{modules}mod methods;\npub use methods::METHODS;\n\n\
         #[cfg(test)]\npub(crate) mod examples;\n"
    );
    out.insert("mod.rs".into(), module);
    Ok(out)
}

/// The Rust name of a `$defs` entry: `Keys.Row` is `KeysRow`.
fn type_name(def: &str) -> String {
    def.split('.').collect()
}

fn ref_name(schema: &Value) -> Option<String> {
    let r = schema.get("$ref")?.as_str()?;
    Some(type_name(r.strip_prefix("#/$defs/")?))
}

/// `lastActivity` as a Rust field: `last_activity`, a keyword raw.
fn field_name(json: &str) -> String {
    let mut out = String::new();
    for c in json.chars() {
        if c.is_ascii_uppercase() {
            out.push('_');
            out.push(c.to_ascii_lowercase());
        } else {
            out.push(c);
        }
    }
    const KEYWORDS: [&str; 12] =
        ["type", "match", "ref", "move", "use", "mod", "fn", "loop", "where", "in", "as", "impl"];
    if KEYWORDS.contains(&out.as_str()) { format!("r#{out}") } else { out }
}

/// `COMMAND_BAR` as a Rust variant: `CommandBar`.
fn variant_name(value: &str) -> String {
    value
        .split('_')
        .map(|w| {
            let mut c = w.chars();
            c.next().map_or(String::new(), |f| f.to_ascii_uppercase().to_string() + &c.as_str().to_ascii_lowercase())
        })
        .collect()
}

/// The Rust type of a value the contract describes by `schema`.
fn rust_type(schema: &Value) -> Result<String, String> {
    if let Some(name) = ref_name(schema) {
        return Ok(name);
    }
    let Some(obj) = schema.as_object() else { return Err(format!("not a schema: {schema}")) };
    if obj.is_empty() {
        return Ok("serde_json::Value".into());
    }
    if let Some(any) = obj.get("anyOf").and_then(Value::as_array) {
        let not_null: Vec<&Value> = any.iter().filter(|s| s.get("type") != Some(&Value::from("null"))).collect();
        return match (any.len(), not_null.as_slice()) {
            (2, [one]) => Ok(format!("Option<{}>", rust_type(one)?)),
            _ => Err(format!("an anyOf that isn't one type or null: {schema}")),
        };
    }
    match obj.get("type") {
        Some(Value::Array(types)) => {
            let not_null: Vec<&Value> = types.iter().filter(|t| t.as_str() != Some("null")).collect();
            let [one] = not_null.as_slice() else { return Err(format!("several types: {schema}")) };
            let mut alone = obj.clone();
            alone.insert("type".into(), (*one).clone());
            Ok(format!("Option<{}>", rust_type(&Value::Object(alone))?))
        }
        Some(Value::String(t)) => plain_type(t, obj),
        _ => Err(format!("a schema with no type: {schema}")),
    }
}

fn plain_type(t: &str, obj: &Map<String, Value>) -> Result<String, String> {
    match t {
        "string" => Ok("String".into()),
        "integer" => Ok("i64".into()),
        "number" => Ok("f64".into()),
        "boolean" => Ok("bool".into()),
        "null" => Ok("()".into()),
        "array" => Ok(format!("Vec<{}>", rust_type(obj.get("items").ok_or("an array with no items")?)?)),
        "object" => match obj.get("additionalProperties") {
            Some(v) if v.is_object() => Ok(format!("std::collections::BTreeMap<String, {}>", rust_type(v)?)),
            _ => Err("an object with no type for its values".into()),
        },
        other => Err(format!("an unknown type {other}")),
    }
}

/// The Rust item for one `$defs` entry, with its Java class as its doc.
fn definition(name: &str, schema: &Value, defs: &Map<String, Value>) -> Result<String, String> {
    let java = schema.get("x-java").and_then(Value::as_str).ok_or(format!("{name} has no x-java"))?;
    let rust = type_name(name);
    let mut out = format!("/// `{java}`\n");
    if let Some(values) = schema.get("enum").and_then(Value::as_array) {
        out.push_str("#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]\n");
        let _ = writeln!(out, "pub enum {rust} {{");
        for v in values {
            let v = v.as_str().ok_or(format!("{name}: an enum value that isn't text"))?;
            let _ = writeln!(out, "    #[serde(rename = \"{v}\")]\n    {},", variant_name(v));
        }
    } else if let Some(members) = schema.get("oneOf").and_then(Value::as_array) {
        out.push_str("#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]\n");
        out.push_str("#[serde(tag = \"@type\")]\n#[allow(clippy::large_enum_variant)]\n");
        let _ = writeln!(out, "pub enum {rust} {{");
        for m in members {
            let member = m.get("$ref").and_then(Value::as_str).and_then(|r| r.strip_prefix("#/$defs/"));
            let member = member.ok_or(format!("{name}: a member that isn't a $ref"))?;
            let tag = defs.get(member).and_then(|d| d.get("x-java")).and_then(Value::as_str);
            let tag = tag.ok_or(format!("{name}: {member} has no x-java"))?;
            let variant = member.rsplit('.').next().unwrap_or(member);
            let _ = writeln!(out, "    #[serde(rename = \"{tag}\")]\n    {variant}({}),", type_name(member));
        }
    } else {
        out.push_str(&record(name, &rust, schema)?);
        return Ok(out);
    }
    out.push_str("}\n");
    Ok(out)
}

fn record(name: &str, rust: &str, schema: &Value) -> Result<String, String> {
    let props = schema.get("properties").and_then(Value::as_object).ok_or(format!("{name} has no properties"))?;
    let mut out = String::from("#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]\n");
    let _ = writeln!(out, "pub struct {rust} {{");
    for (json, p) in props {
        if json == "@type" {
            continue; // only a family's members carry it, and their family's enum does
        }
        let field = field_name(json);
        if field.trim_start_matches("r#") != json {
            let _ = writeln!(out, "    #[serde(rename = \"{json}\")]");
        }
        let _ = writeln!(out, "    pub {field}: {},", rust_type(p).map_err(|e| format!("{name}.{json}: {e}"))?);
    }
    out.push_str("}\n");
    Ok(out)
}

/// The served roles' methods, as `crate::Method`s.
fn methods(contract: &Value) -> Result<String, String> {
    let roles = contract.get("roles").and_then(Value::as_object).ok_or("no roles")?;
    let mut out = format!(
        "{HEAD}\nuse crate::Method;\n\n/// Every overload of every served role's methods, by role and name.\npub const METHODS: &[Method] = &[\n"
    );
    for (role, methods) in roles {
        let methods = methods.as_object().ok_or(format!("{role} isn't an object"))?;
        for (name, forms) in methods {
            for form in forms.as_array().ok_or(format!("{role}.{name} isn't a list"))? {
                let types = form.get("types").and_then(Value::as_array).ok_or(format!("{role}.{name}: no types"))?;
                let types: Vec<String> = types.iter().map(|t| format!("{t}")).collect();
                let _ = writeln!(
                    out,
                    "    Method {{ role: \"{role}\", name: \"{name}\", types: &[{}] }},",
                    types.join(", ")
                );
            }
        }
    }
    out.push_str("];\n");
    Ok(out)
}

/// A test-only table reading an example of any `$defs` entry into its type and writing it back.
fn examples(defs: &Map<String, Value>) -> Result<String, String> {
    let mut out = format!(
        "{HEAD}\nuse super::*;\nuse serde_json::{{Error, Value}};\n\n\
         /// `v` read as a `T` and written back.\n\
         fn again<T: serde::Serialize + serde::de::DeserializeOwned>(v: Value) -> Result<Value, Error> {{\n\
         \x20   serde_json::to_value(serde_json::from_value::<T>(v)?)\n}}\n\n\
         /// An example read into a type and back.\n\
         pub(crate) type RoundTrip = fn(Value) -> Result<Value, Error>;\n\n\
         /// Each `$defs` entry, and its example read into its type and back.\n\
         pub(crate) const ROUND_TRIPS: &[(&str, RoundTrip)] = &[\n"
    );
    for name in defs.keys() {
        let _ = writeln!(out, "    (\"{name}\", again::<{}>),", type_name(name));
    }
    out.push_str("];\n");
    Ok(out)
}
