//! Where the core is, for a window on this disk: `<data>/core-link.json` (`{"address", "token"}`, the Java core's
//! `wire/CoreLink`), counted only while the core holds the folder's lock (`lock::held`).

use serde::Deserialize;
use std::path::Path;

/// The link's file name, as the Java core's `CoreLink.FILE`.
pub const FILE: &str = "core-link.json";

/// The core's address (`http://127.0.0.1:<port>/`) and its token. The token stays in memory only.
#[derive(Clone, Deserialize)]
pub struct Link {
    pub address: String,
    pub token: String,
}

impl std::fmt::Debug for Link {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Link").field("address", &self.address).finish_non_exhaustive()
    }
}

/// The link of the core running for `dir`; why not when there's none, it isn't one, or no core holds the folder.
///
/// # Errors
/// No core runs for `dir` (no link, or a link left by one that died), or the link isn't one.
pub fn find(dir: &Path) -> Result<Link, String> {
    let text = std::fs::read_to_string(dir.join(FILE))
        .map_err(|e| format!("No Unichat core is running for {}: {e}", dir.display()))?;
    if !crate::lock::held(dir) {
        return Err(format!("No Unichat core is running for {}: its link was left by one that ended", dir.display()));
    }
    let link: Link =
        serde_json::from_str(&text).map_err(|e| format!("The core's link in {} is not one: {e}", dir.display()))?;
    if !link.address.starts_with("http://127.0.0.1:") || link.token.is_empty() {
        return Err(format!("The core's link in {} is not one", dir.display()));
    }
    Ok(link)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn folder(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("unichat-slint-link-{name}-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn no_link_is_no_core() {
        let e = find(&folder("none")).unwrap_err();
        assert!(e.contains("No Unichat core is running"), "{e}");
    }

    #[test]
    fn a_link_no_core_holds_is_not_trusted() {
        let dir = folder("left");
        std::fs::write(dir.join(FILE), r#"{"address":"http://127.0.0.1:9/","token":"t"}"#).unwrap();
        std::fs::write(dir.join(crate::lock::FILE), b"").unwrap();
        let e = find(&dir).unwrap_err();
        assert!(e.contains("left by one that ended"), "{e}");
    }

    #[test]
    fn the_token_is_never_in_what_a_link_prints() {
        let link = Link { address: "http://127.0.0.1:9/".into(), token: "very-secret".into() };
        assert!(!format!("{link:?}").contains("very-secret"));
    }
}
