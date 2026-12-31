package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.service.MediaSource;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A clip's players failing (JavaFX's on Windows, about one good clip in ten, several in a row now and then), faked here
 * by {@link MediaPlayers#refusing}: fresh players a moment apart, then a copy ffmpeg makes ({@link PlayableCopy}, faked
 * too), then the fallback; in the chat and in the viewer.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PlayerTriesUiTest {
    /** The most failures in a row of one good clip CI's Windows saw: a clip is still played after them. */
    private static final int IN_A_ROW = 3;

    @TempDir Path dir;
    private final List<String> logged = new CopyOnWriteArrayList<>();
    /** What the fake converter was asked to convert. */
    private final List<Path> converted = new CopyOnWriteArrayList<>();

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
    }

    @AfterEach
    void putBack() throws Exception {
        MediaLog.sendTo(System.err::println);
        MediaPlayers.refusing(f -> false);
        PlayableCopy.convertingWith(PlayableCopy.FFMPEG);
        OwnPlayers.letGo(dir);
    }

    @Test
    void eachWaitIsTwiceTheOneBefore() {
        assertEquals(List.of(150L, 300L, 600L), java.util.stream.IntStream.rangeClosed(1, PlayerTries.TRIES - 1)
                .mapToObj(i -> Math.round(PlayerTries.waitAfter(i).toMillis())).toList());
    }

    /** Its first players failing as many times in a row as Windows' did, the clip plays: no copy made. */
    @GoodClipsPlay
    void aClipWhosePlayersFailPlaysWithTheFirstOneThatDoesnt() throws Exception {
        Path clip = clip();
        AtomicInteger refused = new AtomicInteger();
        MediaPlayers.refusing(f -> f.equals(clip) && refused.getAndIncrement() < IN_A_ROW);
        convertTo(null);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays", () -> playing(video.player(), clip));
            assertEquals(IN_A_ROW, logged.size(), logged.toString());
            for (int i = 0; i < logged.size(); i++) assertTrue(logged.get(i).endsWith(next(i + 1)), logged.get(i));
            assertEquals(List.of(), converted, "no copy for a clip that played");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Every player of the clip failing, the copy ffmpeg makes plays in its place. */
    @GoodClipsPlay
    void aClipWhosePlayersAllFailPlaysTheCopyFfmpegMade() throws Exception {
        Path clip = clip();
        Path copy = dir.resolve("copy.mp4");
        MediaPlayers.refusing(clip::equals);
        convertTo(copy);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("the copy plays", () -> playing(video.player(), copy));
            assertEquals(List.of(clip), converted);
            assertEquals(PlayerTries.TRIES, logged.size(), logged.toString());
            assertTrue(logged.getLast().contains("inline video") && logged.getLast().endsWith("converting it"), logged.toString());
            assertTrue(FxWait.fx(() -> video.lookupAll(".progress-indicator").isEmpty()), "nothing says it's converting any more");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** While the copy is made it says so; its players failing too, the file chip comes, each failure logged. */
    @Test
    void aCopyWhosePlayersFailTooIsTheFileAndSaysItsBeingMadeMeanwhile() throws Exception {
        Path clip = clip();
        CountDownLatch made = new CountDownLatch(1);
        MediaPlayers.refusing(f -> true);
        PlayableCopy.convertingWith((video, installing) -> {
            converted.add(video);
            assertTrue(made.await(30, TimeUnit.SECONDS), "the test let it finish");
            return dir.resolve("copy.mp4");
        });
        Stage stage = window();
        Node chip = FxWait.fx(StackPane::new);
        InlineVideo video = inline(stage, clip, () -> chip);
        try {
            FxWait.until("says it's being converted", () -> video.getChildren().stream().anyMatch(n -> n instanceof ProgressIndicator p
                    && I18n.t("video.preparing").equals(p.getAccessibleText())));
            made.countDown();
            FxWait.until("its file instead", () -> video.getChildren().equals(List.of(chip)));
            assertEquals(2 * PlayerTries.TRIES, logged.size(), "the clip's players, then the copy's: " + logged);
            assertTrue(logged.get(PlayerTries.TRIES - 1).endsWith("converting it"), logged.toString());
            assertTrue(logged.getLast().endsWith("file chip"), logged.toString());
        } finally {
            made.countDown();
            FxWait.onFx(stage::close);
        }
    }

    @GoodClipsPlay
    void theViewersPlayersFailingTheCopyPlays() throws Exception {
        Path clip = clip();
        Path copy = dir.resolve("copy.mp4");
        MediaPlayers.refusing(clip::equals);
        convertTo(copy);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("the copy plays", () -> playing((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER), copy));
            assertEquals(List.of(clip), converted);
            assertEquals(PlayerTries.TRIES, logged.size(), logged.toString());
            for (int i = 0; i < PlayerTries.TRIES - 1; i++) assertTrue(logged.get(i).endsWith(next(i + 1)), logged.get(i));
            assertTrue(logged.getLast().contains("video viewer") && logged.getLast().endsWith("converting it"), logged.toString());
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    @GoodClipsPlay
    void theViewerPlaysWithTheFirstPlayerThatDoesnt() throws Exception {
        Path clip = clip();
        AtomicInteger refused = new AtomicInteger();
        MediaPlayers.refusing(f -> f.equals(clip) && refused.getAndIncrement() < IN_A_ROW);
        convertTo(null);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER), clip));
            assertEquals(IN_A_ROW, logged.size(), logged.toString());
            assertEquals(List.of(), converted);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    @Test
    void theViewersCopyFailingTooOffersTheSystemPlayer() throws Exception {
        Path clip = clip();
        MediaPlayers.refusing(f -> true);
        convertTo(dir.resolve("copy.mp4"));
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("offers another app", () -> viewer.getScene().getRoot().lookupAll(".primary-button").size() == 1);
            assertEquals(2 * PlayerTries.TRIES, logged.size(), logged.toString());
            assertTrue(logged.getLast().endsWith("failure screen"), logged.toString());
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** A player saying PLAYING with its time standing still (rate 0 here; Windows froze by itself) is made again. */
    @GoodClipsPlay
    void aPlayerWhoseTimeStandsStillIsMadeAgain() throws Exception {
        GoodClipsPlay.Tries.expect("stalled");
        Path clip = clip();
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays", () -> playing(video.player(), clip));
            MediaPlayer first = Present.of(FxWait.fx(video::player));
            FxWait.onFx(() -> first.setRate(0));
            FxWait.until("a new player plays", () -> video.player() != first && playing(video.player(), clip));
            assertTrue(logged.getFirst().contains("stalled") && logged.getFirst().endsWith(next(1)), logged.toString());
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    private Path clip() throws java.io.IOException {
        return TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 50);
    }

    /** The fake converter: notes what it was asked, and copies the clip asked to {@code to} (null: it's never asked). */
    private void convertTo(@Nullable Path to) {
        PlayableCopy.convertingWith((video, installing) -> {
            converted.add(video);
            if (to == null) throw new java.io.IOException("never asked");
            return Files.copy(video, to, StandardCopyOption.REPLACE_EXISTING);
        });
    }

    private static String next(int failures) {
        return "trying a new player in " + Math.round(PlayerTries.waitAfter(failures).toMillis()) + " ms";
    }

    private Stage window() throws InterruptedException {
        return FxWait.fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(new StackPane(), 320, 240));
            s.show();
            return s;
        });
    }

    private static InlineVideo inline(Stage stage, Path clip, java.util.function.Supplier<Node> onFailure) throws InterruptedException {
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        return FxWait.fx(() -> {
            InlineVideo v = new InlineVideo(source, "mxc://s/1", 160, 120, onFailure);
            ((StackPane) stage.getScene().getRoot()).getChildren().add(v);
            return v;
        });
    }

    /** Whether {@code p} plays {@code file}. */
    private static boolean playing(@Nullable MediaPlayer p, Path file) {
        return p != null && p.getStatus() == MediaPlayer.Status.PLAYING && Path.of(URI.create(p.getMedia().getSource())).equals(file);
    }
}
