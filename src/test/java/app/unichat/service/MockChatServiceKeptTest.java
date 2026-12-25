package app.unichat.service;

import app.unichat.Collected;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The demo started and dropped without being stopped (a test that forgets, a window gone) is let go: its timer's
 * ticks don't keep it, so its thread and the threads of what listens to it end too.
 */
class MockChatServiceKeptTest {
    @Test
    void aDemoStartedAndDroppedIsLetGo() {
        WeakReference<MockChatService> svc = startedAndDropped();
        assertTrue(Collected.collected(svc), "its timer kept the demo, and its thread, for good");
    }

    private static WeakReference<MockChatService> startedAndDropped() {
        MockChatService s = new MockChatService();
        s.start();
        return new WeakReference<>(s);
    }
}
