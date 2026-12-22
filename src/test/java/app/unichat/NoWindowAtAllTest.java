package app.unichat;

import app.unichat.api.Notice;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.JavaWindowOpener;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.settings.Settings;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec §10's proof: the core alone, with no window at all, is the whole Unichat. A message is noticed and counted with
 * no window, and a window that comes later finds the chat, the draft and the place the last one left.
 */
class NoWindowAtAllTest {
    @AfterEach
    void nothingLeft() {
        Settings.get().clearSession();
        WindowStates.flushShared();
    }

    @Test
    void theCoreAloneIsUnichat() throws Exception {
        ScriptedChatService svc = new ScriptedChatService();
        CoreMainTest.Told system = new CoreMainTest.Told();
        try (CoreMain.Running core = new CoreMain.Running(svc, system)) {
            Chat chat = svc.chats().stream().filter(c -> !c.archived() && !c.muted() && !c.space()
                    && !c.bridgeBot() && !c.lowPriority() && !c.isUnread()).findFirst().orElseThrow();
            int before = system.counts.take();

            svc.receive(chat.id(), "hola"); // no window anywhere
            Notice n = system.shown.take();
            assertEquals(Notice.Kind.MESSAGE, n.kind());
            assertEquals(chat.id(), n.chatId());
            assertTrue(system.counts.take() > before, "the count follows with no window");

            try (WireClient first = WireClient.connect(core.server().address(), core.server().token(), JavaWindowOpener.ID)) {
                WindowState place = first.role(CoreRoles.WINDOW, WindowState.class);
                place.open(chat.id());
                place.setDraft(chat.id(), "a medio escribir");
                place.scrolledTo(chat.id(), "$read-up-to-here");
            } // the window ends: its process would be gone

            try (WireClient again = WireClient.connect(core.server().address(), core.server().token(), JavaWindowOpener.ID)) {
                WindowState place = again.role(CoreRoles.WINDOW, WindowState.class);
                assertEquals(chat.id(), place.place().chatId(), "the chat that was open");
                assertEquals("a medio escribir", place.draft(chat.id()));
                assertEquals("$read-up-to-here", place.scrolled(chat.id()));
            }
        }
    }
}
