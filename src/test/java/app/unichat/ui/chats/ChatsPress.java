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

    /** The drawn row {@code id} (a chat, a folder, a server) of the list with style class {@code list} (".chat-list"), waited for. */
    static Node row(PersonWindow w, String list, String id) throws InterruptedException {
        return w.find(list + " row of " + id, n -> n instanceof ListCell<?> c && c.getItem() instanceof app.unichat.api.ChatList.Row r
                && r.id().equals(id) && inside(n, list.substring(1)));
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
        for (Node p = n; p != null; p = p.getParent()) if (p.getStyleClass().contains(styleClass)) return true;
        return false;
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
