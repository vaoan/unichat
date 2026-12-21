package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Saving as the window sees it before the app sets the core's: nothing saved, nothing explored, nothing thrown. */
class SavingsTest {
    @AfterEach
    void back() {
        app.unichat.CoreWiring.useTheRealCore();
    }

    @Test
    void theAppsChoiceIsWhatEachServiceGets() {
        MockChatService svc = new MockChatService();
        Savings.use(s -> Saving.NONE);
        assertSame(Saving.NONE, Savings.of(svc));
    }

    @Test
    void noneSavesNothingAndExploresNothing() throws Exception {
        Saving s = Saving.NONE;
        Message m = new Message("m", "c", "s", null, false, Instant.EPOCH);
        Chat chat = new MockChatService().chats().getFirst();
        assertEquals(s.baseFolder(), s.folder(chat));
        assertFalse(s.baseChosen());
        assertFalse(s.hasOwnFolder("c"));
        assertEquals(0, s.setBase(Path.of("x")).get());
        assertEquals(0, s.setOwn(chat, null).get());
        assertFalse(s.saveLink(m, "https://example.invalid").get());
        assertEquals(List.of(), s.said(m).get());
        assertEquals(List.of(), s.olderThan(chat, Instant.EPOCH).get());
        assertEquals(List.of(), s.exploringChats());
        Saving.Exploring e = s.exploring("c");
        assertFalse(e.running());
        assertEquals(1, e.counted(true).saved());
        assertEquals(1, e.counted(false).unavailable());
        s.startNow("c");
        s.wroteBefore("c", "sent", "written");
        s.addArrivalListener(() -> { });
        s.removeArrivalListener(() -> { });
        s.addExploringListener(() -> { });
        s.removeExploringListener(() -> { });
        s.explore("c");
        s.stopExploring("c");
        assertNull(e.now());
    }
}
