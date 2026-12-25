package app.unichat.service;

import app.unichat.Collected;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A service's upload queue never keeps the service alive. */
class UploadQueueKeptTest {
    @Test
    void aServiceDroppedIsLetGoWithItsQueue() {
        WeakReference<MockChatService> svc = dropped();
        assertTrue(Collected.collected(svc), "the registry kept the service its queue sends through");
    }

    private static WeakReference<MockChatService> dropped() {
        MockChatService s = new MockChatService();
        var _ = UploadQueue.of(s);
        return new WeakReference<>(s);
    }
}
