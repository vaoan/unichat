package app.unichat;

import app.unichat.api.WindowRoles;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A session that ended, signed out or stopped, is let go whole: what outlives every session (the core's singletons, the
 * media library every session of a data folder shares) keeps nothing of it, so a sign-in after a sign-out never carries
 * the one before, with its chats and caches, for the rest of the run.
 */
class SessionLetGoTest {
    @Test
    void aSessionStoppedIsLetGo() {
        Settings.get().setBackend("demo");
        WeakReference<MockChatService> svc = ended(false);
        assertTrue(Collected.collected(svc), "something that outlives the session kept its service after it stopped");
    }

    @Test
    void aSessionSignedOutIsLetGo() {
        Settings.get().setBackend("demo");
        WeakReference<MockChatService> svc = ended(true);
        assertTrue(Collected.collected(svc), "something that outlives the session kept its service after it signed out");
    }

    /** A session started, a window using it (its picks, its list), then ended; nothing else here holds its service. */
    private static WeakReference<MockChatService> ended(boolean signOut) {
        MockChatService s = new MockChatService();
        SessionCore core = SessionCore.start(s);
        WindowRoles roles = WindowViews.of(s).roles("let-go");
        roles.picks().onChanged(() -> { });
        var _ = roles.picks().groups();
        roles.list().onChanged(() -> { });
        if (signOut) {
            try {
                core.logout().get();
            } catch (Exception e) {
                throw new AssertionError("signing out failed", e);
            }
        } else {
            core.stop();
        }
        return new WeakReference<>(s);
    }
}
