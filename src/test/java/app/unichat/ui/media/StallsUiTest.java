package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.ui.media.TestClips.inline;
import static app.unichat.ui.media.TestClips.playing;
import static app.unichat.ui.media.TestClips.window;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A player that says PLAYING with its time standing still (Windows froze now and then) is made again; in the viewer the
 * next one goes on from where it was; a paused one is no stall. The checks are the test's to make
 * ({@link StallWatch#checkingWith}), and read a time standing still for the player the test freezes
 * ({@link StallWatch#readingTimeWith}: rate 0, tried first, stands still on the Mac but not on Windows).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StallsUiTest {
    @TempDir Path dir;
    private final List<String> logged = new CopyOnWriteArrayList<>();
    private final java.util.Set<MediaPlayer> frozen = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** The checks of the players playing, made when the test says. */
    private final List<java.util.function.BooleanSupplier> checks = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void listen() {
        MediaLog.sendTo(logged::add);
        StallWatch.checkingWith(checks::add);
        StallWatch.readingTimeWith(p -> frozen.contains(p) ? Duration.millis(500) : p.getCurrentTime());
    }

    @AfterEach
    void putBack() throws Exception {
        MediaLog.sendTo(System.err::println);
        StallWatch.checkingWith(StallWatch.EVERY_SECOND);
        StallWatch.readingTimeWith(MediaPlayer::getCurrentTime);
        StallWatch.whenChecksStop(p -> { });
        OwnPlayers.letGo(dir);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipWhoseTimeStandsStillIsMadeAgain() throws Exception {
        GoodClipsPlay.Tries.expect("stalled");
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 50);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays", () -> playing(video.player(), clip));
            MediaPlayer first = Present.of(FxWait.fx(video::player));
            GoodClipsPlay.Tries.holding();
            frozen.add(first);
            standsStill();
            FxWait.until("a new player plays", () -> video.player() != first && playing(video.player(), clip));
            assertTrue(logged.stream().anyMatch(l -> l.contains("stalled") && l.contains("trying a new player")), logged.toString());
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Ten seconds of video stalling past its middle: the next player goes on from there, not from the start. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theViewersNextPlayerGoesOnFromWhereItStalled() throws Exception {
        GoodClipsPlay.Tries.expect("stalled");
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 250);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing(player(viewer), clip));
            FxWait.onFx(() -> bar(viewer).seekTo(0.6));
            FxWait.until("past the middle", () -> playing(player(viewer), clip) && Present.of(player(viewer)).getCurrentTime().toSeconds() >= 6);
            MediaPlayer first = Present.of(FxWait.fx(() -> player(viewer)));
            GoodClipsPlay.Tries.holding();
            frozen.add(first);
            standsStill();
            FxWait.until("a new player shows a frame", () -> player(viewer) != first && playing(player(viewer), clip)
                    && Present.of(player(viewer)).getCurrentTime().greaterThan(Duration.ZERO));
            double at = FxWait.fx(() -> Present.of(player(viewer)).getCurrentTime().toSeconds());
            assertTrue(at >= 5.5, "from where it was, not the start: " + at + " s");
            assertTrue(logged.stream().anyMatch(l -> l.contains("video viewer") && l.contains("stalled")), logged.toString());
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** Paused, its time stands still and that's no stall: its checks stop, the same player stays. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aPausedPlayerIsNoStall() throws Exception {
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 250);
        List<MediaPlayer> stopped = new CopyOnWriteArrayList<>();
        StallWatch.whenChecksStop(stopped::add);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing(player(viewer), clip));
            MediaPlayer first = Present.of(FxWait.fx(() -> player(viewer)));
            GoodClipsPlay.Tries.holding();
            logged.clear(); // what the app got past before, and its players' checks
            checkOnce();
            stopped.clear();
            frozen.add(first); // and paused: its time stands still, and it's no stall
            FxWait.onFx(first::pause);
            FxWait.until("paused", () -> first.getStatus() == MediaPlayer.Status.PAUSED);
            standsStill();
            assertEquals(List.of(first), stopped, "its checks stopped");
            assertSame(first, FxWait.fx(() -> player(viewer)));
            assertEquals(List.of(), logged);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /**
     * Played again while its checks go on (a clip in the chat loops), a player has one clock, not one more each time;
     * played again once they stopped (a pause), they start again.
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerHasOneClockAndItStartsAgainWithItsNextPlay() throws Exception {
        MediaPlayer p = Present.of(FxWait.fx(() -> MediaPlayers.open(TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 250), why -> { })));
        List<String> broken = new CopyOnWriteArrayList<>();
        FxWait.onFx(() -> StallWatch.watch(p, broken::add));
        try {
            FxWait.onFx(() -> MediaPlayers.play(p));
            FxWait.until("plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
            FxWait.onFx(p::pause);
            FxWait.until("paused", () -> p.getStatus() == MediaPlayer.Status.PAUSED);
            FxWait.onFx(() -> MediaPlayers.play(p));
            FxWait.until("plays again", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
            assertEquals(1, checks.size(), "played again with its checks on: the same clock");
            FxWait.onFx(p::pause);
            FxWait.until("paused again", () -> p.getStatus() == MediaPlayer.Status.PAUSED);
            checkOnce();
            assertEquals(0, checks.size(), "paused, its checks stopped");
            FxWait.onFx(() -> MediaPlayers.play(p));
            FxWait.until("its checks started again", () -> checks.size() == 1);
            assertEquals(List.of(), broken);
        } finally {
            FxWait.onFx(() -> MediaPlayers.letGo(p));
        }
    }

    /** The app's clock checks until a check says no more, then stops. */
    @Test
    void theClockStopsWhenItsCheckSaysSo() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        javafx.animation.Timeline clock = FxWait.fx(() -> StallWatch.checking(Duration.millis(1), () -> {
            asked.countDown();
            return false;
        }));
        asked.await(); // JUnit's limit, if never
        FxWait.settled();
        assertEquals(javafx.animation.Animation.Status.STOPPED, FxWait.fx(clock::getStatus));
    }

    /** As many checks as a stall takes, each of every player playing: one standing still is stalled. */
    private void standsStill() throws InterruptedException {
        for (int i = 0; i <= Stall.CHECKS; i++) checkOnce();
    }

    /** One check of every player whose checks go on; those that say no more stop. */
    private void checkOnce() throws InterruptedException {
        FxWait.onFx(() -> checks.removeIf(c -> !c.getAsBoolean()));
    }

    private static @org.jspecify.annotations.Nullable MediaPlayer player(Stage viewer) {
        return (MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER);
    }

    private static VideoControls bar(Stage viewer) {
        return (VideoControls) ((BorderPane) viewer.getScene().getRoot()).getBottom();
    }
}
