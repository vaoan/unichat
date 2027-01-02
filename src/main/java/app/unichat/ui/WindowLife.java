package app.unichat.ui;

import app.unichat.api.Welcome;
import app.unichat.api.WindowEnd;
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
    /** Why the window ends, the first reason said: in this program's log, and told to the core. */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable WindowEnd> saidWhy = new java.util.concurrent.atomic.AtomicReference<>();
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
            if (v != null) v.toast(n.line()); // the core's words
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
            if (c != null && quitsOnClose.getAsBoolean()) quit(c, WindowEnd.CLOSED);
            else end(WindowEnd.CLOSED);
        });
    }

    /**
     * From now on the core may ask this window to quit the whole Unichat ("Salir" in the tray): {@code whenAsked} runs on
     * the FX thread (the window finishes its own work first, then asks {@code core} to end: {@link #quit}). Closing the
     * window quits too while {@code closingQuits} says so (the person turned "keep running in the tray" off). Any thread.
     */
    public void quitWhenAsked(Welcome core, BooleanSupplier closingQuits, Runnable whenAsked) {
        quitsWith = core;
        quitsOnClose = closingQuits;
        kept.onQuit(() -> Platform.runLater(whenAsked));
    }

    /** The core going ends the window: {@code onLost} is told what to run then (any thread). */
    public void endWhenLost(Consumer<Runnable> onLost) {
        onLost.accept(() -> Platform.runLater(() -> {
            if (ended.get()) return; // quitting: the core going was asked for
            end(WindowEnd.CORE_GONE);
        }));
    }

    /**
     * "Salir" ({@code why}: from this window, the tray, or closing it with the tray off): this window finishes its own
     * work (what's waiting is sent, its place told, why it ends told), then asks the core to end the whole Unichat, then
     * ends (its core going says so too, once). A core ending first would lose what the window had waiting.
     */
    public void quit(Welcome core, WindowEnd why) {
        if (!ended.compareAndSet(false, true)) return;
        says(why);
        end.accept(() -> {
            tellInTime();
            try {
                core.quit();
            } catch (RuntimeException gone) {
                System.err.println("Quitting: the core didn't answer (" + gone.getMessage() + "); the window ends.");
            }
        });
    }

    /** The window's program ends, because {@code why}: once, whoever asks first. */
    public void end(WindowEnd why) {
        if (!ended.compareAndSet(false, true)) return;
        says(why);
        end.accept(this::tellInTime);
    }

    /**
     * The program ends on its own way ({@code why}: starting again, the system ending it), not through the window's end:
     * said at once unless a reason was said before, then {@code meanwhile} runs (the windows hidden, what was chosen
     * written: nothing the core's answer may hold up), then the core is told, within its limit. Even an error as it's
     * said (out of memory, the reason to start again) keeps {@code meanwhile} from being skipped. Any thread.
     */
    public void endsAnyway(WindowEnd why, Runnable meanwhile) {
        boolean first = says(why);
        try {
            meanwhile.run();
        } finally {
            if (first) tellInTime();
        }
    }

    /** How long the core is given to hear why the window ends: an ending program has little time, and it may not answer. */
    static final java.time.Duration TELL_WITHIN = java.time.Duration.ofSeconds(2);
    private volatile java.time.Duration patience = TELL_WITHIN;

    /** The core given {@code within} to hear why the window ends, from now on (tests: zero, or no limit). */
    void tellPatience(java.time.Duration within) { patience = within; }

    /** How the telling's thread starts (tests: one that can't, as out of memory). */
    private volatile java.util.function.Function<Runnable, Thread> startsTelling = t -> Thread.ofVirtual().name("window-end-told").start(t);

    void startsTellingWith(java.util.function.Function<Runnable, Thread> starts) { startsTelling = starts; }

    /** Tells the core why the window ends, giving up after its patience; never throws (an ending program goes on). */
    private void tellInTime() {
        java.time.Duration within = patience;
        try {
            Thread telling = startsTelling.apply(this::tell);
            if (!telling.join(within)) System.err.println("The window's end wasn't told to the core within " + within.toMillis() + " ms.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable e) { // out of memory as it ends: the end goes on without telling
            try {
                System.err.println("The window's end wasn't told to the core (" + e + ").");
            } catch (Throwable unsaid) { // no memory left to say it either
                // the end matters more
            }
        }
    }

    /** Says {@code w} in the log if no reason was said before: whether it was the first. */
    private boolean says(WindowEnd w) {
        if (!saidWhy.compareAndSet(null, w)) return false;
        try {
            System.err.println("The window ends: " + w.why() + ".");
        } catch (Throwable unsaid) { // out of memory to say it: the end goes on
            // the reason is kept for the core all the same
        }
        return true;
    }

    /**
     * Tells the core why the window ends (the reason said first), before its link closes; not a core that went. Nothing
     * escapes it, not even an error (out of memory as the program ends).
     */
    private void tell() {
        WindowEnd w = saidWhy.get();
        if (w == null || w == WindowEnd.CORE_GONE) return;
        try {
            kept.ending(w);
        } catch (Throwable gone) { // a core gone, or no memory left: the end goes on
            try {
                System.err.println("The window's end wasn't told to the core (" + gone.getMessage() + ").");
            } catch (Throwable unsaid) { // no memory left to say it either
                // the end matters more
            }
        }
    }
}
