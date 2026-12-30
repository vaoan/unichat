//! The window's command line: `--flag value` pairs.

/// The value after `flag`, when given.
#[must_use]
pub fn value<'a>(args: &'a [String], flag: &str) -> Option<&'a str> {
    let at = args.iter().position(|a| a == flag)?;
    args.get(at + 1).map(String::as_str)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_flag_gives_the_value_after_it_or_none() {
        let args: Vec<String> = ["unichat-slint", "--window", "two", "--data-dir"].map(String::from).to_vec();
        assert_eq!(value(&args, "--window"), Some("two"));
        assert_eq!(value(&args, "--data-dir"), None, "a flag without its value");
        assert_eq!(value(&args, "--other"), None);
    }
}
