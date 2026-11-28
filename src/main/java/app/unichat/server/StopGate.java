package app.unichat.server;

/**
 * Stopping the local server without a deadlock: the part that waits for the watchdog's round runs before the server's
 * lock is taken (the round may be waiting for that lock), and what a round, or a start still going, would begin gives up
 * once a stop has begun. Quitting once never ended: the stop held the lock while waiting for a round that waited for it.
 */
final class StopGate {
    private final Object lock;
    private volatile boolean stopping;

    /** @param lock the server's own lock, the one its synchronized methods hold */
    StopGate(Object lock) {
        this.lock = lock;
    }

    /** Starting again (the local server switched back on): nothing has begun stopping. */
    void open() {
        stopping = false;
    }

    boolean stopping() {
        return stopping;
    }

    /** A stop: {@code first} (what waits for the watchdog) without the lock, then {@code rest} holding it. */
    void stop(Runnable first, Runnable rest) {
        stopping = true;
        first.run();
        synchronized (lock) {
            rest.run();
        }
    }

    /** {@code work} holding the lock, unless a stop began before it or while it waited for the lock. */
    void unlessStopping(Runnable work) {
        if (stopping) return;
        synchronized (lock) {
            if (stopping) return;
            work.run();
        }
    }
}
