package app.unichat;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A snapshot run's end halts the JVM only once exiting has begun and hangs: a quit still writing on a loaded computer is
 * never cut (a window alone's settings went missing when a fixed 4 s from the quit's start ran out first).
 */
class SnapshotEndTest {
    private static final Duration NO_LIMIT = Duration.ofDays(1);

    @Test
    void aQuitStillWritingIsNeverHaltedAndExitingThatHangsIs() throws Exception {
        CountDownLatch halted = new CountDownLatch(1);
        SnapshotEnd end = new SnapshotEnd(NO_LIMIT, Duration.ZERO, halted::countDown);
        Thread guard = end.quit(() -> { }); // its writes still going: exiting hasn't begun
        while (guard.isAlive() && guard.getState() != Thread.State.TIMED_WAITING) Thread.onSpinWait(); // where it would have halted
        assertEquals(1, halted.getCount(), "not halted before exiting began");
        end.exiting();
        halted.await();
        guard.join();
    }

    @Test
    void aQuitThatNeverReachesItsExitIsHaltedAnyway() throws Exception {
        CountDownLatch halted = new CountDownLatch(1);
        new SnapshotEnd(Duration.ZERO, NO_LIMIT, halted::countDown).quit(() -> { });
        halted.await();
    }

}
