package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** A wait that, never met, says what it saw last: what a test needs to tell a wrong value from a late one. */
final class Waits {
    private Waits() {}

    /**
     * Until {@code condition}; at JUnit's limit, the failure says {@code seen} as it was at the last look. Both are read
     * on the FX thread in the same turn, so nothing is asked of a UI thread that may be the one stuck.
     */
    static void until(String what, Callable<Boolean> condition, Callable<String> seen) throws InterruptedException {
        AtomicReference<String> last = new AtomicReference<>("(never looked)");
        try {
            FxWait.until(what, () -> {
                last.set(seen.call());
                return condition.call();
            });
        } catch (AssertionError timedOut) {
            throw new AssertionError(timedOut.getMessage() + "; seen: " + last.get(), timedOut);
        } catch (InterruptedException outOfTime) { // JUnit's limit: said before the test's thread ends, nothing asked of the UI thread
            System.err.println("Never came: " + what + "; seen: " + last.get());
            throw outOfTime;
        }
    }

    /**
     * Every press, release and click the showing windows hear from now on: where each went, and whether it got through
     * to the scene unconsumed. What a wait for a press's effect says when it never comes.
     */
    static List<String> mouseHeard() throws InterruptedException {
        List<String> heard = new CopyOnWriteArrayList<>();
        FxWait.onFx(() -> Window.getWindows().stream().filter(Window::isShowing).map(Window::getScene).filter(Objects::nonNull)
                .forEach(s -> listen(s, heard)));
        return heard;
    }

    private static void listen(Scene s, List<String> heard) {
        for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            s.addEventFilter(type, e -> heard.add(e.getEventType() + " on " + path(e.getTarget()) + " at " + Math.round(e.getScreenX())
                    + "," + Math.round(e.getScreenY()) + (e.isStillSincePress() ? " still" : " moved")));
            s.addEventHandler(type, e -> heard.add(e.getEventType() + " got through"));
        }
    }

    /** {@code t} and a few of what holds it, by class and style: enough to tell which control took a press. */
    private static String path(EventTarget t) {
        StringBuilder out = new StringBuilder();
        @Nullable Node n = t instanceof Node node ? node : null;
        for (int i = 0; n != null && i < 5; i++, n = n.getParent()) {
            out.append(i == 0 ? "" : " < ").append(n.getClass().getSimpleName()).append(n.getStyleClass());
        }
        return out.isEmpty() ? String.valueOf(t) : out.toString();
    }
}
