package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rows of the inbox list, Telegram-forum style: a server/group (Matrix space) is one row, placed at its newest
 * channel's time with their unread total, and its channels live inside it ({@link #channels}) instead of in the
 * list. A search lists channels too, and archived channels go to the archive on their own. Pure (no JavaFX).
 */
public final class InboxRows {
    /**
     * {@code unjoined}: placeholder rows for channels you aren't in. {@code unread}/{@code latest}: per server, its
     * unread messages and its newest channel.
     */
    public record Rows(List<Chat> rows, Set<String> unjoined, Map<String, Integer> unread, Map<String, Chat> latest) {
        public static final Rows EMPTY = new Rows(List.of(), Set.of(), Map.of(), Map.of());
    }

    private InboxRows() {}

    public static Rows build(List<Chat> all, ChatFilter f, Map<String, String> names) {
        return build(all, f, names, SpaceTree.FRESH);
    }

    /** The same with the trees {@code trees} gives: a session's, built once per change of its chats. */
    public static Rows build(List<Chat> all, ChatFilter f, Map<String, String> names, SpaceTree.Builder trees) {
        Set<Network> networks = new LinkedHashSet<>();
        Network only = f.network();
        if (only != null) networks.add(only);
        else for (Chat c : all) if (c.space() && !c.personalSpace()) networks.add(c.network());

        Map<String, Integer> unread = new HashMap<>();
        Map<String, Chat> latest = new HashMap<>();
        Map<String, Instant> activity = new HashMap<>();
        Set<String> inServer = new HashSet<>();
        List<Chat> top = new ArrayList<>();
        for (Network n : networks) {
            for (SpaceTree.Node node : trees.build(all, n, f.accountId(), names)) {
                Chat server = node.chat();
                if (node.loose() || server == null) continue;
                describe(node, unread, latest, activity);
                collect(node, inServer);
                if (matches(f, server, unread.getOrDefault(node.id(), 0))) top.add(server);
            }
        }
        // A channel lives in its server, except in a search and in the archive (where archived channels go).
        boolean flat = f.searching() || f.view() == ChatFilter.View.ARCHIVE;
        for (Chat c : f.apply(all)) if (flat || !inServer.contains(c.id())) top.add(c);
        top.sort(order(activity));
        return new Rows(top, Set.of(), unread, latest);
    }

    /** Pinned first, then newest; {@code activity} says when a server was last active (its newest channel). */
    static Comparator<Chat> order(Map<String, Instant> activity) {
        return Comparator.comparing(Chat::pinned).reversed()
                .thenComparing((Chat c) -> activity.getOrDefault(c.id(), c.lastActivity()), Comparator.reverseOrder())
                .thenComparing((Chat c) -> !c.space())
                .thenComparing(Chat::title);
    }

    /** The channels of server {@code spaceId}, newest first, then the ones you could join (and sub-groups' channels). */
    public static Rows channels(List<Chat> all, String spaceId, @Nullable String accountId, Map<String, String> names) {
        return channels(all, spaceId, accountId, names, SpaceTree.FRESH);
    }

    /** The same with the trees {@code trees} gives. */
    static Rows channels(List<Chat> all, String spaceId, @Nullable String accountId, Map<String, String> names, SpaceTree.Builder trees) {
        Chat space = all.stream().filter(c -> c.id().equals(spaceId)).findFirst().orElse(null);
        if (space == null) return Rows.EMPTY;
        return channels(trees.build(all, space.network(), accountId, names), space);
    }

    /** The same over a tree of the server's network that's already built: a server's channels, for many servers. */
    static Rows channels(List<SpaceTree.Node> tree, Chat space) {
        SpaceTree.Node node = find(tree, space.id());
        if (node == null) return Rows.EMPTY;
        List<Chat> joined = new ArrayList<>();
        List<Chat> toJoin = new ArrayList<>();
        Set<String> unjoined = new HashSet<>();
        leaves(node, space.network(), joined, toJoin, unjoined);
        joined.sort(ChatFilter.ORDER);
        List<Chat> rows = new ArrayList<>(joined);
        rows.addAll(toJoin);
        Map<String, Integer> unread = new HashMap<>();
        Map<String, Chat> latest = new HashMap<>();
        describe(node, unread, latest, new HashMap<>());
        return new Rows(rows, unjoined, unread, latest);
    }

    private static SpaceTree.@Nullable Node find(List<SpaceTree.Node> nodes, String id) {
        for (SpaceTree.Node n : nodes) {
            if (n.id().equals(id)) return n;
            SpaceTree.Node f = find(n.children(), id);
            if (f != null) return f;
        }
        return null;
    }

    private static void leaves(SpaceTree.Node node, Network network, List<Chat> joined, List<Chat> toJoin, Set<String> unjoined) {
        for (SpaceTree.Node c : node.children()) {
            Chat chat = c.chat();
            if (c.container()) {
                leaves(c, network, joined, toJoin, unjoined);
            } else if (chat != null) {
                joined.add(chat);
            } else {
                Chat p = new Chat(c.id());
                p.setTitle(c.name());
                p.setNetwork(network);
                toJoin.add(p);
                unjoined.add(c.id());
            }
        }
    }

    private static boolean matches(ChatFilter f, Chat s, int unread) {
        if (f.searching()) return ChatFilter.normalize(s.title()).contains(ChatFilter.normalize(f.query()));
        if (f.unreadOnly() && (unread == 0 || s.muted())) return false;
        return switch (f.view()) {
            case INBOX -> !s.archived() && !s.lowPriority();
            case LOW_PRIORITY -> !s.archived() && s.lowPriority();
            case ARCHIVE -> s.archived();
            case FAVORITES -> s.favorite() && !s.archived();
        };
    }

    private static void collect(SpaceTree.Node node, Set<String> out) {
        for (SpaceTree.Node c : node.children()) {
            out.add(c.id());
            if (c.container()) collect(c, out);
        }
    }

    /** Unread count, newest channel and its time for a server and every server inside it. */
    private static @Nullable Chat describe(SpaceTree.Node node, Map<String, Integer> unread, Map<String, Chat> latest,
                                 Map<String, Instant> activity) {
        Chat newest = null;
        for (SpaceTree.Node c : node.children()) {
            Chat candidate = c.container() ? describe(c, unread, latest, activity) : c.chat();
            if (candidate != null && (newest == null || candidate.lastActivity().isAfter(newest.lastActivity()))) newest = candidate;
        }
        unread.put(node.id(), SpaceTree.unread(node));
        if (newest != null) {
            latest.put(node.id(), newest);
            activity.put(node.id(), newest.lastActivity());
        }
        return newest;
    }
}
