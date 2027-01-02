package app.unichat.service;

import app.unichat.api.WindowOpener;
import app.unichat.api.WindowState;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The core's way to the Java window, which is a program of its own: the one there is brought forward, otherwise a new
 * one starts and finds its place ({@link WindowStates}, under {@link #ID}). One at a time: a window on its way counts
 * as there until its program ends.
 */
public final class JavaWindowOpener implements WindowOpener {
    /** The Java window's name to the core: its place is kept under it, whichever of its programs runs. */
    public static final String ID = "java";

    /** The Java window's state, kept under {@link #ID}. */
    private final WindowState kept;
    private final WindowSignals signals;
    private final Predicate<String> listening;
    private final BooleanSupplier windowRuns;
    private final Supplier<@Nullable BooleanSupplier> start;
    private final Runnable forward;
    /** Whether the window's program last started is still alive (on its way, or there); null before any. */
    private @Nullable BooleanSupplier starting;

    /**
     * {@code listening}: whether a window's events are open (it is there); {@code windowRuns}: whether a Java window's
     * program holds its folder (there, or on its way, whoever started it); {@code start}: starts a window's program and
     * gives whether it is still alive ({@code process::isAlive}), null when it couldn't start; {@code forward}: the
     * computer lets the window come to the front (macOS: only the active app can hand it the turn, never the core).
     */
    public JavaWindowOpener(WindowState kept, WindowSignals signals, Predicate<String> listening, BooleanSupplier windowRuns,
                            Runnable forward, Supplier<@Nullable BooleanSupplier> start) {
        this.kept = kept;
        this.signals = signals;
        this.listening = listening;
        this.windowRuns = windowRuns;
        this.forward = forward;
        this.start = start;
    }

    @Override
    public void open(@Nullable String chatId) {
        // First, and outside the lock (it writes to the computer's side): the computer hands the window its turn by itself,
        // so the window's own ask needn't win a race with it.
        forward.run();
        openOrBring(chatId);
    }

    private synchronized void openOrBring(@Nullable String chatId) {
        // A notice's target may name one message in the chat: the chat is the place, the window gets the whole target.
        if (chatId != null) kept.open(app.unichat.api.NotificationTarget.chat(chatId));
        // A window's program that ended (killed, crashed) lets its folder go at once; its events only end at the next write.
        if (!windowThere()) {
            starting = start.get();
            return;
        }
        if (listening.test(ID)) { var _ = signals.tellBring(ID, chatId == null ? "" : chatId); } // else on its way: it opens at the place kept
    }

    /** Whether a Java window's program runs: the one this core started, or any holding the window's folder. */
    private boolean windowThere() {
        BooleanSupplier alive = starting;
        return (alive != null && alive.getAsBoolean()) || windowRuns.getAsBoolean();
    }

    /**
     * "Salir" from the tray: the Java window there finishes its own work (what's waiting is sent) and then asks for the
     * end itself, and {@code fallback} is handed {@code end} for when it never does (a window hung); with no window
     * listening, {@code end} runs at once.
     */
    public synchronized void quit(Runnable end, java.util.function.Consumer<Runnable> fallback) {
        boolean asked = windowThere() && listening.test(ID);
        if (asked) kept.ending(app.unichat.api.WindowEnd.CORE_QUIT); // the core's decision, said before the window hears it
        if (asked && signals.tellQuit(ID)) fallback.accept(end);
        else end.run();
    }
}
