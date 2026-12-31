package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The chats as the person's other computers know them, by the key every computer gives a chat ({@link ChatKeys},
 * {@link Chat#prefKey}): what the cloud carries per chat (drafts, marked unread) is matched to this computer's room by
 * it. Nothing until the service is first online: before, a chat missing may only not have arrived yet.
 */
final class SyncedChats {
    private final ChatService svc;
    private volatile boolean ready;
    /** The chats by key as {@link #byKey} last made them: what {@link #has} asks, many times a round. */
    private volatile @Nullable Map<String, Chat> last;

    SyncedChats(ChatService svc) {
        this.svc = svc;
    }

    /** Each chat here by its key (the first, for a key two share); null until the chats are in. */
    @Nullable Map<String, Chat> byKey() {
        if (!ready && svc.connectionState() == ConnectionState.ONLINE) ready = true;
        if (!ready) return null;
        Map<String, Chat> out = new LinkedHashMap<>();
        for (Chat c : svc.chats()) {
            String key = c.prefKey();
            if (key != null && !c.space()) out.putIfAbsent(key, c);
        }
        last = out;
        return out;
    }

    /**
     * Each chat here by its key, leaving out a key two chats share (one chat's rooms of two accounts of a network): what
     * acts on one chat can't tell which is meant. Null until the chats are in.
     */
    @Nullable Map<String, Chat> uniqueByKey() {
        if (byKey() == null) return null;
        Map<String, Chat> out = new LinkedHashMap<>();
        java.util.Set<String> shared = new java.util.HashSet<>();
        for (Chat c : svc.chats()) {
            String key = c.prefKey();
            if (key == null || c.space()) continue;
            if (out.putIfAbsent(key, c) != null) shared.add(key);
        }
        out.keySet().removeAll(shared);
        return out;
    }

    /**
     * Whether a chat with {@code key} was here when {@link #byKey} last looked (each round's start: one that isn't can't
     * say what it holds); asked of every key a round, so never the whole list again for each.
     */
    boolean has(String key) {
        Map<String, Chat> chats = last;
        if (chats == null) chats = byKey();
        return chats != null && chats.containsKey(key);
    }
}
