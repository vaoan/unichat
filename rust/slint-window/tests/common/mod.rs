//! What the window's tests share: looking at the window as a screen reader does and pressing keys, all on Slint's
//! testing backend (headless: never the person's screen); and a window connected to a real core, the Java core
//! serving the demo, which `SlintWindowTest` starts and names in `UNICHAT_TEST_DATA` (its data folder).

// Each test program uses a part of these.
#![allow(dead_code)]

use i_slint_backend_testing::{AccessibleRole, ElementHandle, ElementQuery};
use serde_json::Value;
use slint::ComponentHandle;
use slint::platform::WindowEvent;
use std::sync::{Arc, mpsc};
use std::time::{Duration, Instant};
use unichat_slint::ui::AppWindow;
use unichat_slint::window::{self, Running, Update};
use unichat_slint::wire::Wire;
use unichat_slint::{link, model};

/// How long anything is waited for; a wait that runs out says what it waited for.
pub const DEADLINE: Duration = Duration::from_secs(30);

/// A window on the testing backend, `height` tall: the list makes only the rows that fit.
pub fn window(height: f32) -> AppWindow {
    thread_local!(static BACKEND: std::cell::Cell<bool> = const { std::cell::Cell::new(false) });
    if !BACKEND.replace(true) {
        i_slint_backend_testing::init_no_event_loop(); // once a thread: the backend is the thread's
    }
    let app = AppWindow::new().unwrap();
    app.show().unwrap();
    app.window().set_size(slint::LogicalSize::new(900.0, height));
    app
}

/// What was drawn made: the list makes its rows as it lays them out, which a look at the tree alone doesn't do.
pub fn settle() {
    i_slint_backend_testing::mock_elapsed_time(Duration::ZERO);
}

/// The buttons a screen reader finds, in the window's order.
pub fn buttons(app: &AppWindow) -> Vec<ElementHandle> {
    settle();
    ElementQuery::from_root(app).match_accessible_role(AccessibleRole::Button).find_all()
}

/// What each button says to a screen reader, in the window's order.
pub fn labels(app: &AppWindow) -> Vec<String> {
    buttons(app).iter().filter_map(ElementHandle::accessible_label).map(|l| l.to_string()).collect()
}

/// The one button a screen reader hears as `label`.
pub fn button(app: &AppWindow, label: &str) -> ElementHandle {
    let found: Vec<_> = buttons(app).into_iter().filter(|b| b.accessible_label().as_deref() == Some(label)).collect();
    assert_eq!(found.len(), 1, "one button says {label:?}: {:?}", labels(app));
    found.into_iter().next().unwrap()
}

/// Whether anything says `text` to a screen reader.
pub fn says(app: &AppWindow, text: &str) -> bool {
    settle();
    ElementHandle::find_by_accessible_label(app, text).next().is_some()
}

/// A key pressed and let go, as the keyboard gives it.
pub fn key(app: &AppWindow, text: impl Into<slint::SharedString>) {
    let text = text.into();
    app.window().dispatch_event(WindowEvent::KeyPressed { text: text.clone() });
    app.window().dispatch_event(WindowEvent::KeyReleased { text });
}

/// The window connected to a core, with what reaches it from its threads.
pub struct Shown {
    pub app: AppWindow,
    /// The core as this window speaks to it, to ask what it should show.
    pub core: Wire,
    updates: mpsc::Receiver<Update>,
    _running: Arc<Running>,
}

/// `app` connected to the core at `link` as the window `id`.
pub fn connect(app: AppWindow, link: &link::Link, id: &str) -> Result<Shown, unichat_slint::wire::Failure> {
    let core = Wire::new(link, id)?;
    let (tx, updates) = mpsc::channel::<Update>();
    let running = window::start(&app, core.clone(), Arc::new(move |u| drop(tx.send(u))))?;
    Ok(Shown { app, core, updates, _running: running })
}

/// The window `id` (one of this test's own: the core keeps a place per window) on the running core, drawn once.
pub fn show(id: &str) -> Shown {
    let data: std::path::PathBuf = std::env::var_os("UNICHAT_TEST_DATA")
        .map(Into::into)
        .expect("UNICHAT_TEST_DATA names the running core's data folder: SlintWindowTest runs these");
    // Tall enough for every row of the demo.
    let shown = connect(window(4000.0), &link::find(&data).expect("the core's link"), id).unwrap();
    shown.until("the first drawing", |s| !s.app.get_list_title().is_empty());
    shown
}

impl Shown {
    /// Draws what reached the window until `done`, or fails after the deadline naming `what`.
    pub fn until(&self, what: &str, done: impl Fn(&Self) -> bool) {
        let end = Instant::now() + DEADLINE;
        loop {
            while let Ok(u) = self.updates.try_recv() {
                u(&self.app);
            }
            settle();
            if done(self) {
                return;
            }
            assert!(Instant::now() < end, "waited {DEADLINE:?} for {what}");
            if let Ok(u) = self.updates.recv_timeout(Duration::from_millis(50)) {
                u(&self.app);
            }
        }
    }

    pub fn rail(&self) -> model::RailView {
        serde_json::from_value(self.core.call("chatList", "rail", vec![]).unwrap()).unwrap()
    }

    pub fn list(&self) -> model::ChatListView {
        serde_json::from_value(self.core.call("chatList", "view", vec![]).unwrap()).unwrap()
    }

    pub fn text(&self, key: &str) -> String {
        match self.core.call("texts", "text", vec![Value::from(key)]).unwrap() {
            Value::String(s) => s,
            other => panic!("{key}: {other}"),
        }
    }
}
