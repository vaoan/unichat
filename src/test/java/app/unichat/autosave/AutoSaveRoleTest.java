package app.unichat.autosave;

import app.unichat.service.MockChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The window's saving is the core's: each service's own AutoSave, its folders the ones saving uses. */
class AutoSaveRoleTest {
    @Test
    void eachServiceGetsItsOwnAutoSave() {
        MockChatService svc = new MockChatService();
        assertSame(AutoSave.of(svc), Savings.of(svc));
    }

    @Test
    void theFoldersAreTheOnesSavingWritesTo() {
        Saving s = AutoSave.of(new MockChatService());
        assertEquals(SaveFolders.base(), s.baseFolder());
        assertEquals(SaveFolders.baseChosen(), s.baseChosen());
        assertFalse(s.hasOwnFolder("no-such-chat"));
    }

    /** What other computers' texts arriving is told to, until it's removed: an add and a remove, as any window can. */
    @Test
    void anArrivalIsToldToEachListenerUntilItsRemoved() {
        AutoSave a = AutoSave.of(new MockChatService());
        int[] told = new int[1];
        Runnable l = () -> told[0]++;
        a.addArrivalListener(l);
        a.textsArrived(java.util.Set.of());
        assertEquals(1, told[0]);
        a.removeArrivalListener(l);
        a.textsArrived(java.util.Set.of());
        assertEquals(1, told[0], "not after it's removed");
    }
}
