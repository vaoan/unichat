package app.unichat.ui.timeline;

import app.unichat.ui.FxWait;
import com.sun.javafx.scene.input.DragboardHelper;
import com.sun.javafx.tk.TKClipboard;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.util.Pair;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
            Dragboard board = DragboardHelper.createDragboard(new Carried());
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

    /**
     * What a drag from another app carries, copied: the toolkit's own local clipboard can't stand in, it has no transfer
     * modes and says so by throwing when a target accepts the drag.
     */
    private static final class Carried implements TKClipboard {
        private final Map<DataFormat, Object> content = new HashMap<>();
        private @org.jspecify.annotations.Nullable Image view;
        private double viewX;
        private double viewY;

        @Override public Set<DataFormat> getContentTypes() { return Set.copyOf(content.keySet()); }

        @SafeVarargs
        @Override public final boolean putContent(Pair<DataFormat, Object>... put) {
            content.clear();
            for (Pair<DataFormat, Object> p : put) content.put(p.getKey(), p.getValue());
            return true;
        }

        @Override public @org.jspecify.annotations.Nullable Object getContent(DataFormat f) { return content.get(f); }

        @Override public boolean hasContent(DataFormat f) { return content.containsKey(f); }

        @Override public Set<TransferMode> getTransferModes() { return Set.of(TransferMode.COPY); }

        @Override public void setDragView(Image image) { view = image; }

        @Override public void setDragViewOffsetX(double x) { viewX = x; }

        @Override public void setDragViewOffsetY(double y) { viewY = y; }

        @Override public @org.jspecify.annotations.Nullable Image getDragView() { return view; }

        @Override public double getDragViewOffsetX() { return viewX; }

        @Override public double getDragViewOffsetY() { return viewY; }
    }
}
