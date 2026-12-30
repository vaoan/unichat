//! The window against a real core: the Java core serving the demo (`MockChatService`), started by `SlintWindowTest`
//! (`./mvnw test -Dtest=SlintWindowTest -Dunichat.slintWindow=true`), which runs these with `--ignored`. Each test is
//! a window of its own (its own id, so its own place in the core).

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use slint::{ComponentHandle, Model};

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn it_finds_the_core_through_its_link_and_draws_the_rail_and_the_list_it_gives() {
    let w = common::show("slint-test-draws");
    let rail = w.rail();
    let list = w.list();
    assert!(!list.rows.is_empty(), "the demo has chats");
    let mut wanted: Vec<String> =
        rail.places.iter().chain(&rail.networks).chain(&rail.below).map(|b| b.a11y.clone()).collect();
    wanted.push(rail.add_account.a11y.clone());
    wanted.push(rail.settings.a11y.clone());
    let buttons = w.buttons();
    assert_eq!(buttons[..wanted.len()], wanted[..], "the rail first, in the core's order");
    let rows: Vec<String> = list.rows.iter().map(|r| r.a11y.clone()).collect();
    assert!(buttons.ends_with(&rows), "the rows last, in the core's order: {buttons:?}");
    assert_eq!(w.app.get_list_title(), list.title.as_str());
    let active = rail.places.iter().find(|b| b.active).expect("the inbox is where a new window is");
    assert_eq!(w.button(&active.a11y).accessible_checked(), Some(true));
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn its_words_are_the_cores() {
    let w = common::show("slint-test-texts");
    let texts = w.app.global::<unichat_slint::ui::Texts>();
    assert_eq!(texts.get_title(), w.text("window.title"));
    assert_eq!(texts.get_rail(), w.text("web.views"));
    assert_eq!(texts.get_chats(), w.text("web.chats"));
    assert_eq!(texts.get_new_chat(), w.text("chatList.newChat"));
    assert_eq!(texts.get_lost(), w.text("web.lost"));
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_rail_button_chosen_is_told_to_the_core_and_the_window_draws_what_the_core_says_then() {
    let w = common::show("slint-test-choose");
    let archived =
        w.rail().below.into_iter().find(|b| b.id == "view:ARCHIVED").expect("the archive below the networks");
    let before = w.app.get_list_title();
    w.button(&archived.a11y).invoke_accessible_default_action();
    w.until("the archive chosen in the core", |s| s.rail().below.iter().any(|b| b.id == "view:ARCHIVED" && b.active));
    let title = w.list().title;
    assert_ne!(title.as_str(), before.as_str(), "the list the archive shows");
    w.until("the window redrawn as the core told", |s| {
        s.app.get_list_title() == title && s.app.get_rail_below().iter().any(|b| b.id == "view:ARCHIVED" && b.active)
    });
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_row_opened_is_told_to_the_core_and_drawn_open() {
    let w = common::show("slint-test-open");
    let row = w.list().rows.into_iter().nth(1).expect("two chats in the demo");
    w.button(&row.a11y).invoke_accessible_default_action();
    w.until("the chat open in the core", |s| s.list().rows.iter().any(|r| r.id == row.id && r.current));
    w.until("the row drawn open", |s| s.app.get_rows().iter().any(|r| r.id == row.id && r.current));
}

#[test]
#[ignore = "needs a running core: SlintWindowTest runs it"]
fn a_filter_chosen_is_told_to_the_core() {
    let w = common::show("slint-test-filter");
    let filter = w.list().filters.into_iter().find(|f| !f.on).expect("a filter not on");
    w.button(&filter.a11y).invoke_accessible_default_action();
    w.until("the filter on in the core", |s| s.list().filters.iter().any(|f| f.id == filter.id && f.on));
    w.until("the filter drawn on", |s| s.app.get_filters().iter().any(|f| f.id == filter.id && f.on));
}
