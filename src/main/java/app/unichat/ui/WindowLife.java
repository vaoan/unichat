package app.unichat.ui;

import app.unichat.api.Welcome;
import app.unichat.api.WindowState;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Java window's life beside its core, which is the whole Unichat: the title the core says (the unread count in it),
 * the core bringing the window forward (the tray, a notice's click, Unichat opened again), and how the window ends. A
 * window only ends its own program: closing it, its core going, or "Salir", which asks the core to end everything first.
 * Whatever comes first ends it, once.
 */
public final class WindowLife {
    private final Stage stage;
    private final WindowState kept;
    private final Supplier<@Nullable MainView> view;
    private final Runnable activate;
    private final AtomicBoolean ended = new AtomicBoolean();
    private Runnable end = () -> { };

    /**
     * {@code kept}: this window's place in the core, where it hears the title and being brought forward; {@code view}:
     * the chats' view now (null on the sign-in screen); {@code activate}: makes Unichat the active app (macOS), so the
     * window comes in front of the app in use.
     */
    public WindowLife(Stage stage, WindowState kept, Supplier<@Nullable MainView> view, Runnable activate) {
        this.stage = stage;
        this.kept = kept;
        this.view = view;
        this.activate = activate;
    }

    /** From now on the window carries the core's title and comes forward when the core asks. Any thread. */
    public void follow() {
        kept.onTitle(t -> Platform.runLater(() -> stage.setTitle(t)));
        kept.onBring(target -> Platform.runLater(() -> bring(target)));
    }

    /**
     * The window in front, at {@code target} ({@link app.unichat.api.NotificationTarget}: a chat, or one message in it;
     * "" where it is). FX thread.
     */
    public void bring(String target) {
        activate.run();
        stage.show();
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
        MainView v = view.get();
        if (v != null && !target.isEmpty()) v.openNotified(target);
    }

    /** Closing the window runs {@code ending} (once, whatever else ends it too): the window's program ends. FX thread. */
    public void endOnClose(Runnable ending) {
        end = ending;
        stage.setOnCloseRequest(e -> {
            e.consume(); // the window goes with its program, not before what it told is out
            end();
        });
    }

    /** The core going ends the window: {@code onLost} is told what to run then (any thread). */
    public void endWhenLost(Consumer<Runnable> onLost) {
        onLost.accept(() -> Platform.runLater(() -> {
            if (ended.get()) return; // quitting: the core going was asked for
            System.err.println("The core this window spoke to stopped: the window ends.");
            end();
        }));
    }

    /** "Salir": the core is asked to end the whole Unichat, then this window ends (its core going says so too, once). */
    public void quit(Welcome core) {
        try {
            core.quit();
        } catch (RuntimeException gone) {
            System.err.println("Quitting: the core didn't answer (" + gone.getMessage() + "); the window ends.");
        }
        end();
    }

    /** The window's program ends: once, whoever asks first. */
    public void end() {
        if (ended.compareAndSet(false, true)) end.run();
    }
}
