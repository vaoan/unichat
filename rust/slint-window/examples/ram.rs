//! `cargo run --release --example ram -- <data dir> [seconds]`: the window connected to the core running for that
//! folder, drawn on Slint's testing backend (headless: nothing on the screen), kept alive for a while (30 s unless
//! told) so its memory can be measured (`top -l 1 -stats command,mem`). The testing backend keeps no frame buffer:
//! a window on the screen adds its own (the software renderer's, width × height × 4 bytes).

use slint::{ComponentHandle, Model};
use std::path::Path;
use std::sync::{Arc, mpsc};
use std::time::{Duration, Instant};
use unichat_slint::ui::AppWindow;
use unichat_slint::window::{self, Update};
use unichat_slint::{link, wire::Wire};

fn main() -> Result<(), String> {
    let args: Vec<String> = std::env::args().collect();
    let dir = args.get(1).ok_or("usage: ram <data dir> [seconds]")?;
    let seconds = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(30);
    i_slint_backend_testing::init_no_event_loop();
    let wire = Wire::new(&link::find(Path::new(dir))?, "slint-ram")?;
    let app = AppWindow::new().map_err(|e| e.to_string())?;
    app.show().map_err(|e| e.to_string())?;
    app.window().set_size(slint::LogicalSize::new(900.0, 640.0));
    let (tx, updates) = mpsc::channel::<Update>();
    let _running = window::start(&app, wire, Arc::new(move |u| drop(tx.send(u))))?;
    println!("pid {}", std::process::id());
    let end = Instant::now() + Duration::from_secs(seconds);
    while Instant::now() < end {
        if let Ok(u) = updates.recv_timeout(Duration::from_millis(100)) {
            u(&app);
            i_slint_backend_testing::mock_elapsed_time(Duration::ZERO);
            println!("drawn: {} rows", app.get_rows().row_count());
        }
    }
    Ok(())
}
