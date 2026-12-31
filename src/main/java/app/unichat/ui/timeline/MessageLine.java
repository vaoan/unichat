package app.unichat.ui.timeline;

import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.stage.PopupWindow;
import javafx.stage.WindowEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A message's row in the timeline, with its action buttons: visible on hover, when selected, always if so chosen, or while
 * a popup they opened is open.
 */
final class MessageLine extends HBox {
    private final Node actions;
    private boolean hovered;
    /** What the bar opened and is open: a popup closes when the node it's anchored to stops showing, so the bar stays. */
    private final List<PopupWindow> open = new ArrayList<>();

    MessageLine(Node actions) {
        super(6);
        this.actions = actions;
        setFillHeight(false); // or the hover actions stretch to a tall message's whole height
        showActions(false);
        setOnMouseEntered(e -> {
            hovered = true;
            showActions(inSelectedCell());
        });
        setOnMouseExited(e -> {
            hovered = false;
            showActions(inSelectedCell());
        });
    }

    /** Never while picking messages ({@link MessageSelection}): a click there only picks. */
    void showActions(boolean selected) {
        // The pointer passing over a row is drawing: the setting is the core's look, held (Theme), never asked here.
        app.unichat.support.Drawing.run(() -> actions.setVisible(!picking() && (selected || app.unichat.ui.Theme.alwaysShowActions()
                || hovered || !open.isEmpty())));
    }

    /**
     * Shows {@code popup} by {@code show}, anchored in a row's bar ({@code anchor} inside it): the bar stays while it's open,
     * since a popup closes as soon as its anchor stops showing, and the pointer leaves the row on its way to the popup (on
     * Windows as the popup opens, before {@code show} returns). One popup from a bar at a time: what it had open closes.
     */
    static void openFrom(Node anchor, PopupWindow popup, Runnable show) {
        MessageLine line = Objects.requireNonNull(of(anchor), "a bar's popup opens from inside its row");
        List<PopupWindow> before = List.copyOf(line.open);
        line.open.add(popup); // first: the new one keeps the bar while the old ones close and while it opens
        popup.addEventHandler(WindowEvent.WINDOW_HIDDEN, e -> line.closed(popup));
        before.forEach(PopupWindow::hide);
        try {
            show.run();
        } finally {
            if (!popup.isShowing()) line.closed(popup); // it didn't open: nothing will say it closed
        }
    }

    /** {@code popup} closed: the bar shows or not as the row is now. */
    private void closed(PopupWindow popup) {
        if (open.remove(popup)) showActions(inSelectedCell());
    }

    /** The row {@code n} is in, or null. */
    private static @Nullable MessageLine of(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (at instanceof MessageLine l) return l;
        return null;
    }

    private boolean picking() {
        ListCell<?> cell = cell();
        return cell != null && cell.getListView() != null && cell.getListView().getStyleClass().contains("picking");
    }

    private boolean inSelectedCell() {
        ListCell<?> cell = cell();
        return cell != null && cell.isSelected();
    }

    /** The list cell it's in: its parent, or further up when a range's markers wrap it. */
    private @Nullable ListCell<?> cell() {
        for (javafx.scene.Parent p = getParent(); p != null; p = p.getParent()) if (p instanceof ListCell<?> c) return c;
        return null;
    }
}
