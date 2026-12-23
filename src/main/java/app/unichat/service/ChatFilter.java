package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Which chats the inbox shows and in what order. Immutable; pure logic (unit-tested).
 *
 * <p>Views: INBOX hides archived and low-priority chats (low priority has its own section at the end),
 * ARCHIVE shows only archived ones. Bridge-bot management chats only appear when searching.
 */
public record ChatFilter(View view, @Nullable Network network, @Nullable String accountId, boolean unreadOnly, String query) {
    public enum View { INBOX, LOW_PRIORITY, ARCHIVE, FAVORITES }

    public static final ChatFilter DEFAULT = new ChatFilter(View.INBOX, null, null, false, "");

    /**
     * The chats {@code p} shows: its list over its network, account and search. Unread is the inbox's unread ones; the
     * folders cover an unfiltered inbox (they show every network, unsearched).
     */
    public static ChatFilter of(WindowState.Place p) {
        if (p.view() == WindowState.View.FOLDERS) return DEFAULT;
        View v = switch (p.view()) {
            case INBOX, UNREAD, FOLDERS -> View.INBOX;
            case FAVORITES -> View.FAVORITES;
            case LOW_PRIORITY -> View.LOW_PRIORITY;
            case ARCHIVED -> View.ARCHIVE;
        };
        return new ChatFilter(v, p.network(), p.accountId(), p.view() == WindowState.View.UNREAD, p.search());
    }

    /** The core's list this filter shows ({@link #of}'s other way): the unread inbox is Unread. */
    public WindowState.View listView() {
        return switch (view) {
            case INBOX -> unreadOnly ? WindowState.View.UNREAD : WindowState.View.INBOX;
            case FAVORITES -> WindowState.View.FAVORITES;
            case LOW_PRIORITY -> WindowState.View.LOW_PRIORITY;
            case ARCHIVE -> WindowState.View.ARCHIVED;
        };
    }

    public ChatFilter withView(View v) { return new ChatFilter(v, network, accountId, unreadOnly, query); }
    /** Filters by network (all its accounts). */
    public ChatFilter withNetwork(@Nullable Network n) { return new ChatFilter(view, n, null, unreadOnly, query); }
    /** Filters by one account of a network; null id = all accounts of that network. */
    public ChatFilter withAccount(Network n, @Nullable String id) { return new ChatFilter(view, n, id, unreadOnly, query); }
    /**
     * The rail's network/inbox buttons: shows {@code n} (null = every network) and account {@code id} (null = all)
     * keeping the chosen chip (All / Unread / Favorites / Low priority). The archive is a place of its own,
     * so leaving it goes back to the inbox.
     */
    public ChatFilter switchTo(@Nullable Network n, @Nullable String id) {
        return new ChatFilter(view == View.ARCHIVE ? View.INBOX : view, n, id, unreadOnly, query);
    }
    public ChatFilter withUnreadOnly(boolean u) { return new ChatFilter(view, network, accountId, u, query); }
    public ChatFilter withQuery(@Nullable String q) { return new ChatFilter(view, network, accountId, unreadOnly, q == null ? "" : q); }

    public boolean searching() { return query != null && !query.isBlank(); }

    /**
     * The one definition of "unread and demanding attention in the inbox": used by the inbox badge, the
     * window title, notifications and the "Unread" filter, so they can never disagree. Archived, muted,
     * low-priority and bridge-bot chats don't count.
     */
    public static boolean inboxUnread(Chat c) {
        return UnreadCount.inboxUnread(c); // the core's: the menu bar counts the same
    }

    public boolean matches(Chat c) {
        if (c.space()) return false; // a container (server, forum, bridge folder): its chats are listed instead
        if (network != null && c.network() != network) return false;
        if (accountId != null && !accountId.equals(c.accountId())) return false;
        if (searching()) return normalize(c.title()).contains(normalize(query))
                || c.members().stream().anyMatch(m -> normalize(m.displayName()).contains(normalize(query)));
        if (c.bridgeBot()) return false;
        if (unreadOnly && (!c.isUnread() || c.muted())) return false;
        return switch (view) {
            case INBOX -> !c.archived() && !c.lowPriority();
            case LOW_PRIORITY -> !c.archived() && c.lowPriority();
            case ARCHIVE -> c.archived();
            case FAVORITES -> c.favorite() && !c.archived();
        };
    }

    /** Pinned first, then most recent activity. */
    public static final Comparator<Chat> ORDER = Comparator.comparing(Chat::pinned).reversed()
            .thenComparing(Chat::lastActivity, Comparator.reverseOrder())
            .thenComparing(Chat::title);

    public List<Chat> apply(List<Chat> chats) {
        return chats.stream().filter(this::matches).sorted(ORDER).toList();
    }

    /**
     * The chats one can write in whose name has {@code q}, in the list's order: never a space (a server or forum holds
     * chats, it isn't one); a bridge's bot only when searched for and {@code bots} (every message there is a command).
     */
    public static List<Chat> writable(List<Chat> all, String q, boolean bots) {
        String nq = normalize(q);
        return all.stream()
                .filter(c -> !c.space())
                .filter(c -> !c.bridgeBot() || (bots && !nq.isEmpty()))
                .filter(c -> nq.isEmpty() || normalize(c.title()).contains(nq))
                .sorted(ORDER).toList();
    }

    /** Lower-case, accent-insensitive form for search. */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "folds text for searching chats by name; nothing is allowed by it")
    public static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
