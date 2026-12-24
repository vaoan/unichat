package app.unichat.ui.login;

import app.unichat.Present;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.service.ChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ManualLater;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import javafx.application.Platform;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * A {@link SignInPane} over a window's sign-in of the core's ({@code WindowViews} on {@code svc}), in an invisible
 * stage; what the pane asks the window to open is noted.
 */
final class SignInStage {
    static final String WINDOW = "test-window";

    final ChatService svc;
    final SignIns signIns;
    final List<String> chats = new CopyOnWriteArrayList<>();
    final List<SignIns.Embed> embeds = new CopyOnWriteArrayList<>();
    final AtomicInteger ended = new AtomicInteger();
    private final WindowStates states;
    private final Stage stage;
    private final SignInPane pane;

    private SignInStage(ChatService svc, WindowStates states, SignIns signIns, double width) {
        this.svc = svc;
        this.states = states;
        this.signIns = signIns;
        this.stage = new Stage();
        stage.setOpacity(0);
        this.pane = new SignInPane(signIns, chats::add, embeds::add, ended::incrementAndGet);
        Scene scene = new Scene(pane, width, 700);
        Theme.register(scene);
        stage.setScene(scene);
        stage.show();
    }

    /** Starts the toolkit if no other test did. */
    static void toolkit() throws InterruptedException {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    /** {@code svc}'s sign-in for this window, started on {@code start} first (null: the networks), drawn {@code width} wide. */
    static SignInStage open(ChatService svc, Consumer<SignIns> start, double width) throws InterruptedException {
        toolkit();
        WindowStates states = WindowStates.inMemory();
        WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.system(java.time.ZoneId.systemDefault()));
        SignIns signIns = views.signIns(WINDOW);
        signIns.canEmbedSites(true); // as the settings window says before any sign-in starts
        start.accept(signIns);
        SignInStage made = FxWait.fx(() -> new SignInStage(svc, states, signIns, width));
        FxWait.settled();
        return made;
    }

    SignInPane pane() { return pane; }

    Scene scene() { return Present.of(stage.getScene()); }

    /** Every visible label's text, one a line. */
    String text() throws InterruptedException {
        return FxWait.fx(() -> {
            StringBuilder sb = new StringBuilder();
            for (Node n : pane.lookupAll("*")) if (n instanceof Label l && l.isVisible()) sb.append(l.getText()).append('\n');
            return sb.toString();
        });
    }

    /** Waits until the core's screen is {@code screen}, drawn. */
    void until(SignIns.Screen screen) throws InterruptedException {
        try {
            FxWait.until("the " + screen + " screen", () -> FxWait.fx(() -> pane.shown().screen() == screen));
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ", on " + signIns.view(), e);
        }
        FxWait.settled();
    }

    /** The node drawn for the choice {@code id}, if any. FX thread. */
    @Nullable Node choice(String id) {
        for (Node n : pane.lookupAll("*")) if (id.equals(n.getProperties().get(SignInPane.CHOICE))) return n;
        return null;
    }

    /** Presses the choice {@code id} as the person would: a button fired, a card's Enter. */
    void press(String id) throws InterruptedException {
        FxWait.onFx(() -> {
            Node n = Present.of(choice(id));
            if (n instanceof Button b) b.fire();
            else n.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
        FxWait.settled();
    }

    /** A button by its text or accessible text's start. FX thread. */
    @Nullable Button button(String startsWith) {
        for (Node n : pane.lookupAll("*")) {
            if (n instanceof Button b && b.isVisible() && ((b.getText() != null && b.getText().startsWith(startsWith))
                    || (b.getAccessibleText() != null && b.getAccessibleText().startsWith(startsWith)))) return b;
        }
        return null;
    }

    /** Whether some node announced as a button has {@code a11y}. FX thread. */
    boolean announced(String a11y) {
        return pane.lookupAll("*").stream().anyMatch(n -> n.getAccessibleRole() == AccessibleRole.BUTTON && a11y.equals(n.getAccessibleText()));
    }

    /** Presses {@code code} on what has the focus, as the keyboard does. */
    void key(KeyCode code) throws InterruptedException {
        FxWait.onFx(() -> {
            Node target = Present.of(scene().getFocusOwner());
            String ch = code == KeyCode.TAB ? "\t" : code == KeyCode.ENTER ? "\r" : "";
            for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
                javafx.event.Event.fireEvent(target, new KeyEvent(type, "", ch, code, false, false, false, false));
            }
        });
        FxWait.settled();
    }

    /** The id of the choice the focus is on, else null. FX thread. */
    @Nullable String focusedChoice() {
        Node n = scene().getFocusOwner();
        Object id = n == null ? null : n.getProperties().get(SignInPane.CHOICE);
        return id == null ? null : String.valueOf(id);
    }

    /** The window's place, as the core keeps it. */
    WindowState.Place place() { return states.of(WINDOW).place(); }

    /** The window's sheet, as the core keeps it. */
    WindowState.Sheet sheet() { return place().sheet(); }

    /** Closes the stage and lets the core's views go. */
    void close() throws InterruptedException {
        FxWait.onFx(stage::close);
        WindowViews.forget(svc);
    }
}
