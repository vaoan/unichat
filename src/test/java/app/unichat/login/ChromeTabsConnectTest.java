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
    /** Whether the sign-in's connect ended saying Chrome's socket didn't open. */
    private static boolean unreachable(CompletableFuture<DevTools> opened) {
        return opened.isCompletedExceptionally() && opened.exceptionNow() instanceof IOException e
                && e.getCause() instanceof DevTools.Unreachable;
    }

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
                boolean timed = false;
                while (connecting.isAlive() && !timed) timed = HeldHandshake.waitingOnAFuture(connecting, true);
                // Seen waiting with its deadline, or already past it (a loaded machine): either is a wait with a deadline.
                assertTrue(timed || unreachable(opened), "a wait with a deadline, not one for good: " + opened);
            } finally {
                chrome.answer();
                var _ = opened.thenAccept(DevTools::close);
            }
            chrome.left().get(); // opened and closed, or given up and closed: nothing left on the shared client
        }
    }
}
