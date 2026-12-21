package app.unichat;

import app.unichat.service.MockChatService;
import app.unichat.service.Savings;
import app.unichat.settings.Settings;
import app.unichat.wire.CoreLink;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.RemoteCore;
import app.unichat.wire.WireServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window asked for with --window speaks to the core running alone, and keeps its own things apart from the core's. */
class CoreWindowTest {
    @TempDir Path dir;
    private final String dataDir = System.getProperty("unichat.dataDir");

    @AfterEach
    void putBack() {
        System.setProperty("unichat.dataDir", dataDir);
        System.clearProperty(CoreWindow.CORE_DIR);
    }

    @Test
    void theWindowFindsTheCoreInTheDataFolderAndKeepsItsOwnBeside() {
        System.setProperty("unichat.dataDir", dir.toString());
        CoreWindow.fromArguments(new String[] {CoreWindow.ARGUMENT});
        assertEquals(dir, CoreWindow.coreDir(), "the core's folder, where its link is");
        assertEquals(dir.resolve("window"), Settings.dataDir(), "its own settings and log: never two programs writing one file");
    }

    @Test
    void withoutTheArgumentThereIsNoCoreElsewhere() {
        CoreWindow.fromArguments(new String[0]);
        assertNull(CoreWindow.coreDir());
    }

    @Test
    void itSpeaksToTheCoreAndWhatItSavesIsTheCores() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc)); OneInstance running = OneInstance.claim(dir)) {
            assertNotNull(running);
            CoreLink.write(dir, server);
            try (RemoteCore core = CoreWindow.connect(dir)) {
                assertEquals(svc.chats().size(), core.chat().chats().size());
                assertSame(core.saving(), Savings.of(core.chat()), "the window's saving is the core's, through the wire");
            }
        }
    }

    @Test
    void noCoreRunningIsSaid() {
        assertThrows(java.io.IOException.class, () -> CoreWindow.connect(dir));
    }

    /**
     * A core that died without its end (killed, a crash) leaves its link: the port in it may be anyone's now, so a link
     * whose core holds no lock on the folder is not trusted, and goes.
     */
    @Test
    void aLinkLeftByACoreThatDiedIsNotTrusted() throws Exception {
        try (WireServer impostor = WireServer.start(CoreRoles.full(new MockChatService()))) {
            CoreLink.write(dir, impostor);
            assertThrows(java.io.IOException.class, () -> CoreWindow.connect(dir), "no core holds the folder");
            assertFalse(java.nio.file.Files.exists(dir.resolve(CoreLink.FILE)), "the dead core's link goes");
        }
    }

    /** A core alone runs when its link is there and the folder is held: what keeps the one-program app from starting beside it. */
    @Test
    void aCoreRunsWhileItHoldsTheFolderAndLeftItsLink() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()))) {
            CoreLink.write(dir, server);
            assertFalse(CoreWindow.coreRuns(dir), "a link alone: a core that died");
            try (OneInstance running = OneInstance.claim(dir)) {
                assertNotNull(running);
                assertTrue(CoreWindow.coreRuns(dir));
                CoreLink.forget(dir);
                assertFalse(CoreWindow.coreRuns(dir), "the folder held by the one-program app: no core");
            }
        }
    }
}
