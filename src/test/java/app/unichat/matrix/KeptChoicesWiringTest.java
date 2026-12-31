package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.service.Changes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Matrix service keeps what the cloud carries of the person's choices: a chat deleted or left here is kept by its
 * key, and the Discord servers chosen are its Discord servers' own.
 */
class KeptChoicesWiringTest {
    @Test
    void aChatLeftHereIsKeptByItsKeyAndTheServersAreTheBridges() throws Exception {
        try (RestServer server = new RestServer()) {
            server.initialSync = RestServer.sync(RestServer.telegramGroup("!tg:example.org"), RestServer.botRoom());
            MatrixChatService svc = new MatrixChatService(server.url(), RestServer.ME, "kept-choices");
            Changes changes = Changes.of(svc);
            svc.start();
            try {
                // Online too: the chats' keys are known only then (SyncedChats), and a chat left before is kept by none.
                changes.until("the first sync dispatched, online", () -> svc.chat("!tg:example.org") != null
                        && svc.connectionState() == app.unichat.model.ConnectionState.ONLINE);
                String key = Present.of(Present.of(svc.chat("!tg:example.org")).prefKey());
                svc.leaveChat("!tg:example.org").get();
                assertNull(svc.chat("!tg:example.org"));
                assertTrue(Present.of(svc.leftChats().here()).containsKey(key), "kept for the person's other computers");
                assertSame(svc.discordServers(), svc.discordServers());
            } finally {
                svc.stop();
            }
        }
    }
}
