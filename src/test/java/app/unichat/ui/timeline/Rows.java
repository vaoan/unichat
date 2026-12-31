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

    /** {@code m}'s row scrolled into view and drawn. */
    static ListCell<?> show(PersonWindow w, Message m) throws InterruptedException {
        FxWait.onFx(() -> {
            ListView<?> list = (ListView<?>) Present.of(w.view.lookup(".timeline"));
            for (int i = 0; i < list.getItems().size(); i++) {
                if (list.getItems().get(i) instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) list.scrollTo(i);
            }
        });
        FxWait.until("the row of " + m.id() + " is drawn", () -> cell(w, m) != null && Present.of(cell(w, m)).localToScreen(0, 0) != null);
        FxWait.settled();
        return Present.of(FxWait.<@Nullable ListCell<?>, RuntimeException>fx(() -> cell(w, m)));
    }

    /** The cell drawing {@code m}, if one is. */
    static @Nullable ListCell<?> cell(PersonWindow w, Message m) {
        for (Node n : w.view.lookupAll(".row-cell")) {
            if (n instanceof ListCell<?> c && c.getItem() instanceof Timeline.MessageRow mr && mr.message().id().equals(m.id())) return c;
        }
        return null;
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
        return w.person.opensByRightPress(bubble(w, m));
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
