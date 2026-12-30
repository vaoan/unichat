//! The window's life: it finds what to draw by asking the core, redraws when the core says the list changed (one
//! ask at a time), and tells the core what the person chose, in the order they did it.

use crate::latest::Latest;
use crate::model::{ChatListView, RailView};
use crate::ui::AppWindow;
use crate::wire::{Heard, Wire, callback};
use crate::{drawing, texts};
use serde_json::json;
use std::sync::Arc;
use std::sync::mpsc;

/// Something to do to the window, on its own thread.
pub type Update = Box<dyn FnOnce(&AppWindow) + Send>;

/// How an [`Update`] reaches the window's thread: the event loop's (`upgrade_in_event_loop`), or a test's own.
pub type Deliver = Arc<dyn Fn(Update) + Send + Sync>;

/// The callback id the list's changes come back with.
const LIST_CHANGED: &str = "list";

/// The window, connected: what it heard and what it tells go on threads of their own.
pub struct Running {
    tell: mpsc::Sender<Box<dyn FnOnce() + Send>>,
}

impl Running {
    fn tell(&self, job: impl FnOnce() + Send + 'static) {
        let _ = self.tell.send(Box::new(job));
    }
}

/// Connects `app` to the core through `wire`: its texts, then its events, then the list's changes, then a first
/// drawing. Every drawing reaches `app` through `deliver`.
///
/// # Errors
/// The core couldn't be asked for the texts, or refused the events or the list's changes.
pub fn start(app: &AppWindow, wire: Wire, deliver: Deliver) -> Result<Arc<Running>, String> {
    let words = texts::fetch(&wire)?;
    drawing::texts(app, &words);
    let redraw = Latest::new({
        let (wire, deliver) = (wire.clone(), deliver.clone());
        move || redraw(&wire, &deliver)
    });
    let (tell, told) = mpsc::channel::<Box<dyn FnOnce() + Send>>();
    std::thread::Builder::new()
        .name("unichat-tell".into())
        .spawn(move || told.into_iter().for_each(|job| job()))
        .map_err(|e| e.to_string())?;
    let running = Arc::new(Running { tell });
    wire.events({
        let (wire, redraw, running, deliver) = (wire.clone(), redraw.clone(), running.clone(), deliver.clone());
        move |heard| match heard {
            Heard::Callback { id, .. } if id == LIST_CHANGED => redraw.poke(),
            Heard::Callback { .. } => {}
            // Signed in or out: the list's callback went with the roles; heard again, and drawn again.
            Heard::Roles => {
                let (wire, redraw) = (wire.clone(), redraw.clone());
                running.tell(move || {
                    if let Err(e) = listen(&wire) {
                        eprintln!("unichat-slint: {e}");
                    }
                    redraw.poke();
                });
            }
            Heard::Ended => deliver(Box::new(|app| app.set_lost(true))),
        }
    })?;
    listen(&wire)?;
    redraw.poke();
    app.on_choose({
        let (wire, running) = (wire.clone(), running.clone());
        move |id| {
            let wire = wire.clone();
            running.tell(move || said(wire.call("chatList", "choose", vec![json!(id.as_str())])));
        }
    });
    app.on_open({
        let running = running.clone();
        move |id| {
            let wire = wire.clone();
            running.tell(move || said(wire.call("chatList", "open", vec![json!(id.as_str())])));
        }
    });
    Ok(running)
}

/// The list's changes, from now on.
fn listen(wire: &Wire) -> Result<(), String> {
    wire.call("chatList", "onChanged", vec![callback(LIST_CHANGED)]).map(|_| ())
}

/// Asks for the rail and the list as they are now, and draws them.
fn redraw(wire: &Wire, deliver: &Deliver) {
    let asked = wire.call("chatList", "rail", vec![]).and_then(|rail| {
        let list = wire.call("chatList", "view", vec![])?;
        let rail: RailView = serde_json::from_value(rail).map_err(|e| format!("chatList.rail: {e}"))?;
        let list: ChatListView = serde_json::from_value(list).map_err(|e| format!("chatList.view: {e}"))?;
        Ok((rail, list))
    });
    match asked {
        Ok((rail, list)) => deliver(Box::new(move |app| {
            drawing::rail(app, &rail);
            drawing::list(app, &list);
        })),
        Err(e) => eprintln!("unichat-slint: {e}"),
    }
}

/// A choice told: what failed is said where the person runs it (the bars' toasts come in a later step).
fn said(answer: Result<serde_json::Value, String>) {
    if let Err(e) = answer {
        eprintln!("unichat-slint: {e}");
    }
}
