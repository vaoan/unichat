//! The window draws what it's given and tells what was pressed, headless on Slint's testing backend: each part of the
//! rail and the list, reached by a screen reader, the mouse and the keyboard. No core here: the views are the
//! contract's shapes, written by the test (`core.rs` speaks to a real core).

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use common::{button, key, labels, says};
use i_slint_backend_testing::{AccessibleRole, ElementHandle, ElementQuery};
use serde_json::{Value, json};
use slint::ComponentHandle;
use slint::platform::{Key, PointerEventButton};
use std::cell::RefCell;
use std::rc::Rc;
use unichat_slint::drawing;
use unichat_slint::model::{ChatListView, RailView};
use unichat_slint::texts::Texts;
use unichat_slint::ui::{self, AppWindow};

struct Drawn {
    app: AppWindow,
    told: Rc<RefCell<Vec<String>>>,
}

fn drawn() -> Drawn {
    drawn_in(2000.0)
}

fn drawn_in(height: f32) -> Drawn {
    let app = common::window(height);
    let told = Rc::new(RefCell::new(Vec::new()));
    let t = told.clone();
    app.on_choose(move |id| t.borrow_mut().push(format!("choose {id}")));
    let t = told.clone();
    app.on_open(move |id| t.borrow_mut().push(format!("open {id}")));
    drawing::texts(&app, &words());
    Drawn { app, told }
}

fn words() -> Texts {
    Texts {
        title: "Unichat".into(),
        rail: "Lists".into(),
        chats: "Chats".into(),
        filters: "Filters".into(),
        accounts: "Accounts".into(),
        new_chat: "New chat".into(),
        recover: "Recover from the cloud".into(),
        lost: "The connection to Unichat was lost".into(),
        welcome: "Welcome to Unichat".into(),
    }
}

fn rail_button(id: &str, a11y: &str, active: bool) -> Value {
    json!({"id": id, "label": id, "network": null, "active": active, "unread": 0, "badge": "", "a11y": a11y,
           "mark": "NONE", "ring": -1.0})
}

fn rail() -> RailView {
    let mut broken = rail_button("network:TELEGRAM", "Telegram, 3 unread, signed out", false);
    broken["mark"] = json!("BROKEN");
    broken["badge"] = json!("3");
    serde_json::from_value(json!({
        "places": [rail_button("rail:inbox", "Inbox", true), rail_button("view:FOLDERS", "Folders", false)],
        "networks": [broken],
        "below": [rail_button("view:ARCHIVED", "Archived", false)],
        "addAccount": rail_button("addAccount", "Add an account", false),
        "settings": rail_button("settings", "Settings", false),
    }))
    .unwrap()
}

fn picture() -> Value {
    json!({"initials": "AN", "color": "#E5484D", "url": null, "network": null, "networkBadge": null})
}

fn row(id: &str, a11y: &str) -> Value {
    json!({"id": id, "kind": "CHAT", "title": id, "picture": picture(), "account": {"shortName": "W", "name": "Work",
           "color": "#0090FF"}, "stamp": "10:30", "preview": "hola", "typing": false, "unread": true,
           "marks": {"reminder": false, "muted": false, "pinned": false}, "badge": {"text": "2", "dot": false,
           "muted": false}, "current": false, "a11y": a11y})
}

fn list(more: Value) -> ChatListView {
    let mut v = json!({
        "title": "Inbox", "offersNewChat": true,
        "filters": [{"id": "view:INBOX", "label": "All", "on": true, "a11y": "All chats"},
                    {"id": "view:UNREAD", "label": "Unread", "on": false, "a11y": "Unread chats"}],
        "accounts": [{"id": "account:", "label": "All", "on": true, "a11y": "Every account"}],
        "favorites": [{"rowId": "!fav", "kind": "CHAT", "name": "Ana", "whole": "Ana Díaz", "picture": picture(),
                       "unread": false, "current": false, "a11y": "Ana Díaz, favorite", "moreA11y": "More"}],
        "header": null,
        "rows": [row("!a", "Ana, 2 unread, hola"), row("!b", "Bea, hola")],
        "empty": "No chats here", "offersRecover": false,
    });
    if let (Value::Object(base), Value::Object(more)) = (&mut v, more) {
        base.extend(more);
    }
    serde_json::from_value(v).unwrap()
}

impl Drawn {
    fn told(&self) -> Vec<String> {
        self.told.borrow_mut().drain(..).collect()
    }
}

#[test]
fn the_rail_is_drawn_in_the_cores_order_and_each_button_tells_its_id() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    let labels = labels(&d.app);
    let wanted = ["Inbox", "Folders", "Telegram, 3 unread, signed out", "Archived", "Add an account", "Settings"];
    assert_eq!(labels, wanted);
    assert_eq!(button(&d.app, "Inbox").accessible_checked(), Some(true), "where the window is");
    assert_eq!(button(&d.app, "Folders").accessible_checked(), Some(false));
    for label in wanted {
        button(&d.app, label).invoke_accessible_default_action();
    }
    let ids = ["rail:inbox", "view:FOLDERS", "network:TELEGRAM", "view:ARCHIVED", "addAccount", "settings"];
    assert_eq!(d.told(), ids.map(|id| format!("choose {id}")));
}

#[test]
fn the_list_draws_its_title_choices_favorites_and_rows_and_tells_each() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    assert!(says(&d.app, "Inbox"), "its title");
    let wanted = [
        "New chat",
        "All chats",
        "Unread chats",
        "Every account",
        "Ana Díaz, favorite",
        "Ana, 2 unread, hola",
        "Bea, hola",
    ];
    assert_eq!(labels(&d.app), wanted);
    assert_eq!(button(&d.app, "All chats").accessible_checked(), Some(true), "the filter on");
    assert_eq!(button(&d.app, "Unread chats").accessible_checked(), Some(false));
    for label in wanted {
        button(&d.app, label).invoke_accessible_default_action();
    }
    assert_eq!(
        d.told(),
        [
            "choose newChat",
            "choose view:INBOX",
            "choose view:UNREAD",
            "choose account:",
            "open !fav",
            "open !a",
            "open !b"
        ]
    );
}

#[test]
fn a_list_without_new_chat_offers_none() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({"offersNewChat": false})));
    assert!(!labels(&d.app).contains(&"New chat".to_string()));
}

#[test]
fn a_header_is_drawn_with_its_back_button() {
    let d = drawn();
    drawing::list(
        &d.app,
        &list(json!({"header": {"title": "Rust server", "back": "Back to the servers", "actions": []}})),
    );
    assert!(says(&d.app, "Rust server"));
    button(&d.app, "Back to the servers").invoke_accessible_default_action();
    assert_eq!(d.told(), ["choose back"]);
}

#[test]
fn an_empty_list_says_the_cores_words_and_offers_recovering_only_when_told() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({"rows": [], "offersRecover": false})));
    assert!(says(&d.app, "No chats here"));
    assert!(!labels(&d.app).contains(&"Recover from the cloud".to_string()));
    drawing::list(&d.app, &list(json!({"rows": [], "offersRecover": true})));
    button(&d.app, "Recover from the cloud").invoke_accessible_default_action();
    assert_eq!(d.told(), ["choose recover"]);
}

#[test]
fn the_keyboard_reaches_each_button_with_tab_and_presses_it_with_space_or_enter() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    key(&d.app, Key::Tab);
    key(&d.app, " ");
    key(&d.app, Key::Tab);
    key(&d.app, Key::Return);
    key(&d.app, Key::Tab);
    key(&d.app, "x");
    assert_eq!(d.told(), ["choose rail:inbox", "choose view:FOLDERS"], "another key presses nothing");
    key(&d.app, Key::Backtab);
    key(&d.app, " ");
    assert_eq!(d.told(), ["choose view:FOLDERS"], "Shift+Tab goes back");
}

#[test]
fn a_click_presses_a_row_and_a_choice() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    button(&d.app, "Bea, hola").mock_single_click(PointerEventButton::Left);
    button(&d.app, "Unread chats").mock_single_click(PointerEventButton::Left);
    assert_eq!(d.told(), ["open !b", "choose view:UNREAD"]);
}

#[test]
fn a_rows_parts_are_the_cores() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    let rows: Vec<ui::RowItem> = slint::Model::iter(&d.app.get_rows()).collect();
    assert_eq!(rows[0].title, "!a");
    assert_eq!(rows[0].account, "W");
    assert_eq!(rows[0].stamp, "10:30");
    assert_eq!(rows[0].preview, "hola");
    assert_eq!(rows[0].badge, "2");
    assert_eq!(rows[0].initials, "AN");
    assert_eq!(rows[0].color, slint::Color::from_rgb_u8(0xE5, 0x48, 0x4D));
}

#[test]
fn the_windows_own_words_are_the_cores() {
    let d = drawn();
    assert_eq!(d.app.global::<ui::Texts>().get_title(), "Unichat");
    let groups = ElementQuery::from_root(&d.app).match_accessible_role(AccessibleRole::Groupbox).find_all();
    let names: Vec<String> = groups.iter().filter_map(ElementHandle::accessible_label).map(|l| l.to_string()).collect();
    for name in ["Lists", "Chats", "Filters", "Accounts"] {
        assert!(names.contains(&name.to_string()), "{name} in {names:?}");
    }
}

#[test]
fn the_connection_lost_is_said_in_the_cores_words() {
    let d = drawn();
    assert!(!says(&d.app, "The connection to Unichat was lost"));
    d.app.set_lost(true);
    assert!(says(&d.app, "The connection to Unichat was lost"));
}

#[test]
fn the_keyboard_reaches_the_lists_choices_favorites_and_rows() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    let told = [
        "choose newChat",
        "choose view:INBOX",
        "choose view:UNREAD",
        "choose account:",
        "open !fav",
        "open !a",
        "open !b",
    ];
    for (at, wanted) in told.iter().enumerate() {
        key(&d.app, Key::Tab);
        key(&d.app, if at % 2 == 0 { " ".into() } else { slint::SharedString::from(Key::Return) });
        assert_eq!(d.told(), [*wanted]);
    }
}

#[test]
fn a_list_drawn_again_keeps_the_focus_where_it_was() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    for _ in 0..4 {
        key(&d.app, Key::Tab); // to "Archived"
    }
    key(&d.app, " ");
    assert_eq!(d.told(), ["choose view:ARCHIVED"]);
    // The core says the archive is where the window is now: the rail drawn again, its buttons' words changed.
    let mut moved = rail();
    moved.places[0].active = false;
    moved.below[0].active = true;
    moved.below[0].a11y = "Archived, where you are".into();
    drawing::rail(&d.app, &moved);
    key(&d.app, " ");
    assert_eq!(d.told(), ["choose view:ARCHIVED"], "the same button has the focus");
    assert_eq!(button(&d.app, "Archived, where you are").accessible_checked(), Some(true));
}

#[test]
fn rows_past_the_windows_foot_are_reached_by_the_keyboard() {
    let d = drawn_in(400.0);
    let rows: Vec<Value> = (0..40).map(|i| row(&format!("!r{i}"), &format!("Chat {i}"))).collect();
    drawing::list(
        &d.app,
        &list(json!({"offersNewChat": false, "filters": [], "accounts": [], "favorites": [],
                                        "rows": rows})),
    );
    for _ in 0..30 {
        key(&d.app, Key::Tab);
    }
    key(&d.app, " ");
    assert_eq!(d.told(), ["open !r29"]);
}

#[test]
fn signed_out_nothing_of_a_session_is_drawn_and_the_cores_welcome_is() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    drawing::list(&d.app, &list(json!({})));
    drawing::signed_out(&d.app);
    assert!(says(&d.app, "Welcome to Unichat"));
    assert!(labels(&d.app).is_empty(), "{:?}", labels(&d.app));
    d.app.set_signed_out(false);
    assert!(labels(&d.app).is_empty(), "the session before isn't kept: {:?}", labels(&d.app));
}

#[test]
fn what_failed_is_said_in_the_cores_words() {
    let d = drawn();
    assert!(!says(&d.app, "not offered now"));
    d.app.set_problem("not offered now".into());
    assert!(says(&d.app, "not offered now"));
}
