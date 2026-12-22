package app.unichat.service;

import app.unichat.model.Chat;

import java.util.Collection;

/** The count every window and the menu bar show: the inbox's unread chats. */
public final class UnreadCount {
    private UnreadCount() {}

    /**
     * Whether {@code c} counts as unread in the inbox: muted, archived, low-priority and bridge-bot chats, and
     * containers, don't count.
     */
    public static boolean inboxUnread(Chat c) {
        return c.isUnread() && !c.space() && !c.archived() && !c.muted() && !c.lowPriority() && !c.bridgeBot();
    }

    /** How many of {@code chats} count. */
    public static int of(Collection<Chat> chats) {
        return (int) chats.stream().filter(UnreadCount::inboxUnread).count();
    }
}
