//! A change heard is asked about one call at a time (`docs/PROTOCOL.md`, "Callbacks"; the web window's `latest`):
//! poked while an ask is on its way, it asks once more when that one ends, however many pokes came meanwhile. A burst
//! of changes costs the core two answers, not one each, and the last answer drawn was asked after the last change.

use std::sync::{Arc, Mutex, PoisonError};

#[derive(Default)]
struct State {
    running: bool,
    again: bool,
}

/// `ask`, run on a thread of its own, one at a time.
#[derive(Clone)]
pub struct Latest {
    state: Arc<Mutex<State>>,
    ask: Arc<dyn Fn() + Send + Sync>,
}

impl Latest {
    #[must_use]
    pub fn new(ask: impl Fn() + Send + Sync + 'static) -> Self {
        Self { state: Arc::default(), ask: Arc::new(ask) }
    }

    /// Asks now, or once more after the ask on its way.
    pub fn poke(&self) {
        {
            let mut s = self.state.lock().unwrap_or_else(PoisonError::into_inner);
            if s.running {
                s.again = true;
                return;
            }
            s.running = true;
        }
        let me = self.clone();
        let started = std::thread::Builder::new().name("unichat-latest".into()).spawn(move || me.run());
        if started.is_err() {
            self.state.lock().unwrap_or_else(PoisonError::into_inner).running = false;
        }
    }

    fn run(&self) {
        loop {
            (self.ask)();
            let mut s = self.state.lock().unwrap_or_else(PoisonError::into_inner);
            if !s.again {
                s.running = false;
                return;
            }
            s.again = false;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::sync::mpsc;
    use std::time::Duration;

    #[test]
    fn pokes_while_asking_cost_one_more_ask_not_one_each() {
        let asked = Arc::new(AtomicUsize::new(0));
        let (go_on, wait) = mpsc::channel::<()>();
        let wait = Mutex::new(wait);
        let (began, beginning) = mpsc::channel::<()>();
        let counted = asked.clone();
        let latest = Latest::new(move || {
            counted.fetch_add(1, Ordering::SeqCst);
            began.send(()).unwrap();
            wait.lock().unwrap().recv_timeout(Duration::from_secs(10)).unwrap();
        });
        latest.poke();
        beginning.recv_timeout(Duration::from_secs(10)).unwrap();
        for _ in 0..5 {
            latest.poke();
        }
        go_on.send(()).unwrap();
        beginning.recv_timeout(Duration::from_secs(10)).unwrap();
        go_on.send(()).unwrap();
        assert!(beginning.recv_timeout(Duration::from_millis(300)).is_err(), "no third ask");
        assert_eq!(asked.load(Ordering::SeqCst), 2);
    }

    #[test]
    fn a_poke_after_the_ask_ended_asks_again() {
        let (asked, heard) = mpsc::channel::<()>();
        let asked = Mutex::new(asked);
        let latest = Latest::new(move || asked.lock().unwrap().send(()).unwrap());
        latest.poke();
        heard.recv_timeout(Duration::from_secs(10)).unwrap();
        // The thread may still be leaving: poke until a second ask is heard.
        let deadline = std::time::Instant::now() + Duration::from_secs(10);
        loop {
            latest.poke();
            if heard.recv_timeout(Duration::from_millis(50)).is_ok() {
                break;
            }
            assert!(std::time::Instant::now() < deadline, "asked again");
        }
    }
}
