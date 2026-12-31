package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Message;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** How far each chat was read, as another computer's comes: read here only where something is unread. */
class SyncedReadsTest {
    private final List<String> reads = new ArrayList<>();
    private final MockChatService svc = new MockChatService() {
        @Override public ConnectionState connectionState() { return ConnectionState.ONLINE; }

        @Override public CompletableFuture<Boolean> markReadUpTo(String chatId, String messageId) {
            reads.add(chatId + " " + messageId);
            return super.markReadUpTo(chatId, messageId);
        }
    };

    /** A chat marked unread, its counts none (one came as its receipt went): a read as far as its newest reads it. */
    @Test
    void aChatOnlyMarkedUnreadIsReadByAReadAsFarAsItsNewest() {
        SyncedReads synced = new SyncedReads(svc);
        Chat c = svc.chats().stream().filter(x -> x.prefKey() != null && SyncedMessage.newestIncoming(svc.messages(x.id())) != null)
            .findFirst().orElseThrow();
        Message newest = app.unichat.Present.of(SyncedMessage.newestIncoming(svc.messages(c.id())));
        c.setUnreadCount(0);
        c.setMentionCount(0);
        c.setMarkedUnread(true);
        synced.adopt(Map.of(app.unichat.Present.of(c.prefKey()), SyncedMessage.of(newest).json()));
        assertEquals(List.of(c.id() + " " + newest.id()), reads);
        assertFalse(app.unichat.Present.of(svc.chat(c.id())).isUnread());
    }
}
