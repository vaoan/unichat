package app.unichat.service;

import app.unichat.model.Chat;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * How far the person read each chat, as the cloud carries it to their other computers (receipts are each computer's
 * own server's): by the chat's key ({@link SyncedChats}), the newest message of a chat with nothing unread here
 * ({@link SyncedMessage}). Never a removal: a chat unread here, muted or archived (nothing counted there to read) says
 * nothing. One that came is read here privately ({@link ChatService#markReadUpTo}), only in a chat with something
 * counted unread and nothing newer than that message: what came after it is never read for the person.
 */
public final class SyncedReads {
    private final ChatService svc;
    private final SyncedChats chats;

    public SyncedReads(ChatService svc) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
    }

    /** Each chat read here to its newest message, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return null;
        Map<String, JsonNode> out = new TreeMap<>();
        byKey.forEach((key, c) -> {
            if (!counted(c) && !c.markedUnread() && !c.muted() && !c.archived() && !c.lastActivity().equals(Instant.EPOCH)) {
                out.put(key, SyncedMessage.newestOf(c).json());
            }
        });
        return out;
    }

    /** Never: a read is never taken back, and a chat not read here says nothing. */
    public boolean knows(String key) {
        return false;
    }

    /** Each chat read here as far as another computer read it, where nothing came after; whether any was. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        boolean any = false;
        for (var e : changes.entrySet()) {
            Chat c = byKey.get(e.getKey());
            SyncedMessage read = SyncedMessage.read(e.getValue());
            if (c == null || read == null || !counted(c) || !read.covers(SyncedMessage.newestOf(c))) continue;
            svc.markReadUpTo(c.id(), read.sent());
            any = true;
        }
        return any;
    }

    private static boolean counted(Chat c) {
        return c.unreadCount() > 0 || c.mentionCount() > 0;
    }
}
