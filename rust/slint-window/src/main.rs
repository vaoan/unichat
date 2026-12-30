//! `unichat-slint [--data-dir <dir>] [--window <id>]`: Unichat's Slint window, speaking to the core running for the
//! data folder (the system's place for Unichat's data unless named). `--window` names it to the core, which keeps its
//! place under that name (`slint` unless named).

use slint::ComponentHandle;
use std::process::ExitCode;
use std::sync::Arc;
use unichat_slint::ui::AppWindow;
use unichat_slint::window::{self, Deliver, Update};
use unichat_slint::{data_dir, link, wire::Wire};

fn named(args: &[String], flag: &str) -> Option<String> {
    let at = args.iter().position(|a| a == flag)?;
    args.get(at + 1).cloned()
}

fn run() -> Result<(), String> {
    let args: Vec<String> = std::env::args().collect();
    let dir = data_dir::of(&args).ok_or("No folder for Unichat's data: name one with --data-dir")?;
    let link = link::find(&dir)?;
    let wire = Wire::new(&link, &named(&args, "--window").unwrap_or_else(|| "slint".into()))?;
    let app = AppWindow::new().map_err(|e| e.to_string())?;
    let weak = app.as_weak();
    let deliver: Deliver = Arc::new(move |update: Update| {
        let _ = weak.upgrade_in_event_loop(move |app| update(&app));
    });
    let _running = window::start(&app, wire, deliver)?;
    app.run().map_err(|e| e.to_string())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("unichat-slint: {e}");
            ExitCode::FAILURE
        }
    }
}
