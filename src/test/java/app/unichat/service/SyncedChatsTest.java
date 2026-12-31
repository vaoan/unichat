package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chats by the key every computer gives them: asked of each key of a round, never the whole list again for each. */
class SyncedChatsTest {
    /** The demo, online, counting how often its whole list is asked for. */
    private static final class Counted extends MockChatService {
        final AtomicInteger lists = new AtomicInteger();

        @Override public ConnectionState connectionState() { return ConnectionState.ONLINE; }

        @Override public List<Chat> chats() {
            lists.incrementAndGet();
            return super.chats();
        }
    }

    @Test
    void aRoundsManyKeysAreAnsweredFromTheListItsStartRead() {
        Counted svc = new Counted();
        SyncedChats chats = new SyncedChats(svc);
        String key = svc.chats().stream().map(Chat::prefKey).filter(k -> k != null).findFirst().orElseThrow();
        var byKey = chats.byKey(); // a round's start
        svc.lists.set(0);
        for (int i = 0; i < 10_000; i++) assertFalse(chats.has("telegram:planted-" + i));
        assertTrue(chats.has(key));
        assertEquals(0, svc.lists.get(), "200 000 keys planted in the account cost a lookup each");
        assertTrue(byKey != null && byKey.containsKey(key));
    }
}
