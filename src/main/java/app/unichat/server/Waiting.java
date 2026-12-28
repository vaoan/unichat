package app.unichat.server;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Waiting for one of the server's processes to answer: asked every pause, given up as soon as it can't answer any more
 * (its process gone) or after the limit, measured on a clock that never jumps.
 */
final class Waiting {
    /** Whether it answers now. */
    @FunctionalInterface
    interface Check {
        boolean now() throws InterruptedException;
    }

    /** Waits a pause (tests: moves their clock). */
    @FunctionalInterface
    interface Pause {
        void of(Duration d) throws InterruptedException;
    }

    private Waiting() {}

    /** Whether {@code answers} said yes before {@code alive} said no or {@code limit} went by. */
    static boolean until(Check answers, BooleanSupplier alive, Duration limit, Duration pause) throws InterruptedException {
        return until(answers, alive, limit, pause, Thread::sleep, System::nanoTime);
    }

    static boolean until(Check answers, BooleanSupplier alive, Duration limit, Duration pause, Pause sleep, LongSupplier nanos)
            throws InterruptedException {
        long end = nanos.getAsLong() + limit.toNanos();
        while (true) {
            if (answers.now()) return true;
            if (!alive.getAsBoolean() || nanos.getAsLong() - end >= 0) return false;
            sleep.of(pause);
        }
    }
}
