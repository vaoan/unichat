package app.unichat.ui.timeline;

import app.unichat.ui.FxWait;
import com.sun.javafx.scene.input.DragboardHelper;
import com.sun.javafx.tk.Toolkit;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;

import java.io.File;
import java.util.List;

/**
 * Files dragged from outside the app and let go over a node, as the platform delivers them: a drag over it, then the drop.
 * The headless platform has no drag and drop from other apps (no desktop, no file manager to drag from, and its robot
 * moves only the pointer), so these events are the one way a test brings files the way a person's drop does.
 */
final class Drops {
    private Drops() {}

    /** What became of the drop of {@code files} on {@code target}'s middle. */
    record Dropped(boolean accepted, boolean completed) {}

    static Dropped of(Node target, List<File> files) throws InterruptedException {
        return FxWait.fx(() -> {
            Dragboard board = DragboardHelper.createDragboard(Toolkit.getToolkit().createLocalClipboard());
            ClipboardContent content = new ClipboardContent();
            content.putFiles(files);
            board.setContent(content);
            DragEvent over = deliver(target, DragEvent.DRAG_OVER, board);
            DragEvent drop = deliver(target, DragEvent.DRAG_DROPPED, board);
            return new Dropped(over.isAccepted(), drop.isDropCompleted());
        });
    }

    private static DragEvent deliver(Node target, EventType<DragEvent> type, Dragboard board) {
        Bounds b = target.getLayoutBounds();
        Point2D scene = target.localToScene(b.getCenterX(), b.getCenterY());
        Point2D screen = target.localToScreen(b.getCenterX(), b.getCenterY());
        DragEvent e = new DragEvent(type, board, scene.getX(), scene.getY(), screen.getX(), screen.getY(), TransferMode.COPY, null, null, null);
        Event.fireEvent(target, e);
        return e;
    }
}
