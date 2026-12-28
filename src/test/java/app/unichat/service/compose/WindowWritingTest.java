package app.unichat.service.compose;

import app.unichat.model.Message;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Corregir con IA" on a message: only one of mine, still there, the core's copy of it, ever goes to be corrected. */
class WindowWritingTest {
    static final class Said extends ScriptedChatService {
        void say(String chatId, Message m) { messages.computeIfAbsent(chatId, k -> new ArrayList<>()).add(m); }
    }

    private final Said svc = new Said();
    private final WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.systemUTC());

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void onlyAMessageOfMineStillThereIsCorrected() {
        String chat = svc.chats().getFirst().id();
        Message theirs = new Message("$theirs", chat, "@ana", "Ana", false, Instant.EPOCH);
        Message gone = new Message("$gone", chat, "@me", "Yo", true, Instant.EPOCH);
        gone.setDeleted(true);
        svc.say(chat, theirs);
        svc.say(chat, gone);
        AtomicInteger asked = new AtomicInteger();
        WindowWriting writing = new WindowWriting(svc, () -> {
            asked.incrementAndGet();
            throw new AssertionError("nothing to correct");
        }, ((WindowWriting) views.composing().writing("w")).ai());
        for (String id : new String[] {"$theirs", "$gone", "$never"}) assertTrue(writing.fixMessage(chat, id).isDone(), id);
        assertEquals(0, asked.get(), "someone else's, a deleted one or one not loaded never reaches the corrections");
    }
}
