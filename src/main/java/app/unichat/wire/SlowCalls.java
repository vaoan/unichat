package app.unichat.wire;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * The core's side saying each call slower than {@link #AFTER} (role.method, the window, how long, and how much of it
 * waiting for its turn to be answered): a window froze waiting on a call and the core's log said nothing of it
 * (2026-12-30), so the next slow one names its cause. A job (a future) is not one: it takes what it takes.
 */
final class SlowCalls {
    /** A call slower than this is said: the window waits for a read ten seconds at most. */
    static final Duration AFTER = Duration.ofSeconds(1);

    private final long afterNanos;
    private final Consumer<String> log;

    SlowCalls(Duration after, Consumer<String> log) {
        this.afterNanos = after.toNanos();
        this.log = log;
    }

    /** Said by default: calls slower than {@link #AFTER}, to the core's log. */
    static SlowCalls toLog() {
        return new SlowCalls(AFTER, System.err::println);
    }

    /**
     * Call {@code what} of {@code window} took from {@code start} to now (nanoTime), {@code waited} of it waiting for its
     * turn: said when it's slow.
     */
    void ended(String what, String window, long start, long waited) {
        long took = System.nanoTime() - start;
        if (took < afterNanos) return;
        log.accept("Wire: " + what + " for window " + window + " took " + took / 1_000_000 + " ms (" + waited / 1_000_000
                + " ms waiting for a turn to answer)");
    }
}
