package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/**
 * Where the person left each chat being read, as the cloud carries it to their other computers: by the chat's key
 * ({@link SyncedChats}) and the message as every computer knows it ({@link SyncedMessage}; its id is another on each
 * server), or {@link #NEWEST}. What's carried is what the person did in a window here ({@link WindowStates#onScrolled})
 * or what came, kept as it came ({@link WindowStates#placeByKey}): never what this computer made of it, so nothing
 * travels back changed, and never a removal. One that came is where a window opening the chat here starts, once
 * ({@link WindowStates#placeCame}): its message by its id here, or the newest loaded before it; none loaded, it opens at its
 * newest. A chat a window shows now isn't moved.
 */
public final class SyncedScrolls {
    /** A chat left at its newest. */
    static final JsonNode NEWEST = TextNode.valueOf("newest");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ChatService svc;
    private final SyncedChats chats;
    private final WindowStates states;
    /** The places as the round read them ({@link #here}): one the person changed since is theirs, never overwritten. */
    private volatile Map<String, String> sampled = Map.of();

    public SyncedScrolls(ChatService svc, WindowStates states) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
        this.states = states;
        // Held weakly: the places are every session's, and held this one's service after its cloud stopped, until the next.
        states.onScrolled(app.unichat.support.WeakListener.two(this, SyncedScrolls::scrolledHere, states::scrolledGone));
    }

    /** Where each chat was left being read, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return null;
        states.placesOnlyOf(byKey.keySet()); // a chat left: its place says nothing (the account's stays for the others)
        Map<String, String> now = states.placesByKey();
        sampled = now;
        Map<String, JsonNode> out = new TreeMap<>();
        now.forEach((key, text) -> {
            JsonNode v = parsed(text);
            if (v != null) out.put(key, v);
        });
        return out;
    }

    /** Whether this computer holds a place for that chat (else nothing is said of it). Never a removal: none is made. */
    public boolean knows(String key) {
        String text = states.placeByKey(key);
        return text != null && parsed(text) != null; // one that can't be read is left out of here(): no removal either
    }

    /** The places that came, kept as they came and handed to the chats here; whether any was. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        boolean any = false;
        for (var e : changes.entrySet()) {
            JsonNode v = e.getValue();
            SyncedMessage at = SyncedMessage.read(v);
            Chat c = byKey.get(e.getKey());
            if (c == null || (at == null && !NEWEST.equals(v))) continue; // not here yet (tried again), or no place
            Message m = at == null ? null : at.in(svc.messages(c.id())); // none loaded: it opens at its newest
            any |= states.placeCame(e.getKey(), sampled.get(e.getKey()), (at == null ? NEWEST : at.json()).toString(), c.id(),
                m == null ? "" : m.id());
        }
        return any;
    }

    /** The person left {@code chatId} read at {@code messageId} ("" its newest) in a window here. */
    private void scrolledHere(String chatId, String messageId) {
        Chat c = svc.chat(chatId);
        String key = c == null ? null : c.prefKey();
        if (key == null) return;
        Message m = messageId.isEmpty() ? null : svc.loaded(chatId, messageId);
        if (messageId.isEmpty()) states.placeByKey(key, NEWEST.toString());
        else if (m != null) states.placeByKey(key, SyncedMessage.of(m).json().toString());
    }

    private static @Nullable JsonNode parsed(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
