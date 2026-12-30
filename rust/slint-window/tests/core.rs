//! The window against a real core: the Java core serving the demo (`MockChatService`), started by `SlintWindowTest`
//! (`./mvnw test -Dtest=SlintWindowTest -Dunichat.slintWindow=true`), which runs these with `--ignored`. Each test is
//! a window of its own (its own id, so its own place in the core). The demo changes as they run (a message every
//! 40 s, a chat read by another test), so what's drawn is compared with what the core says until both agree.

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use common::{Shown, button, labels};
use slint::{ComponentHandle, Model};

/// What the core's rail and list say a screen reader should hear, in order.
fn told(s: &Shown) -> Vec<String> {
    let (rail, list) = (s.rail(), s.list());
    let mut all: Vec<String> =
        rail.places.iter().chain(&rail.networks).chain(&rail.below).map(|b| b.a11y.clone()).collect();
    all.extend([rail.add_account.a11y, rail.settings.a11y]);
    if list.offers_new_chat {
        all.push(s.text("chatList.newChat"));
    }
    all.extend(list.filters.into_iter().chain(list.accounts).map(|c| c.a11y));
    all.extend(list.favorites.into_iter().map(|t| t.a11y));
    all.extend(list.rows.into_iter().map(|r| r.a11y));
    all
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn it_finds_the_core_through_its_link_and_draws_the_rail_and_the_list_it_gives() {
    let w = common::show("slint-test-draws");
    assert!(!w.list().rows.is_empty(), "the demo has chats");
    w.until("every button the core gives, in its order", |s| labels(&s.app) == told(s));
    w.until("the list's title", |s| s.app.get_list_title() == s.list().title.as_str());
    let active = w.app.get_rail_places().iter().find(|b| b.active).expect("a new window is in the inbox");
    assert_eq!(button(&w.app, &active.a11y).accessible_checked(), Some(true));
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn its_words_are_the_cores() {
    let w = common::show("slint-test-texts");
    let t = w.app.global::<unichat_slint::ui::Texts>();
    let drawn = [
        t.get_title(),
        t.get_rail(),
        t.get_chats(),
        t.get_filters(),
        t.get_accounts(),
        t.get_new_chat(),
        t.get_recover(),
        t.get_lost(),
        t.get_welcome(),
    ];
    for (key, shown) in unichat_slint::texts::KEYS.iter().zip(drawn) {
        let words = w.text(key);
        assert_ne!(words, *key, "the core has {key}");
        assert_eq!(shown, words.as_str(), "{key}");
    }
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_rail_button_chosen_is_told_to_the_core_and_the_window_draws_what_the_core_says_then() {
    let w = common::show("slint-test-choose");
    let archived = w.app.get_rail_below().iter().find(|b| b.id == "view:ARCHIVED").expect("the archive");
    let before = w.app.get_list_title();
    button(&w.app, &archived.a11y).invoke_accessible_default_action();
    w.until("the archive chosen in the core", |s| s.rail().below.iter().any(|b| b.id == "view:ARCHIVED" && b.active));
    let title = w.list().title;
    assert_ne!(title.as_str(), before.as_str(), "the list the archive shows");
    w.until("the window redrawn as the core told", |s| {
        s.app.get_list_title() == title.as_str()
            && s.app.get_rail_below().iter().any(|b| b.id == "view:ARCHIVED" && b.active)
    });
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_row_opened_is_told_to_the_core_and_drawn_open() {
    let w = common::show("slint-test-open");
    let row = w.app.get_rows().row_data(1).expect("two chats in the demo");
    button(&w.app, &row.a11y).invoke_accessible_default_action();
    w.until("the chat open in the core", |s| s.list().rows.iter().any(|r| r.id == row.id.as_str() && r.current));
    w.until("the row drawn open", |s| s.app.get_rows().iter().any(|r| r.id == row.id && r.current));
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_filter_chosen_is_told_to_the_core() {
    let w = common::show("slint-test-filter");
    let filter = w.app.get_filters().iter().find(|f| !f.on).expect("a filter not on");
    button(&w.app, &filter.a11y).invoke_accessible_default_action();
    w.until("the filter on in the core", |s| s.list().filters.iter().any(|f| f.id == filter.id.as_str() && f.on));
    w.until("the filter drawn on", |s| s.app.get_filters().iter().any(|f| f.id == filter.id && f.on));
}
