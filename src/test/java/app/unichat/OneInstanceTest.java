package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A second Unichat on the same data folder never runs: opened again on Windows while the first sat in the tray, it
 * ended the first's local server as a leftover and the two fought over the database for hours.
 */
class OneInstanceTest {
    @TempDir
    Path dir;

    @Test
    void aSecondUnichatIsRefusedAndTheFirstIsAskedToShowItsWindow() throws Exception {
        CountDownLatch shown = new CountDownLatch(1);
        try (OneInstance first = Present.of(OneInstance.claim(dir))) {
            first.onShow(shown::countDown);
            assertNull(OneInstance.claim(dir), "the folder is the first one's");
            shown.await();
        }
        assertFalse(Files.exists(dir.resolve(OneInstance.SHOW)), "the request is taken, so it's heard once");
    }

    @Test
    void aSecondOneOpenedBeforeTheFirstListensIsStillHeard() throws Exception {
        CountDownLatch shown = new CountDownLatch(1);
        try (OneInstance first = Present.of(OneInstance.claim(dir))) {
            assertNull(OneInstance.claim(dir));
            first.onShow(shown::countDown);
            shown.await();
        }
    }

    @Test
    void theFolderIsFreeAgainOnceTheFirstEnded() throws Exception {
        Present.of(OneInstance.claim(dir)).close();
        try (OneInstance next = Present.of(OneInstance.claim(dir))) { // a Unichat that ended keeps nobody out
            next.onShow(() -> { });
            assertTrue(Files.exists(dir.resolve(OneInstance.LOCK)));
        }
        assertFalse(Files.exists(dir.resolve(OneInstance.SHOW)), "nobody was asked to show anything");
    }

    /** Whether a Unichat holds the folder, asked without asking it for anything (no show.request left). */
    @Test
    void whetherItIsHeldIsAskedWithoutDisturbingIt() throws Exception {
        assertFalse(OneInstance.held(dir), "nothing ran here");
        try (OneInstance first = OneInstance.claim(dir)) {
            assertTrue(first != null && OneInstance.held(dir), "held while it runs");
            assertFalse(Files.exists(dir.resolve(OneInstance.SHOW)), "and not asked to show its window");
        }
        assertFalse(OneInstance.held(dir), "free once it ended");
    }

    /**
     * The plain start takes its window's folder before it starts the core (a tray click meanwhile finds the window on its
     * way); the window it goes on as takes it again and goes on, asking no one to show.
     */
    @Test
    void aRunThatHoldsItsFolderGoesOnWhenItAsksAgain() throws Exception {
        try {
            assertTrue(OneInstance.first(dir));
            assertTrue(OneInstance.first(dir), "the same run, its own folder");
            assertFalse(Files.exists(dir.resolve(OneInstance.SHOW)), "no one asked to show");
            assertTrue(OneInstance.held(dir));
        } finally {
            OneInstance.letGo();
        }
    }
}
