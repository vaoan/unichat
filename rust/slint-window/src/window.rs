//! The window's life: it follows the core's sign-in (`welcome`), finds what to draw by asking the core, redraws when
//! the core says the list changed (one ask at a time), and tells the core what the person chose, in the order they
//! did it. What fails is said in the window, in the core's words.

use crate::latest::Latest;
use crate::model::{ChatListView, RailView};
use crate::ui::AppWindow;
use crate::wire::{Failure, Heard, Wire, callback};
use crate::{drawing, texts};
use serde_json::{Value, json};
use std::sync::Arc;
use std::sync::mpsc;

/// Something to do to the window, on its own thread.
pub type Update = Box<dyn FnOnce(&AppWindow) + Send>;

/// How an [`Update`] reaches the window's thread: the event loop's (`upgrade_in_event_loop`), or a test's own.
pub type Deliver = Arc<dyn Fn(Update) + Send + Sync>;

/// The callback ids the core's news comes back with.
const LIST_CHANGED: &str = "list";
const SIGNED_IN: &str = "signedIn";
const SIGNED_OUT: &str = "signedOut";

/// The window, connected: what it tells the core goes on a thread of its own, one thing after another.
pub struct Running {
    tell: mpsc::Sender<Box<dyn FnOnce() + Send>>,
}

impl Running {
    fn start() -> Result<Arc<Self>, Failure> {
        let (tell, told) = mpsc::channel::<Box<dyn FnOnce() + Send>>();
        std::thread::Builder::new()
            .name("unichat-tell".into())
            .spawn(move || told.into_iter().for_each(|job| job()))
            .map_err(|e| Failure::Wire(e.to_string()))?;
        Ok(Arc::new(Self { tell }))
    }

    fn tell(&self, job: impl FnOnce() + Send + 'static) {
        let _ = self.tell.send(Box::new(job));
    }
}

/// What every part of the window shares: the core, the way to the window, and the words for a failure without any.
#[derive(Clone)]
struct Shared {
    wire: Wire,
    deliver: Deliver,
    lost: String,
}

impl Shared {
    /// A failure said in the window: the core's words, or the connection's when it gave none.
    fn failed(&self, f: &Failure) {
        eprintln!("unichat-slint: {f}");
        let words = f.words().unwrap_or(&self.lost).to_string();
        (self.deliver)(Box::new(move |app| app.set_problem(words.into())));
    }

    /// Tells the core what the person did.
    fn told(&self, answer: Result<Value, Failure>) {
        if let Err(f) = answer {
            self.failed(&f);
        }
    }
}

/// Connects `app` to the core through `wire`: its texts, then its events, then the sign-in's news; signed in, the
/// list's changes and a first drawing. Every drawing reaches `app` through `deliver`.
///
/// # Errors
/// The core couldn't be asked for the texts, or refused the events or the sign-in's news.
pub fn start(app: &AppWindow, wire: Wire, deliver: Deliver) -> Result<Arc<Running>, Failure> {
    let words = texts::fetch(&wire)?;
    drawing::texts(app, &words);
    let shared = Shared { wire, deliver, lost: words.lost };
    let redraw = Latest::new({
        let shared = shared.clone();
        move || redraw(&shared)
    });
    let running = Running::start()?;
    shared.wire.events({
        let (shared, redraw, running) = (shared.clone(), redraw.clone(), running.clone());
        move |heard| match heard {
            Heard::Callback { id, .. } if id == LIST_CHANGED => redraw.poke(),
            Heard::Callback { id, .. } if id == SIGNED_IN => {
                let (shared, redraw) = (shared.clone(), redraw.clone());
                running.tell(move || enter(&shared, &redraw));
            }
            Heard::Callback { id, .. } if id == SIGNED_OUT => (shared.deliver)(Box::new(drawing::signed_out)),
            Heard::Callback { .. } => {}
            Heard::Ended => (shared.deliver)(Box::new(|app| app.set_lost(true))),
        }
    })?;
    shared.wire.call("welcome", "onSignedIn", vec![callback(SIGNED_IN)])?;
    shared.wire.call("welcome", "onSignedOut", vec![callback(SIGNED_OUT)])?;
    if shared.wire.call("welcome", "signedIn", vec![])?.as_bool() == Some(true) {
        enter(&shared, &redraw);
    } else {
        drawing::signed_out(app);
    }
    app.on_choose({
        let (shared, running) = (shared.clone(), running.clone());
        move |id| {
            let shared = shared.clone();
            running.tell(move || shared.told(shared.wire.call("chatList", "choose", vec![json!(id.as_str())])));
        }
    });
    app.on_open({
        let running = running.clone();
        move |id| {
            let shared = shared.clone();
            running.tell(move || shared.told(shared.wire.call("chatList", "open", vec![json!(id.as_str())])));
        }
    });
    Ok(running)
}

/// Signed in: the list's changes from now on (the callback of a session before went with its roles), and a drawing.
fn enter(shared: &Shared, redraw: &Latest) {
    match shared.wire.call("chatList", "onChanged", vec![callback(LIST_CHANGED)]) {
        Ok(_) => {
            (shared.deliver)(Box::new(|app| app.set_signed_out(false)));
            redraw.poke();
        }
        Err(f) => shared.failed(&f),
    }
}

/// Asks for the rail and the list as they are now, and draws them.
fn redraw(shared: &Shared) {
    let asked = shared.wire.call("chatList", "rail", vec![]).and_then(|rail| {
        let list = shared.wire.call("chatList", "view", vec![])?;
        let read = |what: &str, e: serde_json::Error| Failure::Wire(format!("{what}: {e}"));
        let rail: RailView = serde_json::from_value(rail).map_err(|e| read("chatList.rail", e))?;
        let list: ChatListView = serde_json::from_value(list).map_err(|e| read("chatList.view", e))?;
        Ok((rail, list))
    });
    match asked {
        Ok((rail, list)) => (shared.deliver)(Box::new(move |app| {
            app.set_problem("".into());
            drawing::rail(app, &rail);
            drawing::list(app, &list);
        })),
        Err(f) => shared.failed(&f),
    }
}
