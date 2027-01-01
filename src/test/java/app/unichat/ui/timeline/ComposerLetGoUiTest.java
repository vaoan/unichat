package app.unichat.ui.timeline;

import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
import javafx.scene.control.TextArea;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A box let go hears nothing app-wide any more: the AI's buttons turning made every box not yet collected ask the core
 * again, and over the wire a closed window's connection threw on the UI thread (CI's AiPressUiTest, 2026-12-31).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ComposerLetGoUiTest {
    @BeforeAll
    static void toolkit() throws Exception {
        PersonWindow.toolkit();
    }

    @AfterEach
    void aiOff() throws Exception {
        FxWait.onFx(() -> AiButtons.show(false));
    }

    private static String placeholder(Composer c) {
        return ((TextArea) app.unichat.Present.of(c.lookup(".composer-input"))).getPromptText();
    }

    @Test
    void aBoxLetGoNoLongerHearsTheAiButtonsTurn() throws Exception {
        MockChatService svc = new MockChatService();
        Composer gone = FxWait.fx(() -> new Composer(svc, x -> { }));
        Composer live = FxWait.fx(() -> new Composer(svc, x -> { }));
        FxWait.onFx(() -> {
            gone.setChat(PersonWindow.FAMILY);
            live.setChat(PersonWindow.FAMILY);
        });
        String before = FxWait.fx(() -> placeholder(gone));
        FxWait.onFx(gone::dispose);
        FxWait.onFx(() -> AiButtons.show(true));
        try {
            assertNotEquals(before, FxWait.fx(() -> placeholder(live)), "precondition: a box in use asks the core again as the AI turns");
            assertEquals(before, FxWait.fx(() -> placeholder(gone)), "the box let go asked nothing");
        } finally {
            FxWait.onFx(live::dispose);
        }
    }

    /** Held only weakly by what it hears: a box in use that lost its listeners to a collection stopped hearing. */
    @Test
    void aBoxInUseStillHearsTheAiButtonsTurnAfterACollection() throws Exception {
        MockChatService svc = new MockChatService();
        Composer live = FxWait.fx(() -> new Composer(svc, x -> { }));
        FxWait.onFx(() -> live.setChat(PersonWindow.FAMILY));
        String before = FxWait.fx(() -> placeholder(live));
        // A collection ran: an object nothing holds is gone, and with it every weak reference's of the same pause.
        assertTrue(app.unichat.Collected.collected(new java.lang.ref.WeakReference<>(new Object())), "a collection ran");
        try {
            FxWait.onFx(() -> AiButtons.show(true));
            assertNotEquals(before, FxWait.fx(() -> placeholder(live)), "the box in use asked the core again as the AI turned");
        } finally {
            FxWait.onFx(live::dispose);
        }
    }
}
