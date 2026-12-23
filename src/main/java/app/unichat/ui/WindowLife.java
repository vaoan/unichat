package app.unichat.ui;

import app.unichat.api.Welcome;
import app.unichat.api.WindowState;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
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
    /** The window's program ending: it finishes its own work, runs what it's given, then ends. */
    private Consumer<Runnable> end = Runnable::run;
    /** Whether closing the window quits the whole Unichat ("Salir"); false: only the window ends. */
    private BooleanSupplier quitsOnClose = () -> false;
    /** The core to ask to end everything, once the window may quit it. */
    private @Nullable Welcome quitsWith;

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

    /** A notice the computer couldn't show, drawn in the window; a chat read (its notices go) needs nothing here. */
    private void draw(app.unichat.api.Notice n) {
        if (n.kind() == app.unichat.api.Notice.Kind.CLEAR) return;
        Platform.runLater(() -> {
            MainView v = view.get();
            if (v != null) v.toast(app.unichat.support.I18n.t("notice.inWindow", n.title(), n.body()));
        });
    }

    /** This window's place in the core. */
    public WindowState kept() { return kept; }

    /**
     * From now on the window carries the core's title, its Dock badge ({@code badge}) shows the core's count, and it comes
     * forward when the core asks. Any thread.
     */
    public void follow(Consumer<Integer> badge) {
        kept.onTitle(t -> Platform.runLater(() -> stage.setTitle(t)));
        kept.onCount(badge); // the core has no Dock icon of its own
        kept.onNotice(this::draw); // only what the computer couldn't show: the Java window shows no notices of its own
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

    /**
     * Closing the window runs {@code ending} (once, whatever else ends it too): the window's program ends. {@code ending}
     * finishes the window's own work (sends what's waiting, tells the core its place), then runs what it's handed, off
     * the FX thread, before its link to the core closes. FX thread.
     */
    public void endOnClose(Consumer<Runnable> ending) {
        end = ending;
        stage.setOnCloseRequest(e -> {
            e.consume(); // the window goes with its program, not before what it told is out
            Welcome c = quitsWith;
            if (c != null && quitsOnClose.getAsBoolean()) quit(c);
            else end();
        });
    }

    /**
     * From now on the core may ask this window to quit the whole Unichat ("Salir" in the tray): it finishes its own work
     * first, then asks {@code core} to end. Closing the window quits too while {@code closingQuits} says so (the person
     * turned "keep running in the tray" off). Any thread.
     */
    public void quitWhenAsked(Welcome core, BooleanSupplier closingQuits) {
        quitsWith = core;
        quitsOnClose = closingQuits;
        kept.onQuit(() -> Platform.runLater(() -> quit(core)));
    }

    /** The core going ends the window: {@code onLost} is told what to run then (any thread). */
    public void endWhenLost(Consumer<Runnable> onLost) {
        onLost.accept(() -> Platform.runLater(() -> {
            if (ended.get()) return; // quitting: the core going was asked for
            System.err.println("The core this window spoke to stopped: the window ends.");
            end();
        }));
    }

    /**
     * "Salir": this window finishes its own work (what's waiting is sent, its place told), then asks the core to end the
     * whole Unichat, then ends (its core going says so too, once). A core ending first would lose what the window had
     * waiting.
     */
    public void quit(Welcome core) {
        if (!ended.compareAndSet(false, true)) return;
        end.accept(() -> {
            try {
                core.quit();
            } catch (RuntimeException gone) {
                System.err.println("Quitting: the core didn't answer (" + gone.getMessage() + "); the window ends.");
            }
        });
    }

    /** The window's program ends: once, whoever asks first. */
    public void end() {
        if (ended.compareAndSet(false, true)) end.accept(() -> { });
    }
}
