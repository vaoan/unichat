package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a folder shows: everything the person put in it that exists here. Pure (no JavaFX). */
public final class FolderRows {
    private FolderRows() {}

    /**
     * The chats of one refresh with their servers' channels, shared by every folder: a tree covers every server of a
     * network, so it's built once and only if a folder holds one of its servers.
     */
    public static final class Servers {
        private final List<Chat> all;
        private final Map<Network, List<SpaceTree.Node>> trees = new EnumMap<>(Network.class);
        private final Map<String, InboxRows.Rows> channels = new HashMap<>();

        private final SpaceTree.Builder builder;

        public Servers(List<Chat> all) { this(all, SpaceTree.FRESH); }

        /** With the trees {@code builder} gives: a session's, built once per change of its chats. */
        Servers(List<Chat> all, SpaceTree.Builder builder) {
            this.all = all;
            this.builder = builder;
        }

        InboxRows.Rows channels(Chat server) {
            return channels.computeIfAbsent(server.id(), id -> InboxRows.channels(tree(server.network()), server));
        }

        private List<SpaceTree.Node> tree(Network network) {
            return trees.computeIfAbsent(network, n -> builder.build(all, n, null, Map.of()));
        }

        int treesBuilt() { return trees.size(); }
    }

    /** Bridge bots, the personal space and invitations (no lasting identity yet) don't go in folders. */
    public static boolean canHold(Chat c) {
        return c.prefKey() != null && !c.bridgeBot() && !c.personalSpace() && !c.invite();
    }

    public static List<Chat> chatsIn(Folder folder, List<Chat> all) { return chatsIn(folder, new Servers(all)); }

    /** Archived chats stay: if it's in a folder, the person wants it there. Same order as the inbox. */
    public static List<Chat> chatsIn(Folder folder, Servers servers) {
        Set<String> keys = new HashSet<>(folder.chatKeys());
        Map<String, Instant> activity = new HashMap<>();
        List<Chat> in = servers.all.stream().filter(c -> canHold(c) && keys.contains(c.prefKey())).toList();
        for (Chat c : in) {
            Chat newest = c.space() ? servers.channels(c).latest().get(c.id()) : null;
            if (newest != null) activity.put(c.id(), newest.lastActivity());
        }
        return in.stream().sorted(InboxRows.order(activity)).toList();
    }

    /** The chat in it with the most recent activity, for the folder's row (its time and last message); null if empty. */
    public static @Nullable Chat latest(List<Chat> in) {
        Chat best = null;
        for (Chat c : in) {
            if (c.lastActivity() == null) continue;
            if (best == null || c.lastActivity().isAfter(best.lastActivity())) best = c;
        }
        return best != null ? best : in.isEmpty() ? null : in.get(0);
    }

    public static long unread(Folder folder, List<Chat> all) { return unread(folder, new Servers(all)); }

    /** Chats with something unread, as the inbox counts them. A channel reached twice (alone and through its server) counts once. */
    public static long unread(Folder folder, Servers servers) {
        Set<String> unread = new HashSet<>();
        for (Chat c : chatsIn(folder, servers)) {
            if (UnreadCount.inboxUnread(c)) unread.add(c.id());
            if (c.space() && !c.archived() && !c.muted() && !c.lowPriority()) {
                for (Chat channel : servers.channels(c).rows()) if (UnreadCount.inboxUnread(channel)) unread.add(channel.id());
            }
        }
        return unread.size();
    }
}
