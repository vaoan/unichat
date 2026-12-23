package app.unichat.support;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * The core's timers (a list's redraws coalesced, a wait given up, a line shown for a while): every one goes through
 * this, so tests run them by hand ({@code ManualLater}) and never wait on the clock.
 */
@FunctionalInterface
public interface Later {
    /** Runs {@code r} after {@code ms}, on a thread of the timer's; gives back what cancels it (nothing once it ran). */
    Runnable after(long ms, Runnable r);

    /** The real clock: one daemon thread for every timer of the core, so none keeps the program running. */
    Later REAL = new Later() {
        private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "core-later");
            t.setDaemon(true);
            return t;
        });

        @Override
        public Runnable after(long ms, Runnable r) {
            ScheduledFuture<?> job = timer.schedule(() -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    System.err.println("A timer's job failed: " + e);
                }
            }, ms, TimeUnit.MILLISECONDS);
            return () -> job.cancel(false);
        }
    };
}
