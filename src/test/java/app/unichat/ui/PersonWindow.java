package app.unichat.ui;

import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;

/**
 * The whole window over the demo, one chat open, and a {@link Person} at it: hidden (opacity 0) on the headless screen,
 * 100 px down so the screen's top strip is off the window (where {@link Person#leave} takes the pointer), nobody in the
 * demo answering on their own. Closed after the test, with its view let go.
 */
public final class PersonWindow {
    public static final String FAMILY = "!family:demo";

    public final MockChatService svc;
    public final Stage stage;
    public final MainView view;
    public final Person person;
    /** Every link the window asked the browser to open, in order (the window's {@code openLink}). */
    public final List<String> links;

    private PersonWindow(MockChatService svc, Stage stage, MainView view, Person person, List<String> links) {
        this.links = links;
        this.svc = svc;
        this.stage = stage;
        this.view = view;
        this.person = person;
    }

    /** The window with the family chat open. */
    public static PersonWindow open() throws InterruptedException {
        return open(new MockChatService(), FAMILY);
    }

    /** The window over {@code svc} (a test's own, to see what the core is told) with {@code chatId} open ("" for none). */
    public static PersonWindow open(MockChatService svc, String chatId) throws InterruptedException {
        return open(svc, chatId, () -> { });
    }

    /** The same, {@code onLogout} hearing the window's "Log out". */
    public static PersonWindow open(MockChatService svc, String chatId, Runnable onLogout) throws InterruptedException {
        toolkit();
        svc.noAutoReplies();
        CountDownLatch open = new CountDownLatch(1);
        List<String> links = new java.util.concurrent.CopyOnWriteArrayList<>();
        Object[] made = FxWait.fx(() -> {
            Stage st = new Stage();
            st.setOpacity(0);
            MainView v = new MainView(svc, st, onLogout, links::add);
            st.setScene(new Scene(v, 1000, 700));
            st.setX(0);
            st.setY(100);
            st.show();
            if (chatId.isEmpty()) open.countDown();
            else v.openChatId(chatId, open::countDown);
            return new Object[] {st, v};
        });
        open.await(); // the chat the window's before anything is done in it
        FxWait.settled();
        return new PersonWindow(svc, (Stage) made[0], (MainView) made[1], new Person(), links);
    }

    /** JavaFX up, and staying up when a test's last window closes. */
    public static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    /** The node of the window that {@code selector} finds first, waited for. */
    public Node find(String selector) throws InterruptedException {
        FxWait.until(selector + " shows", () -> view.lookup(selector) != null);
        return app.unichat.Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> view.lookup(selector)));
    }

    /** The first node of the window, or of anything it has open, that {@code is} picks, waited for: its order on screen. */
    public Node find(String what, Predicate<Node> is) throws InterruptedException {
        FxWait.until(what + " shows", () -> first(is) != null);
        return app.unichat.Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> first(is)));
    }

    private @Nullable Node first(Predicate<Node> is) {
        for (Window w : List.copyOf(Window.getWindows())) {
            if (!w.isShowing() || w.getScene() == null) continue;
            for (Node n : w.getScene().getRoot().lookupAll("*")) if (n.isVisible() && is.test(n)) return n;
        }
        return null;
    }

    /** The control whose accessible text (or tooltip, for an icon) is {@code text}. */
    public Node control(String text) throws InterruptedException {
        return find("\"" + text + "\"", n -> n instanceof javafx.scene.control.Control c
                && (text.equals(c.getAccessibleText()) || (n instanceof javafx.scene.control.Labeled l && text.equals(l.getText()))));
    }

    public void close() throws InterruptedException {
        try {
            person.close();
        } finally {
            FxWait.onFx(() -> {
                for (Window w : List.copyOf(Window.getWindows())) if (w instanceof PopupWindow p) p.hide();
                view.dispose();
                stage.close();
                stage.getScene().setRoot(new javafx.scene.layout.Pane()); // the view out of its scene (src/test/CLAUDE.md)
            });
            svc.stop();
        }
    }
}
