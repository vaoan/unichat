//! What the core gives this window, as the contract describes it (`contract.json`, `$defs` `ChatList.*`): only the
//! fields the window draws; the rest is left unread.

use serde::Deserialize;

/// A button of the rail (`ChatList.RailButton`).
#[derive(Clone, Debug, Default, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct RailButton {
    pub id: String,
    pub label: String,
    pub active: bool,
    pub badge: String,
    pub a11y: String,
    pub mark: String,
}

/// The rail, top to bottom (`ChatList.RailView`).
#[derive(Clone, Debug, Default, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct RailView {
    pub places: Vec<RailButton>,
    pub networks: Vec<RailButton>,
    pub below: Vec<RailButton>,
    pub add_account: RailButton,
    pub settings: RailButton,
}

/// One of the list's choices: a filter or an account (`ChatList.Choice`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
pub struct Choice {
    pub id: String,
    pub label: String,
    pub on: bool,
    pub a11y: String,
}

/// A row's or a tile's picture: its initials on its colour (`ChatList.Picture`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
pub struct Picture {
    pub initials: String,
    pub color: String,
}

/// A favorite (`ChatList.Tile`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Tile {
    pub row_id: String,
    pub name: String,
    pub picture: Picture,
    pub unread: bool,
    pub current: bool,
    pub a11y: String,
}

/// The header of a server or a folder open (`ChatList.Header`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
pub struct Header {
    pub title: String,
    pub back: String,
}

/// A row's account tag (`ChatList.AccountTag`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct AccountTag {
    pub short_name: String,
}

/// A row's badge (`ChatList.Badge`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
pub struct Badge {
    pub text: String,
}

/// A row of the list (`ChatList.Row`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
pub struct Row {
    pub id: String,
    pub title: String,
    pub picture: Picture,
    pub account: Option<AccountTag>,
    pub stamp: String,
    pub preview: String,
    pub unread: bool,
    pub badge: Option<Badge>,
    pub current: bool,
    pub a11y: String,
}

/// The chat list as it shows now for this window's place (`ChatList.ChatListView`).
#[derive(Clone, Debug, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ChatListView {
    pub title: String,
    pub offers_new_chat: bool,
    pub filters: Vec<Choice>,
    pub accounts: Vec<Choice>,
    pub favorites: Vec<Tile>,
    pub header: Option<Header>,
    pub rows: Vec<Row>,
    pub empty: String,
    pub offers_recover: bool,
}

#[cfg(test)]
mod tests {
    use super::*;

    const CONTRACT: &str = include_str!("../../../src/main/resources/app/unichat/wire/contract.json");

    fn example<T: serde::de::DeserializeOwned>(name: &str) -> T {
        let contract: serde_json::Value = serde_json::from_str(CONTRACT).unwrap();
        serde_json::from_value(contract["examples"][name].clone()).unwrap()
    }

    #[test]
    fn the_contracts_examples_are_read() {
        let rail: RailView = example("ChatList.RailView");
        assert_eq!(rail.settings.mark, "NONE");
        let list: ChatListView = example("ChatList.ChatListView");
        assert_eq!(list.title, "text");
        let row: Row = example("ChatList.Row");
        assert_eq!(row.account, None);
        let _: Tile = example("ChatList.Tile");
    }
}
