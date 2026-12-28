package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Folding;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Which chats the inbox shows and in what order. Immutable; pure logic (unit-tested).
 *
 * <p>Views: INBOX hides archived and low-priority chats (low priority has its own section at the end),
 * ARCHIVE shows only archived ones. Bridge-bot management chats only appear when searching.
 */
public record ChatFilter(View view, @Nullable Network network, @Nullable String accountId, boolean unreadOnly, String query,
                         String folded) {
    /** A list of chats; {@link #shows} is the one rule of which chats it holds. */
    public enum View {
        INBOX, LOW_PRIORITY, ARCHIVE, FAVORITES;

        /** Whether this list holds {@code c} (its flags only: not its network, account, search or unread). */
        public boolean shows(Chat c) {
            return switch (this) {
                case INBOX -> !c.archived() && !c.lowPriority();
                case LOW_PRIORITY -> !c.archived() && c.lowPriority();
                case ARCHIVE -> c.archived();
                case FAVORITES -> c.favorite() && !c.archived();
            };
        }
    }

    public static final ChatFilter DEFAULT = new ChatFilter(View.INBOX, null, null, false, "");

    /** The query folded once here ({@link Folding#fold}), never again for each chat or member it's matched against. */
    public ChatFilter(View view, @Nullable Network network, @Nullable String accountId, boolean unreadOnly, String query) {
        this(view, network, accountId, unreadOnly, query, Folding.fold(query));
    }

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

    public boolean searching() { return query != null && !query.isBlank(); }

    /** Whether the search finds {@code name}: it has the query, accents and case aside. */
    public boolean found(@Nullable String name) {
        return Folding.fold(name).contains(folded);
    }

    /** Whether this filter's list holds {@code c} ({@link View#shows}). */
    public boolean inView(Chat c) {
        return view.shows(c);
    }

    public boolean matches(Chat c) {
        if (c.space()) return false; // a container (server, forum, bridge folder): its chats are listed instead
        if (network != null && c.network() != network) return false;
        if (accountId != null && !accountId.equals(c.accountId())) return false;
        if (searching()) return found(c.title()) || c.members().stream().anyMatch(m -> found(m.displayName()));
        if (c.bridgeBot()) return false;
        if (unreadOnly && (!c.isUnread() || c.muted())) return false;
        return inView(c);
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
        String nq = Folding.fold(q);
        return all.stream()
                .filter(c -> !c.space())
                .filter(c -> !c.bridgeBot() || (bots && !nq.isEmpty()))
                .filter(c -> nq.isEmpty() || Folding.fold(c.title()).contains(nq))
                .sorted(ORDER).toList();
    }
}
