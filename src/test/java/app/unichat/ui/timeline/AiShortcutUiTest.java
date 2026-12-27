package app.unichat.ui.timeline;

import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ⌘I writes a draft from anywhere in the window and leaves the focus in the text box; the info panel has ⌘⇧I. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AiShortcutUiTest {
    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }

    private static void press(Node target, boolean shift) throws InterruptedException {
        press(target, KeyCode.I, shift);
    }

    private static void press(Node target, KeyCode code, boolean shift) throws InterruptedException {
        FxWait.onFx(() -> {
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, true, false, true));
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, shift, true, false, true));
        });
    }

    /** The window with a chat open and the AI's buttons shown, the core writing drafts with {@code writer}. */
    private static Scene open(MockChatService svc, app.unichat.service.compose.AiWriter writer) throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        Scene scene = fx(() -> {
            AiButtons.show(true);
            Stage stage = new Stage();
            MainView view = new MainView(svc, stage, () -> { }, url -> { });
            Scene sc = new Scene(view, 1100, 700);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            view.openChatId("!family:demo");
            return sc;
        });
        FxWait.settled(); // the core opens the chat, then the window draws it with its message box
        app.unichat.service.WindowViews.of(svc).composing().useReplyWriter(() -> writer); // the core writes the draft
        FxWait.until("the chat list and the text box show",
                () -> scene.getRoot().lookup(".chat-cell") != null && scene.getRoot().lookup(".composer-row .text-area") != null);
        FxWait.settled();
        return scene;
    }

    @Test
    void theKeyTheCoreNamesWrites() throws Exception {
        CountDownLatch wrote = new CountDownLatch(1);
        app.unichat.service.compose.AiWriter writer = p -> {
            wrote.countDown();
            return "Borrador";
        };
        app.unichat.api.Assistant was = AiStandIn.learningWith(writer);
        MockChatService svc = new MockChatService();
        try {
            app.unichat.ui.MovedKeys.use(java.util.Map.of("Shortcut+I", "Shortcut+J"));
            Scene scene = open(svc, writer);
            TextArea box = fx(() -> (TextArea) scene.getRoot().lookup(".composer-row .text-area"));
            press(box, KeyCode.J, false);
            wrote.await(); // ⌘J, the key the core says writes, did; the window never read which key it was
            FxWait.until("the draft in the box", () -> "Borrador".equals(box.getText()));
        } finally {
            app.unichat.api.Core.use(was);
            FxWait.onFx(() -> AiButtons.show(false));
        }
    }

    private static boolean infoOpen(Scene scene) throws InterruptedException {
        return fx(() -> scene.getRoot().lookupAll(".info-pane").stream().anyMatch(n -> n.isVisible() && n.getScene() != null));
    }

    @Test
    void inTheTextBoxItWritesAndElsewhereItShowsTheInfo() throws Exception {
        CountDownLatch wrote = new CountDownLatch(1);
        app.unichat.service.compose.AiWriter writer = p -> {
            wrote.countDown();
            return "Borrador";
        };
        app.unichat.api.Assistant was = AiStandIn.learningWith(writer); // learning runs in the core, with its own program
        MockChatService svc = new MockChatService();
        try {
            Scene scene = open(svc, writer);
            TextArea box = fx(() -> (TextArea) scene.getRoot().lookup(".composer-row .text-area"));
            assertFalse(infoOpen(scene));

            Node elsewhere = fx(() -> scene.getRoot().lookup(".chat-cell"));
            FxWait.onFx(elsewhere::requestFocus);
            press(elsewhere, false);
            wrote.await(); // from anywhere in the window
            assertFalse(infoOpen(scene), "the info panel stays as it was");
            FxWait.until("the draft in the box", () -> "Borrador".equals(box.getText()));
            FxWait.until("the focus in the box, ready for Enter", () -> box.isFocused() || scene.getFocusOwner() == box);

            press(scene.getRoot(), true);
            assertTrue(infoOpen(scene), "the info panel has its own key");
            press(box, true);
            assertFalse(infoOpen(scene), "also from the text box");

            FxWait.onFx(() -> AiButtons.show(false));
            press(box, false);
            assertFalse(infoOpen(scene), "with the AI off, nothing");
        } finally {
            app.unichat.api.Core.use(was);
        }
    }
}
