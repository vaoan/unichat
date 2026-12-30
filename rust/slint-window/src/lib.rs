//! Unichat's Slint window: only a window. It draws what the core gives it (the rail, the chat list, every text) and
//! tells the core what the person did (`chatList_choose`, `chatList_open`). Every rule is the core's
//! (`docs/PROTOCOL.md`); this crate decides nothing.

pub mod args;
pub mod data_dir;
pub mod drawing;
pub mod latest;
pub mod link;
pub mod lock;
pub mod model;
pub mod texts;
pub mod window;
pub mod wire;

/// The window's `.slint` files, compiled by `build.rs`.
#[allow(clippy::all, clippy::pedantic, clippy::unwrap_used, clippy::expect_used, clippy::too_many_lines)]
pub mod ui {
    slint::include_modules!();
}

#[cfg(test)]
mod tests {
    /// The crate denies `unsafe_code` (Slint's generated code allows it on its own items); none of ours may.
    #[test]
    fn no_allow_of_unsafe_code_is_ours() {
        let dir = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
        for folder in ["src", "tests", "tests/common", "examples"] {
            let Ok(entries) = std::fs::read_dir(dir.join(folder)) else { continue };
            for entry in entries {
                let path = entry.unwrap().path();
                if path.extension().is_some_and(|e| e == "rs") {
                    let text = std::fs::read_to_string(&path).unwrap();
                    let unsafe_word = ["un", "safe"].concat();
                    assert!(!text.contains(&format!("allow({unsafe_word}_code)")), "{}", path.display());
                    assert!(!text.contains(&format!("{unsafe_word} {{")), "{}", path.display());
                }
            }
        }
    }
}
