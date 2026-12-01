package app.unichat.ui;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static app.unichat.ui.TimelineWindow.CHAT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message of mine the bridge couldn't send for now says so under it in the person's words ("Esperando conexión…"),
 * then, if it never went, why ("No se pudo enviar: sin conexión con Discord"), never the bridge's technical text.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SendNoteUiTest {
    @SuppressWarnings("NullAway.Init") // each test opens it
    private TimelineWindow w;

    @BeforeAll
    static void toolkit() throws Exception { TimelineWindow.toolkit(); }

    @AfterEach
    void close() throws Exception { if (w != null) w.close(); }

    @Test
    void aMessageWaitingForTheConnectionAndThenFailedSaysWhyUnderIt() throws Exception {
        w = TimelineWindow.open(1);
        w.svc.sendText(CHAT, "hola", null).get();
        Message mine = w.newest();
        // The demo moves what's sent on to read by itself: the note goes on once it's done.
        FxWait.until("the demo is done with it", () -> mine.status() == MessageStatus.READ);
        mine.setStatus(MessageStatus.SENDING, "Esperando conexión…");
        w.svc.receive(CHAT, "something new, so the chat redraws");
        FxWait.until("the note is drawn", () -> noteOf(w.list()) != null);
        assertEquals("Esperando conexión…", note());

        mine.setStatus(MessageStatus.FAILED, "No se pudo enviar: sin conexión con Discord");
        w.svc.receive(CHAT, "again");
        FxWait.until("the reason is drawn", () -> "No se pudo enviar: sin conexión con Discord".equals(noteOf(w.list())));
        boolean[] look = FxWait.fx(() -> {
            Label l = (Label) Present.of(w.list().lookup(".bubble.out .send-note"));
            return new boolean[] {l.getStyleClass().contains("send-note-failed"), l.isWrapText()};
        });
        assertTrue(look[0], "a failure stands out");
        assertTrue(look[1], "it wraps inside the bubble at a large text size rather than widening it");

        mine.setStatus(MessageStatus.SENT);
        w.svc.receive(CHAT, "once more");
        FxWait.until("a message that went has no note", () -> noteOf(w.list()) == null);
    }

    private static @org.jspecify.annotations.Nullable String noteOf(javafx.scene.Node list) {
        Label l = (Label) list.lookup(".bubble.out .send-note");
        return l == null ? null : l.getText();
    }

    private @org.jspecify.annotations.Nullable String note() throws InterruptedException {
        return FxWait.<@org.jspecify.annotations.Nullable String, RuntimeException>fx(() -> noteOf(w.list()));
    }
}
