package app.unichat.service;

import app.unichat.model.Chat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/**
 * Which chats the person marked unread, as the cloud carries it to their other computers ({@code m.marked_unread} is
 * each computer's own server's): by the chat's key ({@link SyncedChats}). Read or unmarked here is a removal; a chat not
 * here says nothing. One that came is marked on this computer's server too.
 */
public final class SyncedUnread {
    private final ChatService svc;
    private final SyncedChats chats;

    public SyncedUnread(ChatService svc) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
    }

    /** The chats marked unread here, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return null;
        Map<String, JsonNode> out = new TreeMap<>();
        byKey.forEach((key, c) -> { if (c.markedUnread()) out.put(key, BooleanNode.TRUE); });
        return out;
    }

    public boolean knows(String key) {
        return chats.has(key);
    }

    /** Each chat marked or unmarked as it came; whether any changed. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        boolean any = false;
        for (var e : changes.entrySet()) {
            Chat c = byKey.get(e.getKey());
            boolean marked = e.getValue() != null && e.getValue().asBoolean(false);
            if (c == null || c.markedUnread() == marked) continue;
            var _ = svc.setMarkedUnread(c.id(), marked); // its server told; a failure is put back and told as ever
            any = true;
        }
        return any;
    }
}
