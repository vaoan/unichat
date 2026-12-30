//! The window draws what it's given and tells what was pressed, headless on Slint's testing backend: each part of the
//! rail and the list, reached by a screen reader, the mouse and the keyboard. No core here: the views are the
//! contract's shapes, written by the test (`core.rs` speaks to a real core).

// A test program: a step that fails is the test failing, said where it happened.
#![allow(clippy::unwrap_used, clippy::expect_used)]

use i_slint_backend_testing::{AccessibleRole, ElementHandle, ElementQuery};
use serde_json::{Value, json};
use slint::ComponentHandle;
use slint::platform::{Key, PointerEventButton, WindowEvent};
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
    i_slint_backend_testing::init_no_event_loop();
    let app = AppWindow::new().unwrap();
    app.show().unwrap();
    app.window().set_size(slint::LogicalSize::new(900.0, 2000.0));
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
    }
}

fn button(id: &str, a11y: &str, active: bool) -> Value {
    json!({"id": id, "label": id, "network": null, "active": active, "unread": 0, "badge": "", "a11y": a11y,
           "mark": "NONE", "ring": -1.0})
}

fn rail() -> RailView {
    let mut broken = button("network:TELEGRAM", "Telegram, 3 unread, signed out", false);
    broken["mark"] = json!("BROKEN");
    broken["badge"] = json!("3");
    serde_json::from_value(json!({
        "places": [button("rail:inbox", "Inbox", true), button("view:FOLDERS", "Folders", false)],
        "networks": [broken],
        "below": [button("view:ARCHIVED", "Archived", false)],
        "addAccount": button("addAccount", "Add an account", false),
        "settings": button("settings", "Settings", false),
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

/// What was drawn made: the list makes its rows as it lays them out, which a look at the tree alone doesn't do.
fn settle() {
    i_slint_backend_testing::mock_elapsed_time(std::time::Duration::ZERO);
}

impl Drawn {
    fn buttons(&self) -> Vec<ElementHandle> {
        settle();
        ElementQuery::from_root(&self.app).match_accessible_role(AccessibleRole::Button).find_all()
    }

    fn labels(&self) -> Vec<String> {
        self.buttons().iter().filter_map(ElementHandle::accessible_label).map(|l| l.to_string()).collect()
    }

    fn button(&self, label: &str) -> ElementHandle {
        let found: Vec<_> =
            self.buttons().into_iter().filter(|b| b.accessible_label().as_deref() == Some(label)).collect();
        assert_eq!(found.len(), 1, "one button says {label:?}: {:?}", self.labels());
        found.into_iter().next().unwrap()
    }

    fn says(&self, text: &str) -> bool {
        settle();
        ElementHandle::find_by_accessible_label(&self.app, text).next().is_some()
    }

    fn told(&self) -> Vec<String> {
        self.told.borrow_mut().drain(..).collect()
    }

    fn key(&self, text: impl Into<slint::SharedString>) {
        let text = text.into();
        self.app.window().dispatch_event(WindowEvent::KeyPressed { text: text.clone() });
        self.app.window().dispatch_event(WindowEvent::KeyReleased { text });
    }
}

#[test]
fn the_rail_is_drawn_in_the_cores_order_and_each_button_tells_its_id() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    let labels = d.labels();
    let wanted = ["Inbox", "Folders", "Telegram, 3 unread, signed out", "Archived", "Add an account", "Settings"];
    assert_eq!(labels, wanted);
    assert_eq!(d.button("Inbox").accessible_checked(), Some(true), "where the window is");
    assert_eq!(d.button("Folders").accessible_checked(), Some(false));
    for label in wanted {
        d.button(label).invoke_accessible_default_action();
    }
    let ids = ["rail:inbox", "view:FOLDERS", "network:TELEGRAM", "view:ARCHIVED", "addAccount", "settings"];
    assert_eq!(d.told(), ids.map(|id| format!("choose {id}")));
}

#[test]
fn the_list_draws_its_title_choices_favorites_and_rows_and_tells_each() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    assert!(d.says("Inbox"), "its title");
    let wanted = [
        "New chat",
        "All chats",
        "Unread chats",
        "Every account",
        "Ana Díaz, favorite",
        "Ana, 2 unread, hola",
        "Bea, hola",
    ];
    assert_eq!(d.labels(), wanted);
    assert_eq!(d.button("All chats").accessible_checked(), Some(true), "the filter on");
    assert_eq!(d.button("Unread chats").accessible_checked(), Some(false));
    for label in wanted {
        d.button(label).invoke_accessible_default_action();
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
    assert!(!d.labels().contains(&"New chat".to_string()));
}

#[test]
fn a_header_is_drawn_with_its_back_button() {
    let d = drawn();
    drawing::list(
        &d.app,
        &list(json!({"header": {"title": "Rust server", "back": "Back to the servers", "actions": []}})),
    );
    assert!(d.says("Rust server"));
    d.button("Back to the servers").invoke_accessible_default_action();
    assert_eq!(d.told(), ["choose back"]);
}

#[test]
fn an_empty_list_says_the_cores_words_and_offers_recovering_only_when_told() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({"rows": [], "offersRecover": false})));
    assert!(d.says("No chats here"));
    assert!(!d.labels().contains(&"Recover from the cloud".to_string()));
    drawing::list(&d.app, &list(json!({"rows": [], "offersRecover": true})));
    d.button("Recover from the cloud").invoke_accessible_default_action();
    assert_eq!(d.told(), ["choose recover"]);
}

#[test]
fn the_keyboard_reaches_each_button_with_tab_and_presses_it_with_space_or_enter() {
    let d = drawn();
    drawing::rail(&d.app, &rail());
    d.key(Key::Tab);
    d.key(" ");
    d.key(Key::Tab);
    d.key(Key::Return);
    d.key(Key::Tab);
    d.key("x");
    assert_eq!(d.told(), ["choose rail:inbox", "choose view:FOLDERS"], "another key presses nothing");
    d.key(Key::Backtab);
    d.key(" ");
    assert_eq!(d.told(), ["choose view:FOLDERS"], "Shift+Tab goes back");
}

#[test]
fn a_click_presses_a_row_and_a_choice() {
    let d = drawn();
    drawing::list(&d.app, &list(json!({})));
    d.button("Bea, hola").mock_single_click(PointerEventButton::Left);
    d.button("Unread chats").mock_single_click(PointerEventButton::Left);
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
    assert!(!d.says("The connection to Unichat was lost"));
    d.app.set_lost(true);
    assert!(d.says("The connection to Unichat was lost"));
}
