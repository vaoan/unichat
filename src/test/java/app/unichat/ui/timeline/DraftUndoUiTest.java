package app.unichat.ui.timeline;

import app.unichat.ui.FxWait;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ⌘Z after an AI draft brings back what was written before it: a draft can change what the person meant. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class DraftUndoUiTest {
    @Test
    void undoGoesBackToWhatWasWrittenBeforeTheDraft() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        Composer[] composer = new Composer[1];
        MockChatService svc = new MockChatService();
        // The core writes the draft; the box only puts it in as an edit.
        app.unichat.service.WindowViews.ofItsOwn(svc).composing().useReplyWriter(() -> p -> "¡Claro que sí! Nos vemos mañana.");
        TextArea box = FxWait.fx(() -> {
            AiButtons.show(true);
            Composer c = new Composer(svc, x -> { });
            c.setChat("!family:demo");
            composer[0] = c;
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(c), 600, 300));
            stage.show();
            TextArea t = (TextArea) c.lookup(".text-area");
            t.replaceText(0, 0, "dile que sí pero mañana");
            return t;
        });
        FxWait.onFx(() -> ((javafx.scene.control.Button) composer[0].lookup(".ai-button")).fire());
        FxWait.until("the core's draft in the box", () -> FxWait.fx(box::getText).equals("¡Claro que sí! Nos vemos mañana."));
        FxWait.onFx(() -> {
            box.undo();
        });
        assertEquals("dile que sí pero mañana", FxWait.fx(box::getText), "⌘Z: back to what was written");
        FxWait.onFx(() -> {
            box.redo();
        });
        assertEquals("¡Claro que sí! Nos vemos mañana.", FxWait.fx(box::getText), "and ⌘⇧Z: the draft again");
        FxWait.onFx(() -> {
            box.getScene().getWindow().hide();
            AiButtons.show(false);
        });
    }
}
