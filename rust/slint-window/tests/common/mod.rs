//! A Slint window on the testing backend (headless: never the person's screen), connected to a real core: the Java
//! core serving the demo, which `SlintWindowTest` starts and names in `UNICHAT_TEST_DATA` (its data folder).

use i_slint_backend_testing::ElementHandle;
use serde_json::Value;
use slint::ComponentHandle;
use std::sync::{Arc, mpsc};
use std::time::{Duration, Instant};
use unichat_slint::ui::AppWindow;
use unichat_slint::window::{self, Running, Update};
use unichat_slint::wire::Wire;
use unichat_slint::{link, model};

/// How long anything is waited for; a wait that runs out says what it waited for.
const DEADLINE: Duration = Duration::from_secs(30);

pub struct Shown {
    pub app: AppWindow,
    /// The core as this window speaks to it, to ask what it should show.
    pub core: Wire,
    updates: mpsc::Receiver<Update>,
    _running: Arc<Running>,
}

fn data() -> std::path::PathBuf {
    std::env::var_os("UNICHAT_TEST_DATA")
        .map(Into::into)
        .expect("UNICHAT_TEST_DATA names the running core's data folder: SlintWindowTest runs these")
}

/// The window `window` (an id of this test's own: the core keeps a place per window), drawn once.
pub fn show(window: &str) -> Shown {
    i_slint_backend_testing::init_no_event_loop();
    let link = link::find(&data()).expect("the core's link");
    let core = Wire::new(&link, window).unwrap();
    let app = AppWindow::new().unwrap();
    app.show().unwrap();
    // Tall enough for every row of the demo: the list only makes the rows it shows.
    app.window().set_size(slint::LogicalSize::new(900.0, 4000.0));
    let (tx, updates) = mpsc::channel::<Update>();
    let running = window::start(&app, core.clone(), Arc::new(move |u| drop(tx.send(u)))).unwrap();
    let shown = Shown { app, core, updates, _running: running };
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
            // What was drawn made: the list makes its rows as it lays them out.
            i_slint_backend_testing::mock_elapsed_time(Duration::ZERO);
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

    /// The one button a screen reader hears as `label`.
    pub fn button(&self, label: &str) -> ElementHandle {
        i_slint_backend_testing::mock_elapsed_time(Duration::ZERO);
        let found: Vec<_> = i_slint_backend_testing::ElementQuery::from_root(&self.app)
            .match_accessible_role(i_slint_backend_testing::AccessibleRole::Button)
            .match_accessible_label(label)
            .find_all();
        assert_eq!(found.len(), 1, "one button says {label:?}");
        found.into_iter().next().unwrap()
    }

    /// The buttons a screen reader hears, in the window's order.
    pub fn buttons(&self) -> Vec<String> {
        i_slint_backend_testing::mock_elapsed_time(Duration::ZERO);
        i_slint_backend_testing::ElementQuery::from_root(&self.app)
            .match_accessible_role(i_slint_backend_testing::AccessibleRole::Button)
            .find_all()
            .iter()
            .filter_map(ElementHandle::accessible_label)
            .map(|l| l.to_string())
            .collect()
    }
}
