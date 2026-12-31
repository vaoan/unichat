package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/**
 * Where the person was reading each chat ({@link WindowStates#scrollOf}), as the cloud carries it to their other
 * computers: by the chat's key ({@link SyncedChats}) and the message ({@link SyncedMessage}; its id is another on each
 * server). A chat at its newest is a removal. A chat shown in a window here says nothing and takes nothing in: the place
 * that came is never moved under the person's eyes, and waits until it's closed. One that came is where the chat is
 * read from here, its message by its id here (or the newest loaded before it).
 */
public final class SyncedScrolls {
    private final ChatService svc;
    private final SyncedChats chats;
    private final WindowStates states;

    public SyncedScrolls(ChatService svc, WindowStates states) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
        this.states = states;
    }

    /** Each chat's reading place here whose message is loaded, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return null;
        Map<String, JsonNode> out = new TreeMap<>();
        byKey.forEach((key, c) -> {
            Message m = placed(c);
            if (m != null) out.put(key, SyncedMessage.of(m).json());
        });
        return out;
    }

    /** Whether the chat is here, not shown, and its place (if any) can be named: else nothing missing is a removal. */
    public boolean knows(String key) {
        Map<String, Chat> byKey = chats.byKey();
        Chat c = byKey == null ? null : byKey.get(key);
        if (c == null || states.showing(c.id())) return false;
        return states.scrollOf(c.id()).isEmpty() || placed(c) != null;
    }

    /** The loaded message {@code c} is being read at here; null at its newest or when it isn't loaded. */
    private @Nullable Message placed(Chat c) {
        String id = states.scrollOf(c.id());
        return id.isEmpty() ? null : svc.loaded(c.id(), id);
    }

    /** The places that came, each in its chat here (none: at its newest); whether any changed. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        Map<String, String> byId = new TreeMap<>();
        changes.forEach((key, v) -> {
            Chat c = byKey.get(key);
            if (c == null) return;
            if (v == null) {
                byId.put(c.id(), "");
                return;
            }
            SyncedMessage at = SyncedMessage.read(v);
            Message m = at == null ? null : at.in(svc.messages(c.id()));
            if (m != null) byId.put(c.id(), m.id());
        });
        return states.adoptScrolls(byId);
    }
}
