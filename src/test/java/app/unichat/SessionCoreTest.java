package app.unichat;

import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.service.Session;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session as the core runs it, with or without a window: started, watched, ended. */
class SessionCoreTest {
    @Test
    void theDemoRunsWithNoCloudAndSigningOutForgetsTheSession() throws Exception {
        Settings.get().setBackend("demo");
        SessionCore core = SessionCore.start(new MockChatService());
        assertNull(core.cloud(), "the demo's made-up chats never reach the person's cloud");
        boolean[] after = new boolean[1];
        core.afterLogout(() -> after[0] = true);
        core.logout().get();
        assertTrue(after[0], "what comes after (a core alone ends) once it's signed out");
        assertNull(Settings.get().backend(), "nothing is restored on the next start");
    }

    /** What the chats save is told to whoever watches, and to the last one only. */
    @Test
    void whatTheChatsSaveIsToldToTheWindowWatching() throws Exception {
        MockChatService svc = new MockChatService();
        SessionCore core = SessionCore.start(svc);
        try {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<String> told = new CompletableFuture<>();
            core.onShown(new Session.Shown() {
                @Override public void downloadsDone(int saved, Chat chat) { first.complete(chat.id()); }
            });
            core.onShown(new Session.Shown() {
                @Override public void downloadsDone(int saved, Chat chat) { told.complete(saved + " " + chat.id()); }
            });
            Chat chat = svc.chats().getFirst();
            core.saving().finished(2, chat);
            assertEquals("2 " + chat.id(), told.get());
            assertFalse(first.isDone(), "the window before it no longer watches");
        } finally {
            core.stop();
        }
    }
}
