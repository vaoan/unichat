package app.unichat.login;

import app.unichat.support.DevTools;
import app.unichat.support.HeldHandshake;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sign-in gives Chrome's debugging socket {@link ChromeTabs#CONNECT_PATIENCE} to open, and says so after:
 * {@code DevTools.connect} has no deadline of its own since the tests' Chrome took longer than 5 s under load.
 */
class ChromeTabsConnectTest {
    @Test
    void theSignInWaitsForChromesSocketWithADeadline() throws Exception {
        CompletableFuture<DevTools> opened = new CompletableFuture<>();
        try (HeldHandshake chrome = new HeldHandshake()) {
            Thread connecting = Thread.ofPlatform().name("connecting").start(() -> {
                try {
                    opened.complete(ChromeTabs.connect(chrome.url()));
                } catch (IOException | InterruptedException | RuntimeException e) {
                    opened.completeExceptionally(e);
                }
            });
            try {
                while (connecting.isAlive() && !HeldHandshake.waitingOnAFuture(connecting, true)) Thread.onSpinWait();
                assertTrue(HeldHandshake.waitingOnAFuture(connecting, true), "a wait with a deadline, not one for good: " + opened);
            } finally {
                chrome.answer();
                var _ = opened.thenAccept(DevTools::close);
            }
            chrome.left().get(); // opened and closed, or given up and closed: nothing left on the shared client
        }
    }
}
