package app.unichat.ui;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Redraws asked for (Throttle's, FxCoalescer's, KeptPlace's telling): tests wait for none waiting, and for no new one
 * asked while they watched, rather than for a time.
 */
final class Redraws {
    /** Asked for and not run yet. */
    static final AtomicInteger PENDING = new AtomicInteger();
    /** Every one ever asked for: one asked and already run while a test watched the pulses is seen too. */
    static final AtomicLong ASKED = new AtomicLong();

    private Redraws() {}

    /** One more asked for: call {@link #done} when it has run. */
    static void ask() {
        ASKED.incrementAndGet();
        PENDING.incrementAndGet();
    }

    static void done() {
        PENDING.decrementAndGet();
    }
}
