package app.unichat.ui.media;

import app.unichat.support.Later;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Players disposed one after another cost one collection, once they stop: not one each (a full one stopped the
 * window); and a dispose never waits for it longer than {@link FileRelease#AT_MOST}, however many follow it.
 */
class FileReleaseTest {
    private static final long QUIET = FileRelease.QUIET.toMillis();
    private final ManualLater clock = new ManualLater();

    @BeforeEach
    void manual() {
        FileRelease.timingWith(clock);
    }

    @AfterEach
    void putBack() {
        FileRelease.timingWith(Later.REAL);
    }

    @Test
    void playersDisposedTogetherCostOneCollectionOnceTheyStop() throws Exception {
        int before = FileRelease.collections();
        FileRelease.disposed();
        clock.runDue(QUIET / 2);
        FileRelease.disposed();
        FileRelease.disposed();
        clock.runDue(QUIET - 1);
        FileRelease.settled();
        assertEquals(before, FileRelease.collections(), "none while they're being disposed");
        clock.runDue(1);
        FileRelease.settled();
        assertEquals(before + 1, FileRelease.collections(), "one, its quiet after the last");
        assertEquals(0, clock.pending(), "nothing more waiting");
        FileRelease.disposed();
        clock.runDue(QUIET);
        FileRelease.settled();
        assertEquals(before + 2, FileRelease.collections(), "a later one has its own");
    }

    /** Disposes that never stop (a long fast scroll) don't put the collection off for good. */
    @Test
    void aCollectionComesAtMostSoLongAfterTheFirstDispose() throws Exception {
        int before = FileRelease.collections();
        long step = QUIET - 1;
        for (long t = 0; t < FileRelease.AT_MOST.toMillis(); t += step) {
            FileRelease.disposed();
            clock.runDue(Math.min(step, FileRelease.AT_MOST.toMillis() - t));
        }
        FileRelease.settled();
        assertEquals(before + 1, FileRelease.collections(), "made, the disposes going on");
    }

    @Test
    void whatsWaitingCanBeMadeNow() throws Exception {
        int before = FileRelease.collections();
        FileRelease.dueNow();
        FileRelease.settled();
        assertEquals(before, FileRelease.collections(), "nothing waiting, nothing made");
        FileRelease.disposed();
        FileRelease.dueNow();
        FileRelease.settled();
        assertEquals(before + 1, FileRelease.collections());
        assertEquals(0, clock.pending(), "and nothing left for later");
    }
}
