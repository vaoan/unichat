package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.ui.timeline.ComposerHands.box;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The AI's two buttons beside the box and their keys, pressed as a person does: a draft or a correction lands in the box. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AiPressUiTest {
    private @Nullable PersonWindow window;
    private app.unichat.api.@Nullable Assistant was;
    private final List<String> asked = new CopyOnWriteArrayList<>();

    @BeforeEach
    void open() throws Exception {
        app.unichat.service.compose.AiWriter drafts = p -> {
            asked.add("draft");
            return "Borrador";
        };
        was = AiStandIn.learningWith(drafts); // learning runs in the core, with its own program
        window = PersonWindow.open();
        FxWait.onFx(() -> AiButtons.show(true));
        app.unichat.service.compose.Composing composing = app.unichat.service.WindowViews.of(w().svc).composing();
        composing.useReplyWriter(() -> drafts);
        composing.useFixWriter(() -> p -> {
            asked.add("fix");
            return "Corregido.";
        });
        FxWait.settled();
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (window != null) window.close();
        } finally {
            FxWait.onFx(() -> AiButtons.show(false));
            if (was != null) app.unichat.api.Core.use(was);
        }
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    /** The box emptied (not what's tested), the pointer pressed on it so it has the keyboard. */
    private TextArea emptied() throws InterruptedException {
        TextArea box = box(w());
        FxWait.onFx(box::clear);
        p().press(box);
        return box;
    }

    @Test
    @Covers({"timeline/AiReplyButton.java:AiReplyButton.button", "key:AI_DRAFT"})
    void theDraftButtonAndItsKeyWriteADraftInTheBox() throws Exception {
        TextArea box = emptied();
        Node draft = w().find(".composer-row .ai-button");
        Person.reachable(draft);
        p().press(draft);
        FxWait.until("the draft in the box", () -> "Borrador".equals(box.getText()));

        emptied();
        p().press(w().find("the open chat's row", n -> n.getStyleClass().contains("chat-cell")
                && n.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("selected"))));
        p().shortcut(KeyCode.I);
        FxWait.until("⌘I from the list writes it too", () -> "Borrador".equals(box.getText()));
        FxWait.until("the box has the keyboard to send it", box::isFocused);
        assertTrue(asked.stream().filter("draft"::equals).count() >= 2, String.valueOf(asked));
    }

    @Test
    @Covers({"timeline/AiReplyButton.java:AiReplyButton.button", "key:AI_FIX"})
    void theFixButtonAndItsKeyCorrectWhatsWritten() throws Exception {
        TextArea box = emptied();
        p().type("como estas");
        Node fix = w().find(".composer-row .ai-fix-button");
        Person.reachable(fix);
        p().press(fix);
        FxWait.until("the correction in the box", () -> "Corregido.".equals(box.getText()));

        emptied();
        p().type("otra vez");
        p().shortcut(KeyCode.O);
        FxWait.until("⌘O corrects it too", () -> "Corregido.".equals(box.getText()));
        assertTrue(asked.stream().filter("fix"::equals).count() >= 2, String.valueOf(asked));
    }
}
