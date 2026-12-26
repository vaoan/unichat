package app.unichat.service;

import app.unichat.api.Timeline.Header;
import app.unichat.model.Chat;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** What the open chat's header says, the same in every window ({@link Header}). Pure, tested. */
final class ChatHeaders {
    private ChatHeaders() {}

    /** {@code c}'s header among {@code all} the chats, on {@code account} (null when there's one account or none). */
    static Header of(Chat c, List<Chat> all, @Nullable String account) {
        String shared = c.network().displayName();
        if (c.group()) shared += " · " + I18n.t("thread.participants", c.members().size());
        StringBuilder sub = new StringBuilder(c.network().displayName());
        if (account != null) sub.append(" · ").append(account);
        if (c.group()) sub.append(" · ").append(I18n.t("thread.participants", c.members().size()));
        if (c.muted()) sub.append(" · ").append(I18n.t("thread.muted"));
        Chat server = SpaceTree.serverOf(c, all);
        return server == null ? new Header(c.title(), sub.toString(), shared, null, "", "")
                : new Header(c.title(), sub.toString(), shared, server.id(), server.title() + " ›", I18n.t("thread.viewChannels", server.title()));
    }
}
