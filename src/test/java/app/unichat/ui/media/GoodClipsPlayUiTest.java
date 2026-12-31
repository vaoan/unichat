package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.media.MediaPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A run the platform's player spoiled ends at once and runs again; anything else fails as ever; the last says so. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GoodClipsPlayUiTest {
    private static final AtomicInteger RUNS = new AtomicInteger();

    @TempDir Path dir;

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null); // another UI test started it
        }
        up.get(); // lesson-ok: test-future-join (the toolkit is up)
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void letGo() throws Exception { OwnPlayers.letGo(dir); }

    /** Its first run's player fails (as Windows' does a good clip): the wait for it to play ends then, and it runs again. */
    @GoodClipsPlay
    @Order(1)
    void aRunThePlayerSpoiledEndsAtOnceAndRunsAgain() throws Exception {
        if (RUNS.incrementAndGet() > 1) return; // the second run: here at all is the point
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "the platform fails this one");
        MediaPlayer p = FxWait.fx(() -> MediaPlayers.open(clip, why -> { }));
        try {
            assertThrows(GoodClipsPlay.PlatformFailed.class, () -> FxWait.until("it plays", () -> p != null
                    && p.getStatus() == MediaPlayer.Status.PLAYING), "the wait ends at once, not at JUnit's limit");
        } finally {
            if (p != null) FxWait.onFx(() -> MediaPlayers.letGo(p));
        }
        throw new AssertionError("what the spoiled run says is not the test's");
    }

    @Test
    @Order(2)
    void itRanTwice() {
        assertEquals(2, RUNS.get(), "spoiled once, then run again and passed");
    }

    @Test
    void whatTheRunThrewStandsUnlessThePlayerFailedAClip() {
        AssertionError own = new AssertionError("the test's own");
        assertSame(own, GoodClipsPlay.Tries.verdict(1, null, own), "nothing failed: its own failure, as ever");
        assertSame(own, GoodClipsPlay.Tries.verdict(GoodClipsPlay.TRIES, null, own));
        assertInstanceOf(TestAbortedException.class, GoodClipsPlay.Tries.verdict(1, "UNKNOWN", own), "run again");
        Throwable last = GoodClipsPlay.Tries.verdict(GoodClipsPlay.TRIES, "never ready", own);
        assertInstanceOf(AssertionError.class, last, "the last run fails");
        assertTrue(String.valueOf(last.getMessage()).contains("each of 3 runs; the last: never ready"), last.getMessage());
        assertEquals(own, last.getCause());
    }
}
