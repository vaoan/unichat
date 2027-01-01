package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.media.MediaPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A run the platform's player spoiled ends at once, leaves nothing showing for its {@code @AfterEach}, and runs again;
 * anything else fails as ever; the last says so.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GoodClipsPlayUiTest {
    private static final AtomicInteger RUNS = new AtomicInteger();
    private static final AtomicInteger COPY_RUNS = new AtomicInteger();
    /** How many times the platform was probed when the last {@code @BeforeEach} began, and when the first run's did. */
    private static final AtomicInteger PROBED_AT_BEFORE_EACH = new AtomicInteger();
    private static final AtomicInteger PROBED_AT_FIRST_RUN = new AtomicInteger();
    /** The window the spoiled run opened and never closed, and whether it still showed when its @AfterEach began. */
    private static final java.util.concurrent.atomic.AtomicReference<javafx.stage.@org.jspecify.annotations.Nullable Stage> LEFT =
            new java.util.concurrent.atomic.AtomicReference<>();
    private static final java.util.List<Boolean> SHOWING_AT_AFTER_EACH = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Runs a player that finished spoiled, and runs after. */
    private static final AtomicInteger FINISHED_SPOILED = new AtomicInteger();
    private static final AtomicInteger AFTER_FINISHED = new AtomicInteger();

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

    @BeforeEach
    void seeTheProbes() {
        PROBED_AT_BEFORE_EACH.set(PlatformPlays.probes());
    }

    @AfterEach
    void letGo() throws Exception {
        javafx.stage.Stage left = LEFT.getAndSet(null);
        if (left != null) SHOWING_AT_AFTER_EACH.add(FxWait.fx(left::isShowing));
        OwnPlayers.letGo(dir); // to JUnit's limit, if the spoiled run's players weren't let go before it
    }

    /** A real clip: two seconds of colour. */
    private Path good() throws java.io.IOException {
        return TestClips.mp4(dir.resolve("good.mp4"), 64, 48, 50);
    }

    /** Its first run's player fails (as Windows' does a good clip): the wait for it to play ends then, and it runs again. */
    @TestTemplate
    @GoodClipsPlay
    @Order(1)
    void aRunThePlayerSpoiledEndsAtOnceAndRunsAgain() throws Exception {
        if (RUNS.incrementAndGet() > 1) {
            assertEquals(PROBED_AT_FIRST_RUN.get() + 1, PROBED_AT_BEFORE_EACH.get(),
                    "the platform was probed before this run's @BeforeEach set what the test sets (a clock of its own)");
            return; // the second run: here at all is the point
        }
        PROBED_AT_FIRST_RUN.set(PROBED_AT_BEFORE_EACH.get());
        LEFT.set(FxWait.fx(() -> { // a viewer that a run stopped half-way never closes
            javafx.stage.Stage s = new javafx.stage.Stage();
            s.setScene(new javafx.scene.Scene(new javafx.scene.layout.StackPane(), 100, 100));
            s.show();
            return s;
        }));
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "the platform fails this one");
        MediaPlayer p = FxWait.fx(() -> MediaPlayers.open(clip, why -> { }));
        FxWait.fx(() -> MediaPlayers.open(good(), why -> { })); // a player it never gets to let go (ready()'s)
        assertThrows(GoodClipsPlay.PlatformFailed.class, () -> FxWait.until("it plays", () -> p != null
                && p.getStatus() == MediaPlayer.Status.PLAYING), "the wait ends at once, not at JUnit's limit");
        throw new AssertionError("what the spoiled run says is not the test's");
    }

    @Test
    @Order(2)
    void itRanTwice() {
        assertEquals(2, RUNS.get(), "spoiled once, then run again and passed");
        assertEquals(java.util.List.of(false), SHOWING_AT_AFTER_EACH,
                "what the spoiled run left showing was closed before its @AfterEach waited for its players");
    }

    /**
     * What makes its players again itself gets past a failure (the wait goes on), until the test holds the player it
     * made: from then a failure ends the wait at once (another player in its place is none it tests).
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Order(3)
    void aFailureEndsTheWaitsOnceTheTestHoldsItsPlayer() throws Exception {
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "the platform fails this one");
        java.util.List<String> failed = new java.util.concurrent.CopyOnWriteArrayList<>();
        Path again = Files.copy(clip, dir.resolve("again.mp4"));
        java.util.List<MediaPlayer> opened = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            opened.add(app.unichat.Present.of(FxWait.fx(() -> MediaPlayers.open(clip, failed::add))));
            FxWait.until("heard failing, the wait going on", () -> !failed.isEmpty());
            GoodClipsPlay.Tries.holding();
            opened.add(app.unichat.Present.of(FxWait.fx(() -> MediaPlayers.open(again, failed::add))));
            assertThrows(GoodClipsPlay.PlatformFailed.class, () -> FxWait.until("never", () -> false),
                    "held, a failure ends the wait at once");
        } finally {
            FxWait.onFx(() -> opened.forEach(MediaPlayers::letGo));
        }
    }

    /** The app giving up on a clip (a copy, the file) in a run the platform failed one in ends its waits: none plays. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Order(4)
    void theAppGivingUpAfterAFailureEndsTheWaits() throws Exception {
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "the platform fails this one");
        java.util.List<String> failed = new java.util.concurrent.CopyOnWriteArrayList<>();
        MediaPlayer p = app.unichat.Present.of(FxWait.fx(() -> MediaPlayers.open(clip, failed::add)));
        try {
            FxWait.until("heard failing, the wait going on", () -> !failed.isEmpty());
            FxWait.onFx(() -> new PlayerTries("test", clip).failed("MEDIA_UNSUPPORTED", "the file", () -> { }, () -> { }));
            AtomicInteger looks = new AtomicInteger();
            assertThrows(GoodClipsPlay.PlatformFailed.class, () -> FxWait.until("looked at twice", () -> looks.incrementAndGet() > 1),
                    "given up, the wait ends at once"); // and without, at its second look, not JUnit's limit
        } finally {
            FxWait.onFx(() -> MediaPlayers.letGo(p));
        }
    }

    /**
     * A clip no player reads goes to its copy; the platform failing every player of the copy, the viewer's failure
     * screen ends the run's wait for it to play at once, and the run goes again (CI's Windows: the converted-video test
     * waited three minutes at "plays converted" behind the failure screen). The second run's copy plays.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Order(5)
    void aCopyThePlatformFailsEveryTryRunsAgain() throws Exception {
        boolean first = COPY_RUNS.incrementAndGet() == 1;
        Path clip = good();
        Path copy = first ? Files.writeString(dir.resolve("copy.mp4"), "the platform fails this one") : TestClips.mp4(dir.resolve("copy.mp4"), 64, 48, 50);
        MediaPlayers.refusing(f -> f.equals(clip) ? "MEDIA_UNSUPPORTED" : null); // the test's: no player reads it
        PlayableCopy.convertingWith((video, installing) -> copy);
        javafx.stage.Stage owner = TestClips.window();
        javafx.stage.Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "video", null, p -> { }));
        try {
            FxWait.until("plays converted", () -> viewer.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p
                    && p.getStatus() == MediaPlayer.Status.PLAYING);
            assertEquals(2, COPY_RUNS.get(), "the first run's copy failed every try: that run ended and this one played");
        } finally {
            MediaPlayers.refusing(f -> null);
            PlayableCopy.convertingWith(PlayableCopy.FFMPEG);
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /**
     * A player of the test's own that the platform ended at once (Windows' bursts: a fresh player ready at its end) still
     * says PLAYING, no failure handler hears it, and GStreamer (Windows, Linux) never pauses a finished player:
     * {@code MovingPictureUiTest.aPlayerLetGoPausedIsDisposedAtOnce} waited at its pause to JUnit's limit. The pause
     * sees it finished and the run goes again. Seeked to its end, it finishes at once here.
     */
    @TestTemplate
    @GoodClipsPlay
    @Order(6)
    void aPlayerThatFinishedAtOnceSpoilsItsRunRatherThanWaitForItsPause() throws Exception {
        if (FINISHED_SPOILED.get() > 0) {
            AFTER_FINISHED.incrementAndGet();
            return; // the run again: here at all is the point
        }
        Path clip = TestClips.mp4(dir.resolve("long.mp4"), 64, 48, 250);
        MediaPlayer p = app.unichat.Present.of(FxWait.fx(() -> MediaPlayers.open(clip, why -> { })));
        try {
            FxWait.until("ready", () -> p.getStatus() == MediaPlayer.Status.READY);
            FxWait.onFx(() -> {
                p.seek(p.getTotalDuration());
                MediaPlayers.play(p);
            });
            FxWait.until("finished, still saying it plays", () -> TestClips.finished(p));
            try {
                TestClips.pause(p);
            } catch (GoodClipsPlay.PlatformFailed seen) {
                FINISHED_SPOILED.incrementAndGet();
                throw seen;
            }
            throw new AssertionError("a finished player taken for paused");
        } finally {
            FxWait.onFx(() -> MediaPlayers.letGo(p));
        }
    }

    @Test
    @Order(7)
    void itRanAgainAfterItsPlayerFinished() {
        assertEquals(1, FINISHED_SPOILED.get(), "the pause of a finished player spoiled its run");
        assertEquals(1, AFTER_FINISHED.get(), "and it ran again");
    }

    /** Before a run again: fresh players play a good clip, on a platform that plays them. */
    @Test
    void thePlatformPlayingAgainIsSeen() {
        PlatformPlays.again(); // past its limit, it fails saying so
    }

    /** The fallback is told why, when it comes in place of a new player; not while new players are made. */
    @Test
    void theAppGivingUpIsTold() {
        java.util.List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        PlayerTries.whenFallingBack(told::add);
        PlayerTries.waitingWith((wait, then) -> { });
        try {
            PlayerTries tries = new PlayerTries("test", Path.of("clip.mp4"));
            tries.failed("ERROR_MEDIA_INVALID", "the file", () -> { }, () -> { });
            assertEquals(java.util.List.of(), told, "a new player, no fallback");
            new PlayerTries("test", Path.of("clip.mp4")).failed("MEDIA_UNSUPPORTED", "the file", () -> { }, () -> { });
            assertEquals(java.util.List.of("MEDIA_UNSUPPORTED"), told);
        } finally {
            PlayerTries.whenFallingBack(w -> { });
            PlayerTries.waitingWith(PlayerTries.PAUSE);
        }
    }

    @Test
    void whatTheRunThrewStandsUnlessThePlayerFailedAClip() {
        AssertionError own = new AssertionError("the test's own");
        assertSame(own, GoodClipsPlay.Tries.verdict(1, null, own), "nothing failed: its own failure, as ever");
        assertSame(own, GoodClipsPlay.Tries.verdict(GoodClipsPlay.TRIES, null, own));
        assertInstanceOf(TestAbortedException.class, GoodClipsPlay.Tries.verdict(1, "UNKNOWN", own), "run again");
        Throwable last = GoodClipsPlay.Tries.verdict(GoodClipsPlay.TRIES, "never ready", own);
        assertInstanceOf(AssertionError.class, last, "the last run fails");
        assertTrue(String.valueOf(last.getMessage()).contains("each of " + GoodClipsPlay.TRIES + " runs; the last: never ready"), last.getMessage());
        assertEquals(own, last.getCause());
    }

    /** What spoiled a run: a failure heard first, else one the test saw itself and threw; neither, nothing. */
    @Test
    void aFailureTheTestSawItselfSpoilsTheRunAsOneHeard() {
        GoodClipsPlay.PlatformFailed seen = new GoodClipsPlay.PlatformFailed("it finished at once");
        assertEquals("it finished at once", GoodClipsPlay.Tries.spoiledBy(null, seen));
        assertEquals("never ready", GoodClipsPlay.Tries.spoiledBy("never ready", seen), "the failure heard first");
        assertNull(GoodClipsPlay.Tries.spoiledBy(null, new AssertionError("the test's own")));
    }
}
