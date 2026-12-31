package app.unichat.ui.emoji;

import app.unichat.ui.desktop.AppWindows;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A menu closes with a click outside it or Esc, also while its window isn't the active one (as a test's window never
 * is, and Unichat's often isn't): JavaFX's auto-hide left it open. Real display: the real mouse and keyboard.
 */
// The real mouse and keyboard and macOS activating the app: only on the real display, so only when the person runs it.
@EnabledIfSystemProperty(named = "unichat.realInputTests", matches = "true")
class MenuDismissUiTest {
    private Runnable uninstall = () -> { };

    @AfterEach
    void letGo() throws InterruptedException {
        FxWait.onFx(() -> uninstall.run()); // later tests' windows and menus aren't watched by this one's
    }

    @Test
    void aClickOutsideOrEscapeClosesTheMenu() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("menus");
        app.unichat.model.MediaLibrary library = new app.unichat.model.MediaLibrary(dir.resolve("media-library.json"));
        Stage[] stage = new Stage[1];
        Button emoji = FxWait.fx(() -> {
            Button b = EmojiPicker.button("😀", e -> { }, TestPicks.of(new app.unichat.service.MockChatService(), library), t -> { });
            VBox root = new VBox(b);
            root.setPrefSize(400, 300);
            stage[0] = new Stage();
            stage[0].setScene(new Scene(root));
            stage[0].setX(200);
            stage[0].setY(200);
            stage[0].show();
            uninstall = AppWindows.install(stage[0]);
            return b;
        });
        FxWait.settled();
        for (String how : new String[] {"a click outside", "Esc"}) {
            FxWait.onFx(() -> {
                var p = emoji.localToScreen(5, 5);
                Event.fireEvent(emoji, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, p.getX(), p.getY(), false, null));
            });
            FxWait.until("the menu is open", () -> open() != null);
            FxWait.onFx(() -> {
                Robot r = new Robot();
                if (how.equals("Esc")) {
                    r.keyPress(KeyCode.ESCAPE);
                    r.keyRelease(KeyCode.ESCAPE);
                } else {
                    r.mouseMove(stage[0].getX() + 300, stage[0].getY() + 250);
                    r.mouseClick(MouseButton.PRIMARY);
                }
            });
            FxWait.until(how + " closes it", () -> open() == null);
        }
        FxWait.onFx(stage[0]::hide);
        assertFalse(FxWait.fx(() -> open() != null));
    }

    private static @Nullable ContextMenu open() throws InterruptedException {
        return FxWait.fx(() -> Window.getWindows().stream().filter(w -> w instanceof ContextMenu && w.isShowing())
                .map(w -> (ContextMenu) w).findFirst().orElse(null));
    }
}
