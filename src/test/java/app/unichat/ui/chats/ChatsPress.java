package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.ListCell;
import org.jspecify.annotations.Nullable;

/** What the chat column's pressing tests look up on screen, as a person finds it. */
final class ChatsPress {
    private ChatsPress() {}

    /**
     * The drawn row {@code id} (a chat, a folder, a server) of the list with style class {@code list} (".chat-list"), waited
     * for, in sight: the wheel turned over the list until it is, as a person brings a row below its end into view.
     */
    static Node row(PersonWindow w, String list, String id) throws InterruptedException {
        Node[] at = {cellOf(w, list, id)};
        Node view = FxWait.fx(() -> {
            Node p = at[0];
            while (p != null && !(p instanceof javafx.scene.control.ListView<?>)) p = p.getParent();
            return Present.of(p);
        });
        w.person.wheelUntil(view, 1, () -> {
            at[0] = foundCell(w, list, id, at[0]);
            return inSight(at[0], view);
        }, () -> distance(at[0], view), () -> list + " row of " + id);
        return at[0];
    }

    private static Node cellOf(PersonWindow w, String list, String id) throws InterruptedException {
        return w.find(list + " row of " + id, n -> isRow(n, list, id));
    }

    /** The cell drawing row {@code id} now (cells are reused as the list scrolls), else {@code last}. FX thread. */
    private static Node foundCell(PersonWindow w, String list, String id, Node last) {
        return w.view.lookupAll(".list-cell").stream().filter(n -> isRow(n, list, id) && PersonWindow.shown(n)).findFirst().orElse(last);
    }

    /**
     * Whether {@code n} is the cell drawing row {@code id} now: its item, at its own index in its list (a cell the list
     * has set aside keeps its last item and its place, drawn over by the one that took the row on).
     */
    private static boolean isRow(Node n, String list, String id) {
        return n instanceof ListCell<?> c && c.getItem() instanceof app.unichat.api.ChatList.Row r && r.id().equals(id) && inside(n, list.substring(1))
                && c.getListView() != null && c.getIndex() >= 0 && c.getIndex() < c.getListView().getItems().size()
                && c.getListView().getItems().get(c.getIndex()) == r;
    }

    /** Whether {@code n}'s middle is inside {@code view} (the list's visible area). FX thread. */
    private static boolean inSight(Node n, Node view) {
        javafx.geometry.Bounds v = view.localToScreen(view.getLayoutBounds());
        javafx.geometry.Bounds b = n.localToScreen(n.getBoundsInLocal());
        return v != null && b != null && v.contains(b.getCenterX(), b.getCenterY());
    }

    private static double distance(Node n, Node view) {
        javafx.geometry.Bounds v = view.localToScreen(view.getLayoutBounds());
        javafx.geometry.Bounds b = n.localToScreen(n.getBoundsInLocal());
        return v == null || b == null ? 0 : Math.abs(b.getCenterY() - v.getCenterY());
    }

    /** The drawn row of {@code list} whose title is {@code title}. */
    static Node rowTitled(PersonWindow w, String list, String title) throws InterruptedException {
        return w.find(list + " row \"" + title + "\"", n -> n instanceof ListCell<?> c && c.getItem() instanceof app.unichat.api.ChatList.Row r
                && r.title().equals(title) && inside(n, list.substring(1)));
    }

    /** The rail's button whose name (its tooltip) is {@code label}, or starts with it (a network's says its state after). */
    static Node rail(PersonWindow w, String label) throws InterruptedException {
        return w.find("the rail's " + label, n -> n.getStyleClass().contains("rail-button") && n instanceof Control c
                && c.getTooltip() != null && c.getTooltip().getText() != null && c.getTooltip().getText().startsWith(label));
    }

    /** Whether {@code n} is inside a node of style class {@code styleClass}. */
    static boolean inside(@Nullable Node n, String styleClass) {
        return PersonWindow.within(n, p -> p.getStyleClass().contains(styleClass));
    }

    /** The list's place as the window last drew it. */
    static app.unichat.api.WindowState.Place place(PersonWindow w) throws InterruptedException {
        return Present.of(FxWait.fx(() -> w.view.list().placeProperty().get()));
    }

    /** The window's overlay (where sheets show), when it shows one. */
    static boolean overlayOpen(PersonWindow w) throws InterruptedException {
        return FxWait.fx(() -> {
            Node o = w.view.lookup(".overlay");
            return o != null && o.isVisible();
        });
    }
}
