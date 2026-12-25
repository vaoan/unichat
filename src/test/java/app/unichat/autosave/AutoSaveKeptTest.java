package app.unichat.autosave;

import app.unichat.Collected;
import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A service's autosave lives as long as the service, and never keeps it alive. */
class AutoSaveKeptTest {
    @Test
    void aServiceDroppedIsLetGoWithItsAutoSave() {
        WeakReference<MockChatService> svc = dropped();
        assertTrue(Collected.collected(svc), "the registry kept the service its autosave points at");
    }

    private static WeakReference<MockChatService> dropped() {
        MockChatService s = new MockChatService();
        var _ = AutoSave.of(s);
        return new WeakReference<>(s);
    }
}
