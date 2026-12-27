package app.unichat.ui.timeline;

import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.control.TextArea;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the box tells the core about the person typing, and that it ends with the window. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ComposerTypingUiTest {
    /** What the core was told, as "chat typing". */
    private final List<String> told = new CopyOnWriteArrayList<>();

    private final MockChatService svc = new MockChatService() {
        @Override public void sendTyping(String chatId, boolean typing) { told.add(chatId + " " + typing); }
    };

    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    private Composer typing(String chat, String text) throws InterruptedException {
        toolkit();
        return FxWait.fx(() -> {
            Composer c = new Composer(svc, x -> { });
            c.setChat(chat);
            ((TextArea) c.lookup(".text-area")).setText(text);
            return c;
        });
    }

    /** What the box told the core has reached it (it goes in order, off the FX thread). */
    private static void told() {
        app.unichat.ui.KeptPlace.flush();
    }

    /**
     * A window gone stops its typing timer, saying typing stopped: the timer never fires later on a core that may be
     * gone by then (a window over the wire whose connection closed).
     */
    @Test
    void aBoxDisposedWhileTypingSaysSoAndLeavesNoTimer() throws Exception {
        Composer composer = typing("!family:demo", "hola");
        told();
        assertEquals(List.of("!family:demo true"), told, "typing, told once");
        FxWait.onFx(composer::dispose);
        told();
        assertEquals(List.of("!family:demo true", "!family:demo false"), told, "and that it stopped, as the box went");
    }

    /** Another chat opened while typing: the first chat hears it stopped; its draft coming back types nothing. */
    @Test
    void anotherChatEndsTheTypingAndADraftLoadedIsntTyping() throws Exception {
        Composer composer = typing("!family:demo", "buenas");
        FxWait.onFx(() -> composer.setChat("!mom:demo"));
        told();
        assertEquals(List.of("!family:demo true", "!family:demo false"), told, "the chat typed in hears it stopped");
        FxWait.onFx(() -> composer.setChat("!family:demo")); // its draft "buenas" comes back
        told();
        assertEquals(List.of("!family:demo true", "!family:demo false"), told, "a draft put back isn't the person typing");
        FxWait.onFx(composer::dispose);
    }
}
