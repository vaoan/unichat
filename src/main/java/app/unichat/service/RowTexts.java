package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;

/** What a screen reader says for each row of the chat list, in every window. Text only: whatever it depends on arrives as a parameter. */
public final class RowTexts {
    private RowTexts() { }

    /** A chat; {@code account} names the login when the network has several. */
    public static String chat(Chat c, @Nullable String account, Instant now, ZoneId zone) {
        StringBuilder sb = new StringBuilder(c.title()).append(", ").append(c.network().displayName());
        if (account != null) sb.append(" (").append(account).append(')');
        if (c.group()) sb.append(", ").append(I18n.t("a11y.group"));
        if (c.mentionCount() > 0) sb.append(", ").append(I18n.t("a11y.mentioned"));
        if (c.unreadCount() > 0) sb.append(", ").append(I18n.n("a11y.unread", c.unreadCount()));
        else if (c.markedUnread()) sb.append(", ").append(I18n.t("a11y.markedUnread"));
        if (c.pinned()) sb.append(", ").append(I18n.t("a11y.pinned"));
        if (c.muted()) sb.append(", ").append(I18n.t("a11y.muted"));
        if (c.reminderAt() != null) sb.append(", ").append(I18n.t("a11y.reminder"));
        String sender = c.lastSenderName();
        if (!c.typing().isEmpty()) sb.append(". ").append(Formats.typing(c.typing()));
        else if (!c.lastPreview().isEmpty()) sb.append(". ").append(c.lastOutgoing() ? I18n.t("common.you") + ": " : c.group() && sender != null
                ? sender + ": " : "").append(c.lastPreview());
        String stamp = Formats.listStamp(c.lastActivity(), now, zone);
        if (!stamp.isEmpty()) sb.append(". ").append(stamp);
        return sb.toString();
    }

    /** A server {@code name} of {@code network} you're in that isn't in Unichat yet; {@code busy} while it's being added. */
    public static String offer(String name, Network network, boolean busy) {
        return I18n.t("a11y.offer", name, network.displayName(), I18n.t(busy ? "a11y.adding" : "a11y.add"));
    }

    /** A server's row: {@code unread} sums its channels, {@code latest} is the channel that spoke last, if any. */
    public static String server(Chat c, int unread, @Nullable Chat latest) {
        return I18n.t(c.network() == Network.DISCORD ? "a11y.serverDiscord" : "a11y.serverGroup", c.title(), c.network().displayName())
                + (unread > 0 ? ", " + I18n.t("a11y.unreadCount", unread) : "") + (c.muted() ? ", " + I18n.t("a11y.muted") : "")
                + (latest == null ? "" : ". " + latest.title() + ": " + latest.lastPreview()) + ". " + I18n.t("a11y.opensChannels");
    }

    /** A channel of a server you aren't in, called {@code title}. */
    public static String unjoined(String title) {
        return I18n.t("a11y.unjoined", title);
    }
}
