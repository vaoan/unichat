package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Timeline;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/** A message's row of the open chat as a person finds it: scrolled to, its bubble, its hover bar, its menu. */
final class Rows {
    private Rows() {}

    /** The open chat's messages, oldest first. */
    static List<Message> messages(PersonWindow w, String chat) {
        return w.svc.messages(chat);
    }

    /** The newest message of {@code chat} that {@code is} picks. */
    static Message newest(PersonWindow w, String chat, Predicate<Message> is) {
        return messages(w, chat).stream().filter(is).reduce((a, b) -> b).orElseThrow(() -> new AssertionError("no such message in " + chat));
    }

    /**
     * {@code m}'s row brought into view as a person does, with the wheel over the messages (a list following the newest
     * stays there for anything else), and drawn.
     */
    static ListCell<?> show(PersonWindow w, Message m) throws InterruptedException {
        Node list = w.find(".timeline");
        int at = FxWait.fx(() -> index(list, m));
        if (at < 0) throw new AssertionError("not in the list: " + m.id() + "; rows drawn: " + FxWait.fx(() -> drawn(w)));
        int way = FxWait.fx(() -> drawnIndices(w).stream().anyMatch(i -> i < at)) ? 1 : -1; // older ones up
        w.person.wheelUntil(list, way, () -> inView(w, list, m), () -> distance(w, at), () -> m.id() + "; rows drawn: " + drawn(w));
        return Present.of(FxWait.<@Nullable ListCell<?>, RuntimeException>fx(() -> cell(w, m)));
    }

    private static int index(Node list, Message m) {
        var items = ((ListView<?>) list).getItems();
        for (int i = 0; i < items.size(); i++) if (items.get(i) instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) return i;
        return -1;
    }

    private static List<Integer> drawnIndices(PersonWindow w) {
        List<Integer> out = new java.util.ArrayList<>();
        for (Node n : w.view.lookupAll(".row-cell")) if (n instanceof ListCell<?> c && PersonWindow.shown(c) && !c.isEmpty()) out.add(c.getIndex());
        return out;
    }

    /** How many rows from what's drawn to row {@code at}: 0 once it's drawn. */
    private static double distance(PersonWindow w, int at) {
        return drawnIndices(w).stream().mapToInt(i -> Math.abs(i - at)).min().orElse(Integer.MAX_VALUE);
    }

    /** {@code m}'s row drawn with its middle inside the list. */
    private static boolean inView(PersonWindow w, Node list, Message m) {
        ListCell<?> c = cell(w, m);
        if (c == null) return false;
        javafx.geometry.Bounds view = list.localToScreen(list.getLayoutBounds());
        javafx.geometry.Bounds b = c.localToScreen(c.getBoundsInLocal());
        return view != null && b != null && view.contains(b.getCenterX(), b.getCenterY());
    }

    /** What the list's shown rows draw, for a failure to say. */
    private static List<String> drawn(PersonWindow w) {
        List<String> out = new java.util.ArrayList<>();
        for (Node n : w.view.lookupAll(".row-cell")) {
            if (n instanceof ListCell<?> c && PersonWindow.shown(c) && c.getItem() instanceof Timeline.MessageRow mr) out.add(c.getIndex() + ":" + mr.message().id());
        }
        return out;
    }

    /**
     * The cell drawing {@code m}, if one is: one the list shows, never one of the cells it keeps hidden for later (those
     * still hold the rows they drew last).
     */
    static @Nullable ListCell<?> cell(PersonWindow w, Message m) {
        for (Node n : w.view.lookupAll(".row-cell")) {
            if (n instanceof ListCell<?> c && !c.isEmpty() && c.getIndex() >= 0 && PersonWindow.shown(c)
                    && c.getItem() instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) return c;
        }
        return null;
    }

    /** What {@code selector} finds in {@code m}'s row, the row shown and that drawn. */
    static Node in(PersonWindow w, Message m, String selector) throws InterruptedException {
        ListCell<?> c = show(w, m);
        FxWait.until(selector + " in the row of " + m.id(), () -> c.lookup(selector) != null);
        return steady(w, m, selector);
    }

    /**
     * What {@code selector} finds in {@code m}'s row once it stays put ({@link Person#still}) with its middle inside the
     * list, turning the wheel towards it while it's cut off: a row's middle in view can leave a part of it under the box.
     * A row drawn again meanwhile (a transcript or a link's preview arriving) is found anew, as a person aims at what's
     * there now.
     */
    private static Node steady(PersonWindow w, Message m, String selector) throws InterruptedException {
        Node list = w.find(".timeline");
        for (int tries = 0; tries < 60; tries++) {
            Node n = FxWait.<@Nullable Node, RuntimeException>fx(() -> {
                ListCell<?> c = cell(w, m);
                return c == null ? null : c.lookup(selector);
            });
            if (n == null) {
                show(w, m);
                continue;
            }
            if (!stays(n)) continue;
            double off = FxWait.fx(() -> offView(list, n));
            if (off == 0) return n;
            w.person.wheel(list, off > 0 ? 1 : -1); // below the view: towards the newer ones
        }
        throw new AssertionError(selector + " of " + m.id() + " never stays in the list's view");
    }

    /** Whether {@code n} stayed put, false if it was drawn again first (it left the scene). */
    private static boolean stays(Node n) throws InterruptedException {
        try {
            Person.still(n);
            return true;
        } catch (AssertionError drawnAgain) {
            if (FxWait.fx(() -> n.getScene() == null)) return false;
            throw drawnAgain;
        }
    }

    private static double middle(Node n) {
        javafx.geometry.Bounds b = n.localToScene(n.getBoundsInLocal());
        return b.getCenterY();
    }

    /** How far {@code n}'s middle is below (positive) or above (negative) the list's view; 0 inside it. */
    private static double offView(Node list, Node n) {
        javafx.geometry.Bounds view = list.localToScene(list.getLayoutBounds());
        double y = middle(n);
        return y > view.getMaxY() ? y - view.getMaxY() : y < view.getMinY() ? y - view.getMinY() : 0;
    }

    /** {@code m}'s bubble, its row shown and staying put. */
    static Node bubble(PersonWindow w, Message m) throws InterruptedException {
        return in(w, m, ".bubble");
    }

    /** {@code m}'s hover bar, revealed as a person does: the pointer onto its bubble. */
    static Parent bar(PersonWindow w, Message m) throws InterruptedException {
        Node bubble = bubble(w, m);
        w.person.hover(bubble);
        ListCell<?> c = show(w, m);
        Parent bar = (Parent) Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> c.lookup(".hover-actions")));
        FxWait.until("the bar shows with the pointer on the row", bar::isVisible);
        return bar;
    }

    /** The button of {@code m}'s hover bar whose name is {@code key}'s text, the bar revealed first. */
    static Node barButton(PersonWindow w, Message m, String key) throws InterruptedException {
        Parent bar = bar(w, m);
        String name = I18n.t(key);
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> bar.getChildrenUnmodifiable().stream()
                .filter(n -> name.equals(n.getAccessibleText())).findFirst().orElse(null)));
    }

    /** {@code m}'s menu, opened with a right-click on its bubble. */
    static Person.Opened menu(PersonWindow w, Message m) throws InterruptedException {
        // On the window: a row drawn again meanwhile (a new bubble for the same message) leaves it open.
        return w.person.opensByRightPressOnItsWindow(bubble(w, m));
    }

    /** {@code m}'s menu item {@code label} chosen with the pointer: the menu opened with a right-click, the item pressed. */
    static void choose(PersonWindow w, Message m, String label) throws InterruptedException {
        Person.Opened menu = menu(w, m);
        menu.choose(label);
        menu.closed();
    }

    /** The banner's title while answering {@code m}. */
    static String replying(Message m) {
        return m.outgoing() ? I18n.t("composer.replyingSelf") : I18n.t("composer.replying", m.senderName());
    }

    /** What the clipboard holds as text now. */
    static String clipboard() throws InterruptedException {
        return FxWait.fx(() -> String.valueOf(javafx.scene.input.Clipboard.getSystemClipboard().getString()));
    }

    /** The notice the window shows now, or "": on the UI thread, for an until's condition, which may only look. */
    static String toastNow(PersonWindow w) {
        return w.view.lookup(".toast") instanceof javafx.scene.control.Label l && l.isVisible() && l.getText() != null ? l.getText() : "";
    }
}
