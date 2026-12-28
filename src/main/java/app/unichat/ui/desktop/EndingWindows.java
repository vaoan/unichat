package app.unichat.ui.desktop;

import javafx.application.Platform;
import javafx.stage.Window;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The program's windows taken away before it ends by itself (starting again, {@code Recovery}): while the JVM ends,
 * JavaFX's own shutdown hook takes the drawing away, and a window still up took the person's clicks with nothing left to
 * draw them ("GraphicsPipeline.getPipeline() is null" at every mouse move, the window frozen until the JVM was gone).
 */
public final class EndingWindows {
    private EndingWindows() {}

    /**
     * Hides every window on the FX thread (at once when called there) and waits for it at most {@code within}: an FX
     * thread that no longer answers (the reason to start again, often) never holds the ending. Whether they went in time.
     */
    public static boolean hideAll(Duration within) throws InterruptedException {
        if (Platform.isFxApplicationThread()) {
            hideNow();
            return true;
        }
        CountDownLatch hidden = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                hideNow();
            } finally {
                hidden.countDown();
            }
        });
        return hidden.await(within.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Each window on its own: one whose hiding throws (its own onHidden) never keeps the others up. */
    private static void hideNow() {
        for (Window w : List.copyOf(Window.getWindows())) {
            try {
                w.hide();
            } catch (RuntimeException e) {
                System.err.println("A window didn't hide before starting again: " + e);
            }
        }
    }
}
