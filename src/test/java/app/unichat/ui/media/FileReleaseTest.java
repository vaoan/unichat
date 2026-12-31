package app.unichat.ui.media;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Players disposed one after another cost one collection, once they stop: not one each (a full one stopped the window). */
class FileReleaseTest {
    @AfterEach
    void putBack() {
        FileRelease.waiting(FileRelease.QUIET);
    }

    @Test
    void playersDisposedTogetherCostOneCollectionOnceTheyStop() throws Exception {
        FileRelease.waiting(Duration.ofHours(1)); // not before the test says so
        int before = FileRelease.collections();
        FileRelease.disposed();
        FileRelease.disposed();
        FileRelease.disposed();
        assertEquals(before, FileRelease.collections(), "none while they're being disposed");
        assertEquals(1, FileRelease.LATER.getQueue().size(), "one waiting for the three");
        FileRelease.waiting(Duration.ZERO);
        settled();
        assertEquals(before + 1, FileRelease.collections(), "one for the three");
        FileRelease.disposed();
        settled();
        assertEquals(before + 2, FileRelease.collections(), "a later one has its own");
    }

    /** What's due on its thread done (a collection waiting no time is due at once). */
    private static void settled() throws InterruptedException, ExecutionException {
        var _ = FileRelease.LATER.schedule(() -> { }, 0, TimeUnit.MILLISECONDS).get(); // what was due has run
    }
}
