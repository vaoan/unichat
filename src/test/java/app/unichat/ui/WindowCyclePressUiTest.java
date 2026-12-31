package app.unichat.ui;

import app.unichat.ui.desktop.AppWindows;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


/** The shortcut with ` (or the key beside Z) goes from one of Unichat's windows to the next, pressed on the keyboard. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowCyclePressUiTest {
    /** The window keys are watched once for the whole run, as the app does at its start. */

    private @Nullable PersonWindow w;
    private @Nullable Stage photo;
    private Runnable uninstall = () -> { };

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            uninstall.run(); // the next tests' windows and menus aren't watched by this one's
            if (photo != null) photo.close();
        });
        if (w != null) w.close();
    }

    @Test
    @Covers({"key:NEXT_WINDOW", "key:PREVIOUS_WINDOW"})
    void theShortcutAndItsShiftGoToTheOtherWindow() throws Exception {
        PersonWindow pw = PersonWindow.open();
        w = pw;
        Stage other = FxWait.fx(() -> {
            uninstall = AppWindows.install(pw.stage);
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new StackPane(), 300, 200));
            s.setX(600);
            s.setY(150);
            s.setTitle("photo");
            s.show();
            return s;
        });
        photo = other;
        FxWait.onFx(() -> {
            pw.stage.toFront();
            pw.stage.requestFocus();
        });
        FxWait.until("the main window has the keyboard", pw.stage::isFocused);
        pw.person.shortcut(KeyCode.BACK_QUOTE);
        FxWait.until("the other window comes forward", other::isFocused);
        pw.person.shortcut(KeyCode.SHIFT, KeyCode.BACK_QUOTE);
        FxWait.until("and back to the main one", pw.stage::isFocused);
    }
}
