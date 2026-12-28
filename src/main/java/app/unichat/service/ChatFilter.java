package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Folding;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Which chats the inbox shows and in what order. Immutable; pure logic (unit-tested).
 *
 * <p>Views: INBOX hides archived and low-priority chats (low priority has its own section at the end),
 * ARCHIVE shows only archived ones. Bridge-bot management chats only appear when searching.
 */
public final class ChatFilter {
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

    private final View view;
    private final @Nullable Network network;
    private final @Nullable String accountId;
    private final boolean unreadOnly;
    private final String query;
    /** How names and the query are folded ({@link Folding#fold}; a test counts). */
    private final UnaryOperator<String> fold;
    /** The query folded once, when the filter is made: never again for each chat or member it's matched against. */
    private final String folded;

    public ChatFilter(View view, @Nullable Network network, @Nullable String accountId, boolean unreadOnly, String query) {
        this(view, network, accountId, unreadOnly, query, Folding::fold);
    }

    /** The same, folding with {@code fold} (a test's, counting what it folds). */
    ChatFilter(View view, @Nullable Network network, @Nullable String accountId, boolean unreadOnly, String query,
               UnaryOperator<String> fold) {
        this.view = view;
        this.network = network;
        this.accountId = accountId;
        this.unreadOnly = unreadOnly;
        this.query = query;
        this.fold = fold;
        this.folded = fold.apply(query);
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

    public View view() { return view; }

    public @Nullable Network network() { return network; }

    public @Nullable String accountId() { return accountId; }

    public boolean unreadOnly() { return unreadOnly; }

    public String query() { return query; }

    public boolean searching() { return !query.isBlank(); }

    /** Whether the search finds {@code name}: it has the query, accents and case aside. */
    public boolean found(@Nullable String name) {
        return fold.apply(name == null ? "" : name).contains(folded);
    }

    public boolean matches(Chat c) {
        if (c.space()) return false; // a container (server, forum, bridge folder): its chats are listed instead
        if (network != null && c.network() != network) return false;
        if (accountId != null && !accountId.equals(c.accountId())) return false;
        if (searching()) return found(c.title()) || c.members().stream().anyMatch(m -> found(m.displayName()));
        if (c.bridgeBot()) return false;
        if (unreadOnly && (!c.isUnread() || c.muted())) return false;
        return view.shows(c);
    }

    /** Equal when they show the same: their list, network, account, unread and query (how they fold is the same rule). */
    @Override
    public boolean equals(@Nullable Object o) {
        return o instanceof ChatFilter f && view == f.view && network == f.network && Objects.equals(accountId, f.accountId)
                && unreadOnly == f.unreadOnly && query.equals(f.query);
    }

    @Override
    public int hashCode() { return Objects.hash(view, network, accountId, unreadOnly, query); }

    @Override
    public String toString() {
        return "ChatFilter[" + view + ", " + network + ", " + accountId + ", unread " + unreadOnly + ", \"" + query + "\"]";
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
