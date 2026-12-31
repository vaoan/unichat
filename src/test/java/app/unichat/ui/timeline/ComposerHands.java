package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.TextArea;
import org.jspecify.annotations.Nullable;

/** What the composer's pressing tests look at in the window a {@code Person} uses: the box, its text, what was sent. */
final class ComposerHands {
    private ComposerHands() {}

    /** The open chat's message box. */
    static TextArea box(PersonWindow w) throws InterruptedException {
        return (TextArea) w.find(".composer-input");
    }

    /** What the box holds now. */
    static String text(TextArea box) throws InterruptedException {
        return FxWait.fx(box::getText);
    }

    /** What's selected in the box now. */
    static String selected(TextArea box) throws InterruptedException {
        return FxWait.fx(box::getSelectedText);
    }

    /** The node {@code selector} finds inside the composer. */
    static Node inComposer(PersonWindow w, String selector) throws InterruptedException {
        return w.find(".composer " + selector);
    }

    /** The open chat's pane. */
    static ThreadPane thread(PersonWindow w) throws InterruptedException {
        return (ThreadPane) w.find(".thread-pane");
    }

    /** Waits until the core has {@code text} among the chat's messages (sent through the core, off the UI thread). */
    static void untilSent(PersonWindow w, String text) {
        FxWait.until("\"" + text + "\" sent", () -> sent(w, text) != null);
    }

    /** The message of the family chat that says {@code text}, if one does. */
    static @Nullable Message sent(PersonWindow w, String text) {
        return w.svc.messages(PersonWindow.FAMILY).stream().filter(m -> text.equals(m.body())).findFirst().orElse(null);
    }

    /** The box's banner title (replying to, editing), or "" when it's hidden. */
    static String banner(PersonWindow w) throws InterruptedException {
        return FxWait.fx(() -> bannerNow(w));
    }

    /** The same as it is now, on the UI thread: for an until's condition, which may only look. */
    static String bannerNow(PersonWindow w) {
        Node b = w.view.lookup(".composer-banner");
        if (b == null || !b.isVisible()) return "";
        return ((javafx.scene.control.Label) Present.of(b.lookup(".banner-title"))).getText();
    }

    /** The banner's ✕. */
    static Node bannerClose(PersonWindow w) throws InterruptedException {
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> w.view.lookup(".composer-banner .icon-button")));
    }
}
