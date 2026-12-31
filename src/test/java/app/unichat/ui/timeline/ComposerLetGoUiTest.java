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
}
