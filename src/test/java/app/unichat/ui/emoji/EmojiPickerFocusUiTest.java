package app.unichat.ui.emoji;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertSame;

/** The picker opens with its search ready to type in: the message box's, and the one to react with. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EmojiPickerFocusUiTest {
    @Test
    void thePickerOpensReadyToSearch() throws Exception {
        opensReadyToSearch(anchor -> EmojiPicker.show(anchor, TestPicks.fresh(), e -> { }));
    }

    @Test
    void thePickerToReactWithOpensReadyToSearch() throws Exception {
        opensReadyToSearch(anchor -> EmojiPicker.showAbove(EmojiPicker.forReaction(anchor, TestPicks.fresh(), e -> { }), anchor));
    }

    private static void opensReadyToSearch(java.util.function.Consumer<Button> open) throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        Button anchor = FxWait.fx(() -> {
            Button b = new Button("😀");
            VBox root = new VBox(b);
            root.setStyle("-fx-padding: 450 0 0 0;"); // room above it for the picker, on the virtual screen
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(root, 400, 500));
            stage.setY(100);
            stage.show();
            return b;
        });
        try {
            FxWait.settled();
            FxWait.onFx(() -> open.accept(anchor));
            FxWait.settled();
            Popup picker = FxWait.fx(() -> (Popup) Window.getWindows().stream()
                    .filter(w -> w instanceof PopupWindow p && p.getOwnerNode() == anchor && p.isShowing()).findFirst().orElseThrow());
            EmojiGrid grid = FxWait.fx(() -> (EmojiGrid) ((VBox) picker.getContent().getFirst()).getChildren().getFirst());
            assertSame(FxWait.fx(grid::searchField), FxWait.fx(() -> picker.getScene().getFocusOwner()), "the search has the keyboard");
            FxWait.onFx(picker::hide);
        } finally {
            FxWait.onFx(() -> Present.of(anchor.getScene()).getWindow().hide());
        }
    }
}
