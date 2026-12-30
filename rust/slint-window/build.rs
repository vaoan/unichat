//! Compiles the window's `.slint` files and takes the contract's version from the core's own `contract.json`, so the
//! window says the contract it was built for (`X-Unichat-Contract`) without a copy to keep in step.

use std::path::Path;

const CONTRACT: &str = "../../src/main/resources/app/unichat/wire/contract.json";

fn main() -> Result<(), Box<dyn std::error::Error>> {
    println!("cargo:rerun-if-changed={CONTRACT}");
    let text = std::fs::read_to_string(Path::new(CONTRACT))?;
    let contract: serde_json::Value = serde_json::from_str(&text)?;
    let version = contract.get("version").and_then(serde_json::Value::as_str).ok_or("contract.json has no version")?;
    println!("cargo:rustc-env=UNICHAT_CONTRACT={version}");
    // The tests find elements by what a screen reader hears (ElementHandle), which needs Slint's debug info: kept in
    // debug builds (the tests'), left out of a release.
    let debug = std::env::var("PROFILE").is_ok_and(|p| p == "debug");
    let config = slint_build::CompilerConfiguration::new().with_debug_info(debug);
    slint_build::compile_with_config("ui/app.slint", config)?;
    Ok(())
}
