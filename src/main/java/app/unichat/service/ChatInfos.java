package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.Action;
import app.unichat.api.ChatList.Info;
import app.unichat.api.ChatList.Person;
import app.unichat.api.MenuItem;
import app.unichat.api.MenuItem.Check;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.support.Formats;
import app.unichat.support.I18n;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * A chat's panel beside it, for every window alike ({@link ChatList#info}): its subtitle, the reminder, its round actions
 * (the chat's menu's own items, worded as the panel says them and ticked while on, so {@link ChatList#act} does each as
 * the menu does) with its options last, and its members, oneself said as such.
 */
final class ChatInfos {
    /** The most members listed: a channel of thousands would build a row each. */
    static final int MEMBERS_MAX = 100;

    /** Each action: what leads it, the menu's item that turns it on and the one that turns it off, and the panel's words. */
    private record Round(String icon, String on, String off, String label, String onLabel) {}

    private final WindowViews views;
    private final String window;

    ChatInfos(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    Info info(String chatId) {
        ChatService svc = views.service();
        Chat c = svc.chat(chatId);
        if (c == null) return new Info("", "", List.of(), "", List.of());
        String subtitle = c.network().displayName() + I18n.t(c.group() ? "info.group" : "info.direct");
        return new Info(subtitle, reminder(c), actions(c), listsMembers(c) ? I18n.t("info.members", c.members().size()) : "",
                members(c, svc.myUserId()));
    }

    /** "⏰ Reminder: tomorrow 09:00", on this computer's days; "" for none. */
    private String reminder(Chat c) {
        Instant at = c.reminderAt();
        if (at == null) return "";
        ZoneId zone = views.clock().getZone();
        return I18n.t("info.reminder", Formats.listStamp(at, views.clock().instant(), zone), Formats.time(at, zone));
    }

    /** Each round the chat's menu offers now, then its options (a chat's: a server has none). */
    private List<Action> actions(Chat c) {
        List<MenuItem> menu = new ChatMenus(views, window).menu(c.id());
        List<Action> out = new ArrayList<>();
        for (Round r : List.of(
                new Round("mute", "mute", "unmute", "info.mute", "info.unmute"),
                new Round(ChatList.FAVORITE_ROUND, "favorite", "unfavorite", "info.favorite", "info.favorite"),
                new Round("pin", "pin", "unpin", "info.pin", "info.pin"),
                new Round(ChatList.ARCHIVE_ROUND, "archive", "unarchive", "info.archive", "info.archived"),
                new Round("lowPriority", "lowPriority", "toInbox", "info.toLowPriority", "info.toInbox"))) {
            MenuItem turnOn = MenuItem.find(menu, r.on());
            MenuItem turnOff = MenuItem.find(menu, r.off());
            if (turnOff != null) out.add(new Action(r.icon(), item(r.off(), I18n.t("info.activated", I18n.t(r.onLabel())), true, turnOff.enabled())));
            else if (turnOn != null) out.add(new Action(r.icon(), item(r.on(), I18n.t(r.label()), false, turnOn.enabled())));
        }
        if (!c.space()) out.add(new Action(ChatList.OPTIONS, item(ChatList.OPTIONS, I18n.t("thread.chatOptions"), false, true)));
        return List.copyOf(out);
    }

    private static MenuItem item(String id, String label, boolean on, boolean enabled) {
        return new MenuItem(id, label, enabled, on ? Check.ON : Check.OFF, false, false, null, List.of());
    }

    /** A group's members, or more than the two of a direct chat. */
    private static boolean listsMembers(Chat c) {
        return c.group() || c.members().size() > 2;
    }

    private static List<Person> members(Chat c, String me) {
        if (!listsMembers(c)) return List.of();
        List<Person> out = new ArrayList<>();
        for (Member m : c.members().stream().limit(MEMBERS_MAX).toList()) {
            String shown = m.id().equals(me) ? I18n.t("info.you", m.displayName()) : m.displayName();
            out.add(new Person(m.id(), m.displayName(), shown, m.avatarUrl()));
        }
        return List.copyOf(out);
    }
}
