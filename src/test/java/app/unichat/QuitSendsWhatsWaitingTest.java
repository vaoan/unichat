package app.unichat;

import app.unichat.api.FixMode;

import app.unichat.assist.AiSettings;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The core ending sends what's waiting to be corrected, as written, before the service stops: the queue is the core's,
 * so quitting with the window in this program or in its own (the core told to end over the link) loses nothing.
 */
class QuitSendsWhatsWaitingTest {
    @Test
    void theCoreEndingSendsWhatsWaitingAsWritten() {
        Settings.get().setBackend("demo");
        MockChatService svc = new MockChatService();
        svc.noAutoReplies();
        SessionCore session = SessionCore.start(svc);
        try {
            app.unichat.service.compose.Composing core = app.unichat.service.WindowViews.of(svc).composing();
            core.correctNever();
            core.queue("!family:demo", "creo q sí");
            session.stop();
            assertEquals("creo q sí", svc.messages("!family:demo").stream().filter(Message::outgoing).toList().getLast().body());
        } finally {
            svc.stop();
            AiSettings.setFixMode(FixMode.OFF);
        }
    }
}
