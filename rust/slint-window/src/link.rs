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
    let ended = || format!("No Unichat core is running for {}: its link was left by one that ended", dir.display());
    // The lock first, as the Java window looks (`CoreWindow.coreRuns`), and again once read: a link read while no core
    // held the folder may be a dead one's, whose port is anyone's now.
    if !crate::lock::held(dir) {
        return Err(ended());
    }
    let text = std::fs::read_to_string(dir.join(FILE))
        .map_err(|e| format!("No Unichat core is running for {}: {e}", dir.display()))?;
    let link: Link =
        serde_json::from_str(&text).map_err(|e| format!("The core's link in {} is not one: {e}", dir.display()))?;
    if !loopback(&link.address) || link.token.is_empty() {
        return Err(format!("The core's link in {} is not one", dir.display()));
    }
    if !crate::lock::held(dir) {
        return Err(ended());
    }
    Ok(link)
}

/// Whether `address` is exactly `http://127.0.0.1:<port>/` (the slash optional): no user, host or path but those.
fn loopback(address: &str) -> bool {
    let Some(rest) = address.strip_prefix("http://127.0.0.1:") else { return false };
    let port = rest.strip_suffix('/').unwrap_or(rest);
    !port.is_empty() && port.len() <= 5 && port.bytes().all(|b| b.is_ascii_digit())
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
    fn a_link_is_not_read_while_no_core_holds_the_folder() {
        let dir = folder("unread");
        std::fs::write(dir.join(FILE), "not even json").unwrap();
        let e = find(&dir).unwrap_err();
        assert!(e.contains("left by one that ended"), "the lock looked at first: {e}");
    }

    #[test]
    fn only_the_loopback_address_and_a_port_is_a_cores() {
        assert!(loopback("http://127.0.0.1:52144/"));
        assert!(loopback("http://127.0.0.1:52144"));
        for wrong in [
            "http://127.0.0.1:1@evil.example/",
            "http://127.0.0.1:80/elsewhere",
            "http://127.0.0.1:/",
            "http://127.0.0.1.evil.example:80/",
            "https://127.0.0.1:80/",
            "http://localhost:80/",
            "http://127.0.0.1:123456/",
        ] {
            assert!(!loopback(wrong), "{wrong}");
        }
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
