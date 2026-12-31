package app.unichat.ui;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Waits for what happens on screen, never for a length of time. The screen only changes on the FX thread, so a
 * condition is checked now and again after every pulse (each frame JavaFX lays out and draws). There's no time limit
 * here: JUnit's default timeout (junit-platform.properties) fails a wait that never comes, and says what it waited for.
 */
public final class FxWait {
    private FxWait() {}

    /** Waiting on the FX thread, which would wait for itself: a condition of {@link #until} may only look. */
    public static final class OnFxThread extends IllegalStateException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        OnFxThread(String what) {
            super("waiting for \"" + what + "\" on the FX thread (inside an until's condition?) would never end: look, don't wait");
        }
    }

    /** Work for the FX thread that may throw {@code E}: a lambda that throws nothing checked makes it no exception at all. */
    @FunctionalInterface
    public interface FxCall<T extends @Nullable Object, E extends Exception> {
        T call() throws E;
    }

    /**
     * The wait that ended at JUnit's limit on this thread, until the next FX call says it: a test's {@code finally}
     * ({@code onFx(stage::close)}) then threw InterruptedException over it, and CI's Windows run said only "timed out".
     */
    private static final ThreadLocal<@Nullable AssertionError> TIMED_OUT = new ThreadLocal<>();

    /** {@code e}, carrying the wait that JUnit's limit ended on this thread, if one did. */
    private static InterruptedException timedOut(InterruptedException e) {
        AssertionError waited = TIMED_OUT.get();
        TIMED_OUT.remove();
        if (waited != null) e.addSuppressed(waited);
        return e;
    }

    /** What ends every wait at once, if anything: a test spoiled by something not its own (set by its extension). */
    private static volatile Supplier<@Nullable RuntimeException> spoiled = () -> null;

    /** From now, a wait ends at once with what {@code by} gives, once it gives one; null for none. */
    public static void spoiledBy(Supplier<@Nullable RuntimeException> by) { spoiled = by; }

    /** Runs {@code c} on the FX thread and returns its result (or rethrows what it threw). */
    @SuppressFBWarnings(value = {"BC_UNCONFIRMED_CAST_OF_RETURN_VALUE", "THROWS_METHOD_THROWS_RUNTIMEEXCEPTION"}, justification = "the task's checked exception can only be the E its FxCall declares; the task's own unchecked exception, thrown again as it was")
    public static <T extends @Nullable Object, E extends Exception> T fx(FxCall<T, E> c) throws E, InterruptedException {
        if (Platform.isFxApplicationThread()) return c.call();
        // Interrupted already (JUnit's limit): nothing more is asked of the FX thread. Asked, a call done before get()
        // looked went on as if not, as get() returns a result it has before it sees an interrupt.
        if (Thread.interrupted()) throw timedOut(new InterruptedException("interrupted before this call"));
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return f.get();
        } catch (InterruptedException e) {
            throw timedOut(e);
        } catch (ExecutionException e) {
            // Out of the future's wrapper: what c.call() threw, E or unchecked; an Error fails the test as before.
            if (e.getCause() instanceof RuntimeException r) throw r; // NOPMD: PreserveStackTrace, the future's wrapper is dropped; its cause has the trace
            if (!(e.getCause() instanceof Exception)) throw new IllegalStateException(e);
            @SuppressWarnings("unchecked") // c.call() throws only E or unchecked: no other Exception can be its cause
            E thrown = (E) e.getCause();
            throw thrown; // NOPMD: PreserveStackTrace, the cause itself, out of the future's wrapper
        }
    }

    /** Work for the FX thread that gives nothing back and may throw {@code E}. */
    @FunctionalInterface
    public interface FxRun<E extends Exception> {
        void run() throws E;
    }

    /** Runs {@code r} on the FX thread (or rethrows what it threw), as {@link #fx} does for work with a result. */
    public static <E extends Exception> void onFx(FxRun<E> r) throws E, InterruptedException {
        fx(() -> {
            r.run();
            return null;
        });
    }

    /**
     * Until {@code condition}, run on the FX thread, is true: checked now and after every pulse. A condition that throws
     * (a node not there yet) counts as not yet.
     */
    @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_RUNTIMEEXCEPTION", justification = "what ended the wait (OnFxThread, or a spoiler's), thrown again as it was")
    public static void until(String what, Callable<Boolean> condition) {
        // A condition runs on the FX thread: waiting there (settled() or until() inside it) waits for itself, for good;
        // a whole test class hung to JUnit's limit, three minutes a test, saying nothing. It fails at once instead.
        if (Platform.isFxApplicationThread()) throw new OnFxThread(what);
        TIMED_OUT.remove();
        CompletableFuture<Void> met = new CompletableFuture<>();
        AtomicReference<Throwable> last = new AtomicReference<>();
        AnimationTimer[] timer = new AnimationTimer[1];
        Runnable check = () -> {
            if (met.isDone()) return;
            RuntimeException spoilt = spoiled.get();
            if (spoilt != null) {
                if (timer[0] != null) timer[0].stop();
                met.completeExceptionally(spoilt);
                return;
            }
            try {
                if (Boolean.TRUE.equals(condition.call())) {
                    if (timer[0] != null) timer[0].stop();
                    met.complete(null);
                }
            } catch (OnFxThread wrong) {
                if (timer[0] != null) timer[0].stop();
                met.completeExceptionally(wrong); // never "not yet": it would never be
            } catch (Throwable t) {
                last.set(t);
            }
        };
        Platform.runLater(() -> {
            check.run();
            if (met.isDone()) return;
            timer[0] = new AnimationTimer() {
                @Override public void handle(long now) { check.run(); }
            };
            timer[0].start();
        });
        try {
            met.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException ended) throw ended; // NOPMD: PreserveStackTrace, as above (OnFxThread, or the spoiler's)
            throw new IllegalStateException(e); // never: only those complete it exceptionally
        } catch (InterruptedException timedOut) {
            Platform.runLater(() -> { if (timer[0] != null) timer[0].stop(); });
            Thread.currentThread().interrupt();
            AssertionError e = new AssertionError("never happened: " + what);
            if (last.get() != null) e.initCause(last.get());
            TIMED_OUT.set(e);
            throw e; // NOPMD: PreserveStackTrace, the wait's own end; its last failure is the cause
        }
    }

    /**
     * Until the window has done all it was asked: what's queued on the FX thread so far has run, no redraw is waiting
     * ({@link Redraws}), and two pulses have laid it out with no redraw asked meanwhile. The point to check that something did <em>not</em> happen.
     */
    public static void settled() throws InterruptedException {
        fx(() -> null);
        boolean again;
        do {
            until("the window's redraws to run", () -> Redraws.PENDING.get() == 0);
            long asked = Redraws.ASKED.get();
            pulses(2); // the first may have started before the last change; the second lays it out
            // A layout in those pulses asked for another (a rewrap): still waiting, or already run with no pulse after it
            // (the last pulse's layout asked, its redraw ran before this look). Either way it needs a pulse of its own.
            again = fx(() -> Redraws.PENDING.get() != 0 || Redraws.ASKED.get() != asked);
        } while (again);
    }

    /** Until {@code n} pulses have run from now. */
    static void pulses(int n) {
        int[] seen = {0};
        until(n + " pulses", () -> ++seen[0] > n);
    }
}
