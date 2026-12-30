package app.unichat.service;

import app.unichat.model.Chat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/**
 * Every chat's draft as the cloud carries it to the person's other computers: by the chat's key, since each computer's
 * server gives a chat another room id ({@link SyncedChats}). A draft emptied here is a removal; a chat not here says
 * nothing of its draft. A draft that came is the one the chat shows when a window opens it.
 */
public final class SyncedDrafts {
    private final SyncedChats chats;
    private final WindowStates states;

    public SyncedDrafts(ChatService svc, WindowStates states) {
        this.chats = new SyncedChats(svc);
        this.states = states;
    }

    /** Each chat's draft here, by its key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return null;
        Map<String, String> drafts = states.drafts();
        Map<String, JsonNode> out = new TreeMap<>();
        byKey.forEach((key, c) -> {
            String d = drafts.get(c.id());
            if (d != null && !d.isEmpty()) out.put(key, TextNode.valueOf(d));
        });
        return out;
    }

    public boolean knows(String key) {
        return chats.has(key);
    }

    /** The drafts that came, each in its chat here (none: emptied); whether any changed. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        Map<String, String> byId = new TreeMap<>();
        changes.forEach((key, v) -> {
            Chat c = byKey.get(key);
            if (c != null) byId.put(c.id(), v == null || !v.isTextual() ? "" : v.asText());
        });
        return states.adoptDrafts(byId);
    }
}
