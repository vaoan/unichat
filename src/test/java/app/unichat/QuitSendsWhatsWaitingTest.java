package app.unichat;

import app.unichat.api.FixMode;

import app.unichat.assist.AiSettings;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Quitting or logging out sends what's waiting to be corrected, as written, before the service stops. */
class QuitSendsWhatsWaitingTest {
    @Test
    void whatsWaitingGoesAsWritten() {
        MockChatService svc = new MockChatService();
        svc.noAutoReplies();
        try {
            app.unichat.service.compose.Composing core = app.unichat.service.WindowViews.ofItsOwn(svc).composing();
            core.correctNever();
            core.queue("!family:demo", "creo q sí");
            UnichatApp.sendWhatsWaiting(svc);
            assertEquals("creo q sí", svc.messages("!family:demo").stream().filter(Message::outgoing).toList().getLast().body());
        } finally {
            svc.stop();
            AiSettings.setFixMode(FixMode.OFF);
        }
    }
}
