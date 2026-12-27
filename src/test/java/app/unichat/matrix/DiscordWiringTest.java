package app.unichat.matrix;

import app.unichat.service.DiscordArchive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Matrix service gives every window the session's archived-servers removals, and lets them act once the cloud is in. */
class DiscordWiringTest {
    @Test
    void theSessionsRemovalsWaitForTheCloudsFirstRound() throws Exception {
        try (RestServer server = new RestServer()) {
            MatrixChatService svc = new MatrixChatService(server.url(), RestServer.ME, "discord-wiring");
            try {
                DiscordArchive a = svc.discordArchive();
                assertNotNull(a);
                assertSame(a, svc.discordArchive(), "the session's one");
                assertFalse(svc.core().preferencesSettled, "not before the cloud's first round");
                app.unichat.SessionCore.settled(svc); // what the session does once its cloud's round is in
                assertTrue(svc.core().preferencesSettled);
            } finally {
                svc.stop();
            }
        }
    }
}
