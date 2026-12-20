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
}
