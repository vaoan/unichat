package app.unichat;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A snapshot run's end halts the JVM only when a step of quitting hangs, each counted from where it can begin: a quit
 * still writing on a loaded computer is never cut (a window alone's settings went missing when a fixed 4 s from the
 * quit's start ran out first).
 */
class SnapshotEndTest {
    private static final Duration NO_LIMIT = Duration.ofDays(1);

    private final CountDownLatch halted = new CountDownLatch(1);

    /**
     * Waits until {@code guard} waits for a step of quitting ({@code onALatch}: parked on a latch) or for exiting's own
     * time (asleep: parked on nothing), or has ended: the point where it would have halted.
     */
    private static void waiting(Thread guard, boolean onALatch) {
        while (guard.isAlive() && !(guard.getState() == Thread.State.TIMED_WAITING && parkedOnALatch(guard) == onALatch)) {
            Thread.onSpinWait();
        }
    }

    private static boolean parkedOnALatch(Thread guard) {
        return java.util.concurrent.locks.LockSupport.getBlocker(guard) != null;
    }

    @Test
    void aQuitTheUiThreadHasNotStartedIsNotHalted() throws Exception {
        SnapshotEnd end = new SnapshotEnd(NO_LIMIT, Duration.ZERO, halted::countDown);
        end.exiting(); // only the UI thread's start is still to come
        Thread guard = end.quit(() -> { });
        waiting(guard, true);
        assertEquals(1, halted.getCount(), "not halted before the quit began");
        end.began();
        halted.await();
    }

    @Test
    void aQuitStillWritingIsNotHaltedAndExitingThatHangsIs() throws Exception {
        SnapshotEnd end = new SnapshotEnd(NO_LIMIT, Duration.ZERO, halted::countDown);
        end.began();
        Thread guard = end.quit(() -> { });
        waiting(guard, true);
        assertEquals(1, halted.getCount(), "not halted before exiting began");
        Thread hook = end.exitHook(); // as the JVM runs it, exiting
        hook.start();
        halted.await();
    }

    @Test
    void exitingHasItsTimeBeforeTheHalt() throws Exception {
        SnapshotEnd end = new SnapshotEnd(NO_LIMIT, NO_LIMIT, halted::countDown);
        end.began();
        end.exiting();
        Thread guard = end.quit(() -> { });
        waiting(guard, false); // both steps done: what it waits for is exiting's own time
        assertEquals(1, halted.getCount(), "not halted while exiting has time left");
        guard.interrupt(); // that time over
        halted.await();
    }

    @Test
    void aQuitThatNeverStartsIsHaltedAnyway() throws Exception {
        new SnapshotEnd(Duration.ZERO, NO_LIMIT, halted::countDown).quit(() -> { });
        halted.await();
    }

    @Test
    void aQuitThatNeverReachesItsExitIsHaltedAnyway() throws Exception {
        SnapshotEnd end = new SnapshotEnd(Duration.ZERO, NO_LIMIT, halted::countDown);
        end.began();
        end.quit(() -> { });
        halted.await();
    }
}
