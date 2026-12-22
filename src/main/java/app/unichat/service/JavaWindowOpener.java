package app.unichat.service;

import app.unichat.api.WindowOpener;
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

    private final WindowStates states;
    private final Predicate<String> listening;
    private final Supplier<@Nullable BooleanSupplier> start;
    /** Whether the window's program last started is still alive (on its way, or there); null before any. */
    private @Nullable BooleanSupplier starting;

    /**
     * {@code listening}: whether a window's events are open (it is there); {@code start}: starts a window's program and
     * gives whether it is still alive ({@code process::isAlive}), null when it couldn't start.
     */
    public JavaWindowOpener(WindowStates states, Predicate<String> listening, Supplier<@Nullable BooleanSupplier> start) {
        this.states = states;
        this.listening = listening;
        this.start = start;
    }

    @Override
    public synchronized void open(@Nullable String chatId) {
        // A notice's target may name one message in the chat: the chat is the place, the window gets the whole target.
        if (chatId != null) states.of(ID).open(app.unichat.api.NotificationTarget.chat(chatId));
        if (listening.test(ID) && states.tellBring(ID, chatId == null ? "" : chatId)) return;
        BooleanSupplier alive = starting;
        if (alive != null && alive.getAsBoolean()) return; // on its way: it opens at the place just kept
        starting = start.get();
    }
}
