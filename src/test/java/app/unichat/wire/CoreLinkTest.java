package app.unichat.wire;

import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A window in another process finds the core through the link file the core leaves in the data folder. */
class CoreLinkTest {
    @TempDir Path dir;

    @Test
    void aWindowFindsTheCoreThroughItsLink() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc))) {
            CoreLink.write(dir, server);
            try (WireClient client = CoreLink.connect(dir)) {
                assertEquals(svc.chats().size(), RemoteCore.use(client).chat().chats().size());
            }
            CoreLink.forget(dir);
            assertFalse(Files.exists(dir.resolve(CoreLink.FILE)), "gone with the core");
        }
    }

    /** The link holds the token: only its owner reads it. */
    @Test
    @DisabledOnOs(OS.WINDOWS) // POSIX permissions; Windows' folder is the user's own (AppData)
    void onlyItsOwnerReadsTheLink() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()))) {
            CoreLink.write(dir, server);
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(dir.resolve(CoreLink.FILE)));
        }
    }

    /** No core running: the window says so instead of waiting. */
    @Test
    void noLinkNoCore() {
        assertThrows(java.io.IOException.class, () -> CoreLink.connect(dir));
    }
}
