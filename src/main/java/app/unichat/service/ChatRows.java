package app.unichat.service;

import app.unichat.api.ChatList.AccountTag;
import app.unichat.api.ChatList.Badge;
import app.unichat.api.ChatList.Kind;
import app.unichat.api.ChatList.Marks;
import app.unichat.api.ChatList.Picture;
import app.unichat.api.ChatList.Row;
import app.unichat.api.ChatList.Tile;
import app.unichat.model.Account;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** Each row of the chat list and each favorite, as every window draws it: what it says, its marks and its badge. Pure. */
final class ChatRows {
    private static final Marks NO_MARKS = new Marks(false, false, false);

    /**
     * What every row of one drawing depends on: the session's {@code accounts}, the account the list shows (null for all),
     * whether pictures carry their network's badge, the chat open (null for none) and the time.
     */
    record Context(List<Account> accounts, @Nullable String accountChosen, boolean badges, @Nullable String current, Instant now,
                   ZoneId zone) {}

    private ChatRows() {}

    /** A chat's row: its last line ("You: ", a group's sender's first name) or who's typing, its marks and its badge. */
    static Row chat(Chat c, Context x) {
        boolean unread = c.isUnread();
        boolean typing = !c.typing().isEmpty();
        String preview;
        if (typing) {
            preview = c.group() ? Formats.typing(c.typing()) : I18n.t("chatRow.typing");
        } else {
            String sender = c.lastSenderName();
            String who = c.lastOutgoing() ? I18n.t("chatRow.you") : c.group() && sender != null ? sender.split(" ")[0] + ": " : "";
            preview = who + c.lastPreview();
        }
        int n = c.unreadCount();
        Badge badge = unread ? new Badge(c.mentionCount() > 0 ? "@" : n > 0 ? Formats.badge(n) : "", n == 0 && c.mentionCount() == 0, c.muted()) : null;
        return new Row(c.id(), Kind.CHAT, c.title(), picture(c, x), account(c, x), stamp(c.lastActivity(), x), preview, typing, unread,
                marks(c), badge, c.id().equals(x.current()), RowTexts.chat(c, Accounts.forChat(x.accounts(), c), x.now(), x.zone()));
    }

    /** A server's row: its newest channel's time and line, and its channels' unread total ({@code rows}' for it). */
    static Row server(Chat c, InboxRows.Rows rows, Context x) {
        Chat latest = rows.latest().get(c.id());
        int u = rows.unread().getOrDefault(c.id(), 0);
        String preview = latest == null ? I18n.t("chatRow.noMessages") : latest.title() + ": " + latest.lastPreview();
        return new Row(c.id(), Kind.SERVER, c.title(), picture(c, x), account(c, x), latest == null ? "" : stamp(latest.lastActivity(), x),
                preview, false, u > 0, marks(c), u > 0 ? new Badge(Formats.badge(u), false, c.muted()) : null, c.id().equals(x.current()),
                RowTexts.server(c, u, latest));
    }

    /** A server {@code name} of {@code n} you're in that isn't here yet; {@code busy} while it's being added. */
    static Row offer(ChatService.GroupOffer o, Network n, boolean busy, Context x) {
        String id = SpaceOffers.OFFER_PREFIX + o.id();
        return new Row(id, Kind.OFFER, o.name(), picture(o.name(), id, null, n, x), null, "",
                I18n.t(busy ? "chatRow.adding" : "chatRow.offer"), false, false, NO_MARKS, null, false, RowTexts.offer(o.name(), n, busy));
    }

    /** A channel of the server open that you aren't in. */
    static Row unjoined(Chat c, Context x) {
        return new Row(c.id(), Kind.UNJOINED, c.title(), picture(c, x), null, "", I18n.t("chatRow.tapToJoin"), false, false, NO_MARKS, null,
                false, RowTexts.unjoined(c.title()));
    }

    /** A folder's row: its newest chat's time and line ({@code newest}, null when empty), its size and what's unread in it. */
    static Row folder(Folder f, long unread, @Nullable Chat newest, int size, Context x) {
        String last = newest == null ? null : lastLine(newest);
        return new Row(FOLDER_PREFIX + f.id(), Kind.FOLDER, f.name(), new Picture("", Formats.color(f.name()), null, null), null,
                newest == null ? "" : stamp(newest.lastActivity(), x), last == null ? I18n.t("folders.emptyRow") : last, false, unread > 0,
                NO_MARKS, unread > 0 ? new Badge(Formats.badge(unread), false, false) : null, false,
                f.name() + ", " + I18n.n("folders.chatCount", size) + (unread == 0 ? "" : ", " + I18n.n("rail.unread", unread))
                        + (last == null ? "" : ", " + last));
    }

    /** List ids of folders. */
    static final String FOLDER_PREFIX = "folder:";

    /**
     * A favorite chat or server, {@code index} of {@code size} on the favorites row: its first name, its unread dot
     * ({@code serverUnread} for a server) and the "+N" button's name if the row is cut before it.
     */
    static Tile tile(Chat c, int serverUnread, int index, int size, Context x) {
        return new Tile(c.id(), c.space() ? Kind.SERVER : Kind.CHAT, Formats.favoriteName(c.title()), c.title(), picture(c, x),
                c.space() ? serverUnread > 0 : c.isUnread(), c.id().equals(x.current()),
                I18n.t("chatList.favoriteA11y", RowTexts.chat(c, Accounts.forChat(x.accounts(), c), x.now(), x.zone())), more(index, size));
    }

    /** A favorite folder, {@code index} of {@code size} on the favorites row, with what's unread in it. */
    static Tile tile(Folder f, long unread, int index, int size) {
        return new Tile(FOLDER_PREFIX + f.id(), Kind.FOLDER, f.name(), f.name(), new Picture("", Formats.color(f.name()), null, null),
                unread > 0, false, I18n.t("chatList.favoriteFolderA11y", f.name(), unread > 0 ? ", " + I18n.n("rail.unread", unread) : ""),
                more(index, size));
    }

    private static String more(int index, int size) {
        return I18n.n("chatList.favoritesMoreA11y", size - index);
    }

    private static Picture picture(Chat c, Context x) {
        return picture(c.title(), c.id(), c.avatarUrl(), c.network(), x);
    }

    private static Picture picture(String title, String id, @Nullable String url, Network n, Context x) {
        return new Picture(Formats.initials(title), Formats.color(id), url, x.badges() ? n : null);
    }

    /** Which account a row is of, only while no account is chosen and its network has several. */
    private static @Nullable AccountTag account(Chat c, Context x) {
        String name = x.accountChosen() == null ? Accounts.forChat(x.accounts(), c) : null;
        return name == null ? null : new AccountTag(Formats.accountShort(name), I18n.t("chatRow.account", name), Formats.color(name));
    }

    private static Marks marks(Chat c) {
        return new Marks(c.reminderAt() != null, c.muted(), c.pinned());
    }

    private static String stamp(@Nullable Instant at, Context x) {
        return at == null ? "" : Formats.listStamp(at, x.now(), x.zone());
    }

    /** "Family: Who's bringing what?": whose chat and what was last said there. */
    private static String lastLine(Chat c) {
        String p = c.lastPreview();
        return p.isEmpty() ? c.title() : c.title() + ": " + p;
    }
}
