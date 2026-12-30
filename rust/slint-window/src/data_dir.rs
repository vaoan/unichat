//! Where Unichat keeps its data, as the Java core finds it (`support/DataDir`): the folder `core-link.json` is in.
//! A window can't ask the core where the core is, so this one place is the window's.

use std::path::PathBuf;

/// `--data-dir <dir>` when given, else the system's place for an app's own files (the Java core's `DataDir.of`).
#[must_use]
pub fn of(args: &[String]) -> Option<PathBuf> {
    if args.iter().any(|a| a == "--data-dir") {
        return crate::args::value(args, "--data-dir").map(PathBuf::from);
    }
    let home = std::env::home_dir()?;
    if cfg!(windows) {
        let base = std::env::var_os("APPDATA").map_or(home, PathBuf::from);
        Some(base.join("Unichat"))
    } else if cfg!(target_os = "macos") {
        Some(home.join("Library").join("Application Support").join("Unichat"))
    } else {
        let base = std::env::var_os("XDG_CONFIG_HOME").map_or_else(|| home.join(".config"), PathBuf::from);
        Some(base.join("unichat"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_folder_named_wins() {
        let args = ["unichat-slint".to_string(), "--data-dir".to_string(), "/some/where".to_string()];
        assert_eq!(of(&args), Some(PathBuf::from("/some/where")));
    }

    #[test]
    fn without_one_it_is_the_systems_place_for_unichat() {
        let dir = of(&["unichat-slint".to_string()]).expect("a home");
        let name = dir.file_name().and_then(|n| n.to_str()).unwrap_or_default().to_lowercase();
        assert_eq!(name, "unichat");
    }

    #[test]
    fn a_flag_without_its_folder_is_none() {
        assert_eq!(of(&["unichat-slint".to_string(), "--data-dir".to_string()]), None);
    }
}
