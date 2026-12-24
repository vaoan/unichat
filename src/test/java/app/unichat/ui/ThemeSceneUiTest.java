package app.unichat.ui;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A closed window's scene is let go: the theme kept every scene it styled, and a window closed keeps its scene, so each
 * photo viewer, video, toast and settings window ever opened stayed in memory (80 test windows ran the run out of heap).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ThemeSceneUiTest {
    @Test
    void aClosedWindowsSceneIsLetGoAndOneShownAgainIsStyledAgain() throws Exception {
        TimelineWindow.toolkit();
        int before = FxWait.fx(Theme::registered);
        List<Stage> stage = new ArrayList<>(); // emptied at the end, so nothing of the test holds the window
        WeakReference<Scene> scene = FxWait.fx(() -> {
            Stage shown = new Stage();
            stage.add(shown);
            shown.setOpacity(0);
            Scene sc = new Scene(new StackPane(), 200, 100);
            Theme.register(sc); // before the window, as the app does
            shown.setScene(sc);
            shown.show();
            return new WeakReference<>(sc);
        });
        assertEquals(before + 1, FxWait.fx(Theme::registered), "followed while it shows");

        FxWait.onFx(stage.getFirst()::hide);
        assertEquals(before, FxWait.fx(Theme::registered), "let go when hidden");
        FxWait.onFx(stage.getFirst()::show);
        assertEquals(before + 1, FxWait.fx(Theme::registered), "shown again (from the tray): followed again");

        FxWait.onFx(() -> {
            stage.getFirst().close();
            stage.clear();
        });
        FxWait.settled();
        FxWait.until("the closed window's scene is collected", () -> app.unichat.Collected.gone(scene));
    }
}
