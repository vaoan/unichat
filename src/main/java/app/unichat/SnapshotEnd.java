package app.unichat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A snapshot run's end, once its picture is out: it quits as the app does (what's waiting sent, the settings and the
 * window's place on disk, then the JVM exits), and the JVM is halted only if that hangs. Each countdown starts where its
 * hang can begin, never before the work it must not cut: {@code patience} for the UI thread to start the quit
 * ({@link #began}), {@code patience} again for the quit to reach its exit ({@link #exiting}, a shutdown hook), then
 * {@code hang} for exiting itself.
 */
final class SnapshotEnd {
    /** How long exiting may hang (an AWT or FX thread that never lets go) before the JVM is halted. */
    static final Duration EXIT_HANG = Duration.ofSeconds(4);

    private final CountDownLatch quitBegan = new CountDownLatch(1);
    private final CountDownLatch exitBegan = new CountDownLatch(1);
    private final Duration patience;
    private final Duration hang;
    private final Runnable halt;

    /** {@code patience}: how long each step before exiting may take; {@code hang}: how long exiting may take. */
    SnapshotEnd(Duration patience, Duration hang, Runnable halt) {
        this.patience = patience;
        this.hang = hang;
        this.halt = halt;
    }

    /**
     * The real one: the quit's own limit ({@link Shutdown#LIMIT}) plus {@link #EXIT_HANG} for each step, then
     * {@link Runtime#halt}; exiting is heard by a shutdown hook.
     */
    static SnapshotEnd ofThisProgram() {
        SnapshotEnd end = new SnapshotEnd(Shutdown.LIMIT.plus(EXIT_HANG), EXIT_HANG,
                () -> Runtime.getRuntime().halt(0)); // NOPMD: DoNotTerminateVM, a snapshot run whose quitting hung ends anyway
        Runtime.getRuntime().addShutdownHook(end.exitHook());
        return end;
    }

    /** The shutdown hook that says exiting has begun. */
    Thread exitHook() {
        return new Thread(this::exiting, "snapshot-exiting");
    }

    /** Starts the guard (a daemon thread), then {@code quit}. Returns the guard. */
    Thread quit(Runnable quit) {
        Thread guard = new Thread(this::guard, "snapshot-guard");
        guard.setDaemon(true);
        guard.start();
        quit.run();
        return guard;
    }

    /** The UI thread started the quit: its stops and writes run, within the quit's own limit. */
    void began() {
        quitBegan.countDown();
    }

    /** Exiting has begun: the quit's writes are done, or its own limit ran out; {@code hang} is all it has left. */
    void exiting() {
        exitBegan.countDown();
    }

    private void guard() {
        try {
            if (quitBegan.await(patience.toMillis(), TimeUnit.MILLISECONDS)
                    && exitBegan.await(patience.toMillis(), TimeUnit.MILLISECONDS)) Thread.sleep(hang);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        halt.run();
    }
}
