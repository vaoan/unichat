package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.FixMode;
import app.unichat.assist.AiSettings;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertNull;

/** A text waiting to be corrected before it goes, its row's two buttons pressed: it goes as written, or never. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SendQueuePressUiTest {
    private @Nullable PersonWindow window;
    /** No correction ever ends during a test: the texts wait in the queue for the buttons. */
    private final CountDownLatch never = new CountDownLatch(1);

    @BeforeEach
    void open() throws Exception {
        AiSettings.setFixMode(FixMode.BEFORE);
        window = PersonWindow.open();
        FxWait.onFx(() -> AiButtons.show(true));
        app.unichat.service.WindowViews.of(w().svc).composing().useCorrector(() -> prompt -> {
            try {
                never.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "corregido";
        });
    }

    @AfterEach
    void close() throws Exception {
        never.countDown();
        try {
            if (window != null) window.close();
        } finally {
            AiSettings.setFixMode(FixMode.OFF);
            FxWait.onFx(() -> AiButtons.show(false));
        }
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    /** {@code text} written and sent: it waits in its row above the box. Gives the row's buttons (now, cancel). */
    private List<Node> queued(String text) throws InterruptedException {
        p().press(ComposerHands.box(w()));
        p().type(text);
        p().keys(KeyCode.ENTER);
        Node row = w().find(text + "'s row", n -> n.getStyleClass().contains("send-queue-row")
                && n.lookupAll(".send-queue-text").stream().anyMatch(l -> l instanceof javafx.scene.control.Label lb && lb.getText().contains("«" + text + "»")));
        return FxWait.fx(() -> List.copyOf(row.lookupAll(".icon-button")));
    }

    @Test
    @Covers({"timeline/SendQueueView.java:row.now", "timeline/SendQueueView.java:row.cancel"})
    void sendNowSendsItAsWrittenAndCancelSendsNothing() throws Exception {
        List<Node> first = queued("hola q tal");
        Person.reachable(first.get(0));
        p().press(first.get(0));
        ComposerHands.untilSent(w(), "hola q tal");

        List<Node> second = queued("mejor no");
        Person.reachable(second.get(1));
        p().press(second.get(1));
        FxWait.until("its row goes", () -> w().view.lookupAll(".send-queue-row").isEmpty());
        FxWait.settled();
        assertNull(ComposerHands.sent(w(), "mejor no"), "cancelled: never sent");
    }
}
