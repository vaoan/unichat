package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The servers' trees of one session, each built once while no chat changed: every list a window is answered (and each
 * check of whether a change changed it) built every network's tree again, several times a second on a busy account.
 * A tree is kept with the chats it was built from and each one's {@link Chat#version}; asked again, it's the same
 * while they're the same chats, in the same order, none changed, with the same names for the channels not joined.
 */
final class SpaceTrees implements SpaceTree.Builder {
    /** One tree a list asks for: a network's, maybe one account's, named (the list) or not (the folders). */
    private record Key(Network network, @Nullable String accountId, boolean named) {}

    /** A tree and what it was built from: the chats in order, each one's version, the names. */
    private static final class Built {
        private final Chat[] chats;
        private final long[] versions;
        private final Map<String, String> names;
        private final List<SpaceTree.Node> tree;

        Built(Chat[] chats, long[] versions, Map<String, String> names, List<SpaceTree.Node> tree) {
            this.chats = chats;
            this.versions = versions;
            this.names = names;
            this.tree = tree;
        }

        List<SpaceTree.Node> tree() { return tree; }

        boolean of(List<Chat> all, Map<String, String> asked) {
            if (all.size() != chats.length || !names.equals(asked)) return false;
            for (int i = 0; i < chats.length; i++) {
                Chat c = all.get(i);
                if (c != chats[i] || c.version() != versions[i]) return false;
            }
            return true;
        }
    }

    private final Map<Key, Built> kept = new HashMap<>();
    private int builds;

    @Override
    public synchronized List<SpaceTree.Node> build(List<Chat> all, Network network, @Nullable String accountId, Map<String, String> names) {
        Key key = new Key(network, accountId, !names.isEmpty());
        Built had = kept.get(key);
        if (had != null && had.of(all, names)) return had.tree();
        builds++;
        Chat[] chats = all.toArray(Chat[]::new);
        long[] versions = new long[chats.length];
        for (int i = 0; i < chats.length; i++) versions[i] = chats[i].version(); // before: a change while it builds builds again
        List<SpaceTree.Node> tree = List.copyOf(SpaceTree.build(all, network, accountId, names));
        kept.put(key, new Built(chats, versions, Map.copyOf(names), tree));
        return tree;
    }

    /** How many trees were built: a test's seam. */
    synchronized int builds() { return builds; }
}
