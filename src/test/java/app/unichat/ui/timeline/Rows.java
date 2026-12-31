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
        int way = 0;
        for (int turns = 0; !FxWait.fx(() -> inView(w, list, m)); turns++) {
            if (turns > 200) throw new AssertionError("the wheel never brings " + m.id() + " into view; rows drawn: " + FxWait.fx(() -> drawn(w)));
            if (way == 0) way = FxWait.fx(() -> drawnIndices(w).stream().anyMatch(i -> i < at)) ? 1 : -1; // older ones up
            double before = FxWait.fx(() -> distance(w, at));
            w.person.wheel(list, way);
            if (FxWait.fx(() -> distance(w, at)) > before) way = -way; // this system's wheel turns the other way
        }
        return Present.of(FxWait.<@Nullable ListCell<?>, RuntimeException>fx(() -> cell(w, m)));
    }

    private static int index(Node list, Message m) {
        var items = ((ListView<?>) list).getItems();
        for (int i = 0; i < items.size(); i++) if (items.get(i) instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) return i;
        return -1;
    }

    private static List<Integer> drawnIndices(PersonWindow w) {
        List<Integer> out = new java.util.ArrayList<>();
        for (Node n : w.view.lookupAll(".row-cell")) if (n instanceof ListCell<?> c && shown(c) && !c.isEmpty()) out.add(c.getIndex());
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
            if (n instanceof ListCell<?> c && shown(c) && c.getItem() instanceof Timeline.MessageRow mr) out.add(c.getIndex() + ":" + mr.message().id());
        }
        return out;
    }

    /**
     * The cell drawing {@code m}, if one is: one the list shows, never one of the cells it keeps hidden for later (those
     * still hold the rows they drew last).
     */
    static @Nullable ListCell<?> cell(PersonWindow w, Message m) {
        for (Node n : w.view.lookupAll(".row-cell")) {
            if (n instanceof ListCell<?> c && !c.isEmpty() && c.getIndex() >= 0 && shown(c)
                    && c.getItem() instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) return c;
        }
        return null;
    }

    private static boolean shown(Node n) {
        for (Node p = n; p != null; p = p.getParent()) if (!p.isVisible()) return false;
        return true;
    }

    /** What {@code selector} finds in {@code m}'s row, the row shown and that drawn. */
    static Node in(PersonWindow w, Message m, String selector) throws InterruptedException {
        ListCell<?> c = show(w, m);
        FxWait.until(selector + " in the row of " + m.id(), () -> c.lookup(selector) != null);
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> c.lookup(selector)));
    }

    /** {@code m}'s bubble, its row shown. */
    static Node bubble(PersonWindow w, Message m) throws InterruptedException {
        ListCell<?> c = show(w, m);
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> c.lookup(".bubble")));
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
        // Over the list: a row drawn again meanwhile (a new bubble for the same message) shows the same menu.
        return w.person.opensByRightPress(bubble(w, m), w.find(".timeline"));
    }

    /** {@code m}'s menu item {@code label} chosen with the pointer: the menu opened with a right-click, the item pressed. */
    static void choose(PersonWindow w, Message m, String label) throws InterruptedException {
        Person.Opened menu = menu(w, m);
        menu.choose(label);
        menu.closed();
    }

    /** The message box's banner title (replying to, editing), or "" when it's hidden. */
    static String banner(PersonWindow w) throws InterruptedException {
        return FxWait.fx(() -> {
            Node b = w.view.lookup(".composer-banner");
            if (b == null || !b.isVisible()) return "";
            return ((javafx.scene.control.Label) Present.of(b.lookup(".banner-title"))).getText();
        });
    }

    /** The banner's title while answering {@code m}. */
    static String replying(Message m) {
        return m.outgoing() ? I18n.t("composer.replyingSelf") : I18n.t("composer.replying", m.senderName());
    }

    /** The open chat's message box. */
    static javafx.scene.control.TextArea box(PersonWindow w) throws InterruptedException {
        return (javafx.scene.control.TextArea) w.find(".composer-input");
    }
}
