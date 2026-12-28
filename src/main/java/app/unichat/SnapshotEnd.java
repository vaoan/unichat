package app.unichat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A snapshot run's end, once its picture is out: it quits as the app does (what's waiting sent, the settings and the
 * window's place on disk, then the JVM exits), and the JVM is halted only if that hangs. The countdown to the halt starts
 * when exiting begins ({@link #exiting}, a shutdown hook), so a slow quit on a loaded computer is never cut before its
 * writes; a quit that never reaches its exit is halted after {@code beforeExit}.
 */
final class SnapshotEnd {
    /** How long exiting may hang (an AWT or FX thread that never lets go) before the JVM is halted. */
    static final Duration EXIT_HANG = Duration.ofSeconds(4);

    private final CountDownLatch exitBegan = new CountDownLatch(1);
    private final Duration beforeExit;
    private final Duration hang;
    private final Runnable halt;

    /** {@code beforeExit}: how long the quit may take to reach its exit; {@code hang}: how long exiting may take after. */
    SnapshotEnd(Duration beforeExit, Duration hang, Runnable halt) {
        this.beforeExit = beforeExit;
        this.hang = hang;
        this.halt = halt;
    }

    /** The real one: the quit's own limit ({@link Shutdown#LIMIT}) plus {@link #EXIT_HANG}, then {@link Runtime#halt}. */
    static SnapshotEnd ofThisProgram() {
        SnapshotEnd end = new SnapshotEnd(Shutdown.LIMIT.plus(EXIT_HANG), EXIT_HANG,
                () -> Runtime.getRuntime().halt(0)); // NOPMD: DoNotTerminateVM, a snapshot run whose quitting hung ends anyway
        Runtime.getRuntime().addShutdownHook(new Thread(end::exiting, "snapshot-exiting"));
        return end;
    }

    /** Starts the guard (a daemon thread), then {@code quit}. Returns the guard. */
    Thread quit(Runnable quit) {
        Thread guard = new Thread(this::guard, "snapshot-guard");
        guard.setDaemon(true);
        guard.start();
        quit.run();
        return guard;
    }

    /** Exiting has begun: the quit's writes are done, and {@code hang} is all it has left. */
    void exiting() {
        exitBegan.countDown();
    }

    private void guard() {
        try {
            if (exitBegan.await(beforeExit.toMillis(), TimeUnit.MILLISECONDS)) Thread.sleep(hang);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        halt.run();
    }
}
