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
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.ui.media.TestClips.inline;
import static app.unichat.ui.media.TestClips.playing;
import static app.unichat.ui.media.TestClips.window;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A player that says PLAYING with its time standing still (Windows froze now and then) is made again; in the viewer the
 * next one goes on from where it was; a paused one is no stall. Checks come every quarter second here, and read a
 * time standing still for the player the test freezes ({@link MediaPlayers#readingTimeWith}: rate 0, tried first,
 * stands still on the Mac but not on Windows).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StallsUiTest {
    @TempDir Path dir;
    private final List<String> logged = new CopyOnWriteArrayList<>();
    private final java.util.Set<MediaPlayer> frozen = java.util.concurrent.ConcurrentHashMap.newKeySet();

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
        MediaPlayers.checkingStallsEvery(Duration.millis(250));
        MediaPlayers.readingTimeWith(p -> frozen.contains(p) ? Duration.millis(500) : p.getCurrentTime());
    }

    @AfterEach
    void putBack() throws Exception {
        MediaLog.sendTo(System.err::println);
        MediaPlayers.checkingStallsEvery(MediaPlayers.STALL_CHECK);
        MediaPlayers.readingTimeWith(MediaPlayer::getCurrentTime);
        MediaPlayers.whenStallChecksStop(p -> { });
        OwnPlayers.letGo(dir);
    }

    @GoodClipsPlay(appTriesAgain = true)
    void aClipWhoseTimeStandsStillIsMadeAgain() throws Exception {
        GoodClipsPlay.Tries.expect("stalled");
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 50);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays", () -> playing(video.player(), clip));
            MediaPlayer first = Present.of(FxWait.fx(video::player));
            frozen.add(first);
            FxWait.until("a new player plays", () -> video.player() != first && playing(video.player(), clip));
            assertTrue(logged.getFirst().contains("stalled") && logged.getFirst().contains("trying a new player"), logged.toString());
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Ten seconds of video stalling past its middle: the next player goes on from there, not from the start. */
    @GoodClipsPlay(appTriesAgain = true)
    void theViewersNextPlayerGoesOnFromWhereItStalled() throws Exception {
        GoodClipsPlay.Tries.expect("stalled");
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 250);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing(player(viewer), clip));
            MediaPlayer first = Present.of(FxWait.fx(() -> player(viewer)));
            FxWait.onFx(() -> bar(viewer).seekTo(0.6));
            FxWait.until("past the middle", () -> first.getCurrentTime().toSeconds() >= 6);
            frozen.add(first);
            FxWait.until("a new player shows a frame", () -> player(viewer) != first && playing(player(viewer), clip)
                    && Present.of(player(viewer)).getCurrentTime().greaterThan(Duration.ZERO));
            double at = FxWait.fx(() -> Present.of(player(viewer)).getCurrentTime().toSeconds());
            assertTrue(at >= 5.5, "from where it was, not the start: " + at + " s");
            assertTrue(logged.getFirst().contains("video viewer") && logged.getFirst().contains("stalled"), logged.toString());
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** Paused, its time stands still and that's no stall: its checks stop, the same player stays. */
    @GoodClipsPlay(appTriesAgain = true)
    void aPausedPlayerIsNoStall() throws Exception {
        Path clip = TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 250);
        List<MediaPlayer> stopped = new CopyOnWriteArrayList<>();
        MediaPlayers.whenStallChecksStop(stopped::add);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing(player(viewer), clip));
            MediaPlayer first = Present.of(FxWait.fx(() -> player(viewer)));
            frozen.add(first); // and paused: its time stands still, and it's no stall
            FxWait.onFx(first::pause);
            FxWait.until("its checks stopped", () -> stopped.contains(first));
            assertSame(first, FxWait.fx(() -> player(viewer)));
            assertEquals(List.of(), logged);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    private static @org.jspecify.annotations.Nullable MediaPlayer player(Stage viewer) {
        return (MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER);
    }

    private static VideoControls bar(Stage viewer) {
        return (VideoControls) ((BorderPane) viewer.getScene().getRoot()).getBottom();
    }
}
