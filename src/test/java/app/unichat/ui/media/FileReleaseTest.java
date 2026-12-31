package app.unichat.ui.media;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Players disposed one after another cost one collection, once they stop: not one each (a full one stopped the window);
 * and never later than {@link FileRelease#AT_MOST} after the first. A player another test left may be disposed meanwhile
 * (Windows): counts are at least.
 */
class FileReleaseTest {
    private static final Duration LONG = Duration.ofHours(1);

    @AfterEach
    void putBack() {
        FileRelease.waiting(FileRelease.QUIET, FileRelease.AT_MOST);
    }

    @Test
    void playersDisposedTogetherCostOneCollectionOnceTheyStop() throws Exception {
        FileRelease.waiting(LONG, LONG); // not before the test says so
        int before = FileRelease.collections();
        FileRelease.disposed();
        FileRelease.disposed();
        FileRelease.disposed();
        assertEquals(before, FileRelease.collections(), "none while they're being disposed");
        assertEquals(1, FileRelease.waitingCollections(), "one waiting for the three");
        FileRelease.waiting(Duration.ZERO, LONG);
        FileRelease.settled();
        assertTrue(FileRelease.collections() > before, "made");
        assertEquals(0, FileRelease.waitingCollections());
        int after = FileRelease.collections();
        FileRelease.disposed();
        FileRelease.settled();
        assertTrue(FileRelease.collections() > after, "a later one has its own");
    }

    /** Disposes that never stop (a long fast scroll) don't put the collection off for good. */
    @Test
    void aCollectionComesAtMostSoLongAfterTheFirstDispose() throws Exception {
        FileRelease.waiting(LONG, LONG);
        FileRelease.settled();
        int before = FileRelease.collections();
        FileRelease.waiting(LONG, Duration.ZERO);
        FileRelease.disposed();
        FileRelease.settled();
        assertTrue(FileRelease.collections() > before, "made, however long the quiet");
    }
}
