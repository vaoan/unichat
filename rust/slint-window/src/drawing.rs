//! What the core gave, put into the window's properties as it is: no word, order or choice of the window's own.
//! A list drawn again is changed in place, row by row, so what has the focus keeps it.

use crate::model::{ChatListView, Choice, Picture, RailButton, RailView, Row, Tile};
use crate::texts;
use crate::ui::{AppWindow, ChoiceItem, RailItem, RowItem, Texts, TileItem};
use slint::{Color, ComponentHandle, Model, ModelRc, SharedString, VecModel};

/// The window's own words, the core's.
pub fn texts(app: &AppWindow, t: &texts::Texts) {
    let g = app.global::<Texts>();
    g.set_title(t.title.as_str().into());
    g.set_rail(t.rail.as_str().into());
    g.set_chats(t.chats.as_str().into());
    g.set_filters(t.filters.as_str().into());
    g.set_accounts(t.accounts.as_str().into());
    g.set_new_chat(t.new_chat.as_str().into());
    g.set_recover(t.recover.as_str().into());
    g.set_lost(t.lost.as_str().into());
    g.set_welcome(t.welcome.as_str().into());
}

/// Signed out: nothing of the session before is left drawn.
pub fn signed_out(app: &AppWindow) {
    app.set_signed_out(true);
    app.set_rail_places(ModelRc::default());
    app.set_rail_networks(ModelRc::default());
    app.set_rail_below(ModelRc::default());
    app.set_rail_tools(ModelRc::default());
    app.set_list_title(SharedString::new());
    app.set_filters(ModelRc::default());
    app.set_accounts(ModelRc::default());
    app.set_favorites(ModelRc::default());
    app.set_has_header(false);
    app.set_rows(ModelRc::default());
    app.set_offers_new_chat(false);
    app.set_offers_recover(false);
}

/// The rail, top to bottom.
pub fn rail(app: &AppWindow, r: &RailView) {
    let tools = [r.add_account.clone(), r.settings.clone()];
    sync(app.get_rail_places(), &r.places, rail_item, |m| app.set_rail_places(m));
    sync(app.get_rail_networks(), &r.networks, rail_item, |m| app.set_rail_networks(m));
    sync(app.get_rail_below(), &r.below, rail_item, |m| app.set_rail_below(m));
    sync(app.get_rail_tools(), &tools, rail_item, |m| app.set_rail_tools(m));
}

/// The chat list as it shows now.
pub fn list(app: &AppWindow, v: &ChatListView) {
    app.set_list_title(v.title.as_str().into());
    app.set_offers_new_chat(v.offers_new_chat);
    sync(app.get_filters(), &v.filters, choice_item, |m| app.set_filters(m));
    sync(app.get_accounts(), &v.accounts, choice_item, |m| app.set_accounts(m));
    sync(app.get_favorites(), &v.favorites, tile_item, |m| app.set_favorites(m));
    app.set_has_header(v.header.is_some());
    app.set_header_title(v.header.as_ref().map(|h| h.title.as_str()).unwrap_or_default().into());
    app.set_header_back(v.header.as_ref().map(|h| h.back.as_str()).unwrap_or_default().into());
    sync(app.get_rows(), &v.rows, row_item, |m| app.set_rows(m));
    app.set_empty(v.empty.as_str().into());
    app.set_offers_recover(v.offers_recover);
}

/// Puts `items` into the model the window shows: changed in place where it's ours already (a row that differs is
/// replaced, the rest kept, so the focus stays where it was), a model of ours where it isn't yet.
fn sync<T, I: Clone + PartialEq + 'static>(
    shown: ModelRc<I>,
    items: &[T],
    each: fn(&T) -> I,
    set: impl FnOnce(ModelRc<I>),
) {
    let Some(ours) = shown.as_any().downcast_ref::<VecModel<I>>() else {
        set(ModelRc::new(VecModel::from(items.iter().map(each).collect::<Vec<_>>())));
        return;
    };
    for (at, item) in items.iter().map(each).enumerate() {
        match ours.row_data(at) {
            Some(was) if was == item => {}
            Some(_) => ours.set_row_data(at, item),
            None => ours.push(item),
        }
    }
    while ours.row_count() > items.len() {
        ours.remove(ours.row_count() - 1);
    }
}

fn s(text: &str) -> SharedString {
    text.into()
}

fn rail_item(b: &RailButton) -> RailItem {
    RailItem {
        id: s(&b.id),
        label: s(&b.label),
        a11y: s(&b.a11y),
        badge: s(&b.badge),
        active: b.active,
        broken: b.mark == "BROKEN",
    }
}

fn choice_item(c: &Choice) -> ChoiceItem {
    ChoiceItem { id: s(&c.id), label: s(&c.label), a11y: s(&c.a11y), on: c.on }
}

fn tile_item(t: &Tile) -> TileItem {
    TileItem {
        id: s(&t.row_id),
        name: s(&t.name),
        a11y: s(&t.a11y),
        initials: s(&t.picture.initials),
        color: color(&t.picture),
        unread: t.unread,
        current: t.current,
    }
}

fn row_item(r: &Row) -> RowItem {
    RowItem {
        id: s(&r.id),
        title: s(&r.title),
        a11y: s(&r.a11y),
        initials: s(&r.picture.initials),
        color: color(&r.picture),
        account: r.account.as_ref().map(|a| s(&a.short_name)).unwrap_or_default(),
        stamp: s(&r.stamp),
        preview: s(&r.preview),
        badge: r.badge.as_ref().map(|b| s(&b.text)).unwrap_or_default(),
        unread: r.unread,
        current: r.current,
    }
}

/// A picture's colour as the core gives it (`#RRGGBB`); grey for anything else.
fn color(p: &Picture) -> Color {
    parse_hex(&p.color).unwrap_or(Color::from_rgb_u8(0x88, 0x88, 0x88))
}

fn parse_hex(text: &str) -> Option<Color> {
    let hex = text.strip_prefix('#')?;
    if hex.len() != 6 {
        return None;
    }
    let v = u32::from_str_radix(hex, 16).ok()?;
    let [_, r, g, b] = v.to_be_bytes();
    Some(Color::from_rgb_u8(r, g, b))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_pictures_colour_is_the_cores_hex() {
        assert_eq!(parse_hex("#E5484D"), Some(Color::from_rgb_u8(0xE5, 0x48, 0x4D)));
        assert_eq!(parse_hex("E5484D"), None);
        assert_eq!(parse_hex("#E548"), None);
        assert_eq!(parse_hex("#GGGGGG"), None);
    }

    #[test]
    fn a_rail_button_is_drawn_as_given() {
        let b = RailButton {
            id: "network:TELEGRAM".into(),
            label: "Telegram".into(),
            active: true,
            badge: "3".into(),
            a11y: "Telegram, 3 unread".into(),
            mark: "BROKEN".into(),
        };
        let item = rail_item(&b);
        assert_eq!(item.id, "network:TELEGRAM");
        assert_eq!(item.a11y, "Telegram, 3 unread");
        assert!(item.active && item.broken);
    }
}
