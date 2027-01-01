package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import app.unichat.service.MediaSource;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import app.unichat.Present;
import org.jspecify.annotations.Nullable;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real playback of a real mp4. {@code ./mvnw test -Dtest=VideoUiTest -Dunichat.uiTests=true}. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class VideoUiTest {
    @TempDir Path dir;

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

    /**
     * Every player the test made let go before JUnit deletes its folder: on Windows a player still open holds its file
     * ({@code whatCantPlayShowsTheFallbackInstead}'s was, letting go being on a thread of its own).
     */
    @org.junit.jupiter.api.AfterEach
    void everyPlayerLetGo() throws Exception {
        PlayableCopy.convertingWith(PlayableCopy.FFMPEG);
        FxWait.onFx(VideoControls::forgetWhatCarriesOver); // a run sped up, run again, sped the next test's up past its top
        OwnPlayers.letGo(dir);
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }

    private Path mp4() throws IOException {
        return mp4(160, 120);
    }

    private Path mp4(int width, int height) throws IOException {
        return TestClips.mp4(dir.resolve("clip-" + width + "x" + height + ".mp4"), width, height, 50);
    }

    /** Until {@code c}; never met, the failure says each player's status then (Windows: one never played, unsaid). */
    private static void await(Callable<Boolean> c, String what) throws InterruptedException {
        app.unichat.ui.Waits.until(what, c, MediaPlayers::statuses);
    }

    /** What a clip that can't play shows instead, as the chat's file chip: told apart by its id. */
    private static Node fileChip() {
        javafx.scene.control.Label chip = new javafx.scene.control.Label("file chip");
        chip.setId("file-chip");
        return chip;
    }

    /** {@code v} playing; it giving up for its file chip fails at once, not at JUnit's limit. Not on the UI thread. */
    private static void inlinePlays(InlineVideo v, String what) throws InterruptedException {
        await(() -> playing(v) || v.lookup("#file-chip") != null, what + ", or its file chip instead");
        assertNull(fx(() -> v.lookup("#file-chip")), "it gave up for its file chip before " + what + " (see \"Media not shown\" above)");
    }

    private Stage window(StackPane root) throws InterruptedException {
        return fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(root, 320, 240));
            s.show();
            return s;
        });
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipPlaysMutedAndLoopsAndIsLetGoWhenItLeaves() throws Exception {
        Path clip = mp4();
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = fx(StackPane::new);
        Stage stage = window(root);
        InlineVideo[] video = new InlineVideo[1];
        FxWait.onFx(() -> {
            video[0] = new InlineVideo(source, "mxc://s/1", 160, 120, VideoUiTest::fileChip);
            root.getChildren().add(video[0]);
        });
        inlinePlays(video[0], "plays");
        MediaPlayer player = Present.of(video[0].player());
        assertTrue(player.isMute());
        assertEquals(MediaPlayer.INDEFINITE, player.getCycleCount());

        fx(() -> root.getChildren().remove(video[0]));
        await(() -> video[0].player() == null, "released");
        // Disposed once it's heard stopped, on a thread of its own: waited for, not looked at (Linux, CI: still STOPPED).
        await(() -> player.getStatus() == MediaPlayer.Status.DISPOSED, "disposed");
        FxWait.onFx(stage::close);
    }

    /** Nobody can see Unichat: the clip's native player and its visibility timeline go, and come back once it's seen. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipIsLetGoWhileNobodyCanSeeUnichatAndPlaysAgainOnceSeen() throws Exception {
        Path clip = mp4();
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = fx(StackPane::new);
        Stage stage = window(root);
        InlineVideo[] video = new InlineVideo[1];
        FxWait.onFx(() -> {
            video[0] = new InlineVideo(source, "mxc://s/1", 160, 120, VideoUiTest::fileChip);
            root.getChildren().add(video[0]);
        });
        inlinePlays(video[0], "plays");
        try {
            app.unichat.support.Seen.reset(false);
            await(() -> video[0].player() == null, "let go while unseen");
            app.unichat.support.Seen.reset(true);
            inlinePlays(video[0], "plays again once seen");
        } finally {
            app.unichat.support.Seen.reset(true);
            FxWait.onFx(stage::close);
        }
    }

    @Test
    void whatCantPlayShowsTheFallbackInstead() throws Exception {
        Path bad = Files.writeString(dir.resolve("roto.mp4"), "esto no es un video");
        PlayableCopy.convertingWith((video, installing) -> {
            throw new IOException("ffmpeg can't read it either");
        });
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(bad);
        StackPane root = fx(StackPane::new);
        Stage stage = window(root);
        Node fallback = fx(StackPane::new);
        InlineVideo[] video = new InlineVideo[1];
        FxWait.onFx(() -> {
            video[0] = new InlineVideo(source, "mxc://s/1", 160, 120, () -> fallback);
            root.getChildren().add(video[0]);
        });
        await(() -> video[0].getChildren().contains(fallback), "fallback shown");
        assertNull(fx(video[0]::player));
        FxWait.onFx(stage::close);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void theViewerPlaysAndClosingItLetsGo() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        OwnPlayers.playing(viewer, "viewer plays");
        MediaPlayer player = Present.of((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER));
        GoodClipsPlay.Tries.holding();
        await(() -> player.getCurrentTime().greaterThan(javafx.util.Duration.ZERO), "a frame on screen");
        FxWait.settled();
        FxWait.onFx(() -> {
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(viewer.getScene().snapshot(null), null), "png",
                    Path.of(System.getProperty("java.io.tmpdir"), "unichat-video-viewer.png").toFile());
        });
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
        await(() -> player.getStatus() == MediaPlayer.Status.DISPOSED, "released");
        assertFalse(fx(viewer::isShowing));
    }

    /**
     * A player let go while its viewer still shows (as one failing midway is) says DISPOSED off the FX thread: the viewer's
     * controls must not hear that and draw there (CI's "media-let-go: Not on FX application thread", out of
     * VideoControls.showPlaying). JavaFX refuses only a change to a window showing: one closed first says nothing.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void aPlayerLetGoWhileShownDrawsNothingOffTheFxThread() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        OwnPlayers.playing(viewer, "viewer plays");
        MediaPlayer player = Present.of((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER));
        GoodClipsPlay.Tries.holding();
        java.util.List<Throwable> offFx = new java.util.concurrent.CopyOnWriteArrayList<>();
        Thread.UncaughtExceptionHandler was = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> offFx.add(e));
        try {
            FxWait.onFx(() -> MediaPlayers.letGo(player));
            await(() -> player.getStatus() == MediaPlayer.Status.DISPOSED, "released");
            var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
            FxWait.settled();
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(was);
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
        assertEquals(java.util.List.of(), offFx.stream().map(Throwable::toString).toList());
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void theViewerKeysChangeSpeedJumpToTheEndAndPlayAgain() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        OwnPlayers.playing(viewer, "viewer plays");
        MediaPlayer player = Present.of((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER));
        GoodClipsPlay.Tries.holding();
        double rate = fx(player::getRate);
        key(viewer, javafx.scene.input.KeyCode.PERIOD, ">");
        assertEquals(VideoControls.nextRate(rate, 1), fx(player::getRate), 0.001, "> speeds up");
        key(viewer, javafx.scene.input.KeyCode.COMMA, "<", true); // < is Shift+, on a US keyboard
        assertEquals(rate, fx(player::getRate), 0.001, "< slows down");
        key(viewer, javafx.scene.input.KeyCode.END, "");
        OwnPlayers.until(viewer, "watch again shows at the end", () -> viewer.getScene().getRoot().lookup(".video-replay") != null);
        key(viewer, javafx.scene.input.KeyCode.K, "k");
        OwnPlayers.until(viewer, "K plays it again", () -> viewer.getScene().getRoot().lookup(".video-replay") == null
                && player.getStatus() == MediaPlayer.Status.PLAYING);
        assertTrue(fx(() -> viewer.getScene().getRoot().lookupAll(".icon-button").stream()
                .anyMatch(n -> "Pantalla completa (F)".equals(n.getAccessibleText()))), "full screen button");
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aTallVideoLeavesRoomForTheControls() throws Exception {
        Path clip = mp4(240, 1600); // a phone video, taller than the window
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        OwnPlayers.playing(viewer, "the video plays");
        FxWait.settled();
        // Read in the same turn as it's seen playing: a player failing after the wait above takes its bar with it.
        java.util.concurrent.atomic.AtomicReference<String> where = new java.util.concurrent.atomic.AtomicReference<>("");
        java.util.concurrent.atomic.AtomicBoolean inside = new java.util.concurrent.atomic.AtomicBoolean();
        OwnPlayers.until(viewer, "its bar is drawn", () -> {
            Node bar = viewer.getScene().getRoot().lookup(".video-controls");
            if (bar == null || !OwnPlayers.plays(viewer)) return false;
            javafx.geometry.Bounds b = bar.localToScene(bar.getBoundsInLocal());
            where.set(b.getMinY() + ".." + b.getMaxY() + " in " + viewer.getScene().getHeight());
            inside.set(b.getHeight() > 0 && b.getMaxY() <= viewer.getScene().getHeight() + 0.5);
            return true;
        });
        assertTrue(inside.get(), "the controls are inside the window: " + where.get());
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void fullScreenFillsTheScreen() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        OwnPlayers.playing(viewer, "the video plays");
        key(viewer, javafx.scene.input.KeyCode.F, "f"); // an owned window hung right here on macOS
        double screenWidth = fx(() -> javafx.stage.Screen.getScreensForRectangle(viewer.getX(), viewer.getY(), 1, 1).get(0).getBounds().getWidth());
        FxWait.until("the window fills the screen (" + screenWidth + " wide)",
                () -> viewer.isFullScreen() && viewer.getWidth() >= screenWidth - 1);
        FxWait.onFx(() -> viewer.setFullScreen(false));
        FxWait.until("back to a window", () -> !viewer.isFullScreen());
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    /** A speed carries over to the next video; forgotten, the next plays at normal speed again. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theSpeedCarriesOverUntilForgotten() throws Exception {
        Path clip = mp4();
        Stage owner = window(fx(StackPane::new));
        try {
            Stage first = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
            OwnPlayers.playing(first, "plays");
            key(first, javafx.scene.input.KeyCode.PERIOD, ">");
            FxWait.onFx(first::close);
            assertEquals(VideoControls.nextRate(1, 1), rateOfANewViewer(owner, clip), 0.001, "carried over");
            FxWait.onFx(VideoControls::forgetWhatCarriesOver);
            assertEquals(1, rateOfANewViewer(owner, clip), 0.001, "forgotten");
        } finally {
            FxWait.onFx(owner::close);
        }
    }

    /** The speed a viewer shown now plays {@code clip} at, once it plays. */
    private static double rateOfANewViewer(Stage owner, Path clip) throws InterruptedException {
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        try {
            double[] rate = new double[1];
            OwnPlayers.until(viewer, "plays", () -> { // its rate read as it's seen playing: the one after may be another's
                if (!OwnPlayers.plays(viewer)) return false;
                rate[0] = OwnPlayers.current(viewer).getRate();
                return true;
            });
            return rate[0];
        } finally {
            FxWait.onFx(viewer::close);
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void repeatingKeepsTheSpeed() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        OwnPlayers.playing(viewer, "viewer plays");
        GoodClipsPlay.Tries.holding();
        FxWait.onFx(() -> {
            viewer.getScene().getRoot().lookupAll(".icon-button").stream()
                    .filter(n -> n.getAccessibleText() != null && n.getAccessibleText().startsWith("Repetir"))
                    .findFirst().map(n -> (javafx.scene.control.Button) n).orElseThrow().fire();
        });
        key(viewer, javafx.scene.input.KeyCode.PERIOD, ">");
        key(viewer, javafx.scene.input.KeyCode.PERIOD, ">");
        key(viewer, javafx.scene.input.KeyCode.PERIOD, ">");
        double rate = fx(() -> OwnPlayers.current(viewer).getRate());
        assertTrue(rate >= 1.75, "sped up: " + rate);
        // Wait for it to start over (the clip is 2 s) and get a little into the new round, then see how fast its time
        // goes: how long the clock takes to play 0.6 s of the clip. A speed is clip time over wall time.
        double[] from = new double[1];
        long[] t0 = new long[1];
        OwnPlayers.until(viewer, "it starts over", () -> {
            MediaPlayer player = OwnPlayers.current(viewer);
            double now = player.getCurrentTime().toSeconds();
            if (player.getCurrentCount() < 1 || now < 0.2 || now > 1) return false;
            from[0] = now;
            t0[0] = System.nanoTime();
            return true;
        });
        double[] played = new double[1];
        long[] t1 = new long[1];
        OwnPlayers.until(viewer, "0.6 s of the new round played", () -> {
            played[0] = OwnPlayers.current(viewer).getCurrentTime().toSeconds() - from[0];
            t1[0] = System.nanoTime();
            return played[0] >= 0.6;
        });
        double wall = (t1[0] - t0[0]) / 1e9;
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
        assertTrue(played[0] / wall > 1.4, "after starting over it still plays at " + rate + "x, not " + played[0] / wall);
    }

    /**
     * At 2x the clip goes twice as far between two ticks of its time, so an end heard a tick after 0.84 s of a 2 s clip
     * played its half: no early end, the same player, "watch again" (the person at 2x got tries and the converted copy).
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void atTwiceTheSpeedAnEndATickPastWhatWasHeardIsNoEarlyEnd() throws Exception {
        Path clip = mp4();
        Stage owner = window(fx(StackPane::new));
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        try {
            OwnPlayers.playing(viewer, "viewer plays");
            GoodClipsPlay.Tries.holding();
            MediaPlayer player = fx(() -> OwnPlayers.current(viewer));
            FxWait.onFx(() -> { // one UI event: no tick of its time comes between
                VideoControls bar = (VideoControls) ((javafx.scene.layout.BorderPane) viewer.getScene().getRoot()).getBottom();
                player.pause();
                bar.seekTo(0.42); // heard at 0.84 s of 2
                player.setRate(2);
                GoodClipsPlay.Tries.forced(Present.of(player.getOnEndOfMedia()));
            });
            OwnPlayers.until(viewer, "watch again", () -> viewer.getScene().getRoot().lookup(".video-replay") != null
                    || OwnPlayers.current(viewer) != player);
            assertEquals(player, fx(() -> OwnPlayers.current(viewer)), "the same player, not one made again");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    private static void key(Stage stage,javafx.scene.input.KeyCode code, String text) throws InterruptedException {
        key(stage, code, text, false);
    }

    private static void key(Stage stage, javafx.scene.input.KeyCode code, String text, boolean shift) throws InterruptedException {
        FxWait.onFx(() -> {
            Node target = stage.getScene().getFocusOwner() != null ? stage.getScene().getFocusOwner() : stage.getScene().getRoot();
            javafx.event.Event.fireEvent(target, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                    "", text, code, shift, false, false, false));
        });
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void thePlayersKeysAreTheCores() throws Exception {
        Path clip = mp4();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", () -> { }, p -> { }));
        OwnPlayers.playing(viewer, "viewer plays");
        MediaPlayer player = Present.of((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER));
        GoodClipsPlay.Tries.holding();
        app.unichat.ui.MovedKeys.use(java.util.Map.of("M", "X", "Esc", "Q"));
        key(viewer, javafx.scene.input.KeyCode.M, "m");
        FxWait.settled();
        assertFalse(fx(player::isMute), "M no longer mutes");
        key(viewer, javafx.scene.input.KeyCode.X, "x");
        OwnPlayers.until(viewer, "the key the core names mutes", () -> OwnPlayers.current(viewer).isMute());
        key(viewer, javafx.scene.input.KeyCode.ESCAPE, "");
        FxWait.settled();
        assertTrue(fx(viewer::isShowing), "Esc no longer closes");
        key(viewer, javafx.scene.input.KeyCode.Q, "q");
        await(() -> fx(() -> !viewer.isShowing()), "the core's key closes it");
        FxWait.onFx(owner::close);
    }

    @Test
    void theViewerOffersTheSystemPlayerForWhatItCantPlay() throws Exception {
        Path bad = Files.writeString(dir.resolve("roto.mp4"), "esto no es un video");
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(bad), "roto", null, p -> { }));
        await(() -> viewer.getScene().getRoot().lookupAll(".primary-button").size() == 1, "offers another app");
        assertTrue(fx(() -> OwnPlayers.gaveUp(viewer)), "its failure screen is what a play wait stops at");
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    /**
     * A test's cleanup waits for a copy still being made of its clip: cancelled as the clip was let go, its ffmpeg read
     * the clip until its thread was done, and on Windows JUnit couldn't delete the folder ("clip-160x120.mp4 … being used
     * by another process", a rerun of {@code aClipIsLetGoWhileNobodyCanSeeUnichatAndPlaysAgainOnceSeen}). The copy here
     * ends only once cancelled, and it's cancelled only once the cleanup waits for it.
     */
    @Test
    void theCleanupWaitsForACopyStillBeingMade() throws Exception {
        Path clip = mp4();
        java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();
        PlayableCopy.convertingWith((video, installing) -> {
            try {
                new java.util.concurrent.CountDownLatch(1).await(); // only its cancel ends it
            } finally {
                ended.set(true);
            }
            throw new IOException("never reached");
        });
        java.util.concurrent.Future<?> copy = fx(() -> PlayableCopy.make(PlayableCopy.For.CHAT, "test", clip, d -> { }, c -> { }, "nothing", () -> { }));
        Thread cleanup = Thread.currentThread();
        Thread canceller = Thread.ofVirtual().start(() -> { // interrupted at the end, its wait ends (never met: the test failed)
            FxWait.until("the cleanup waits for the copy", () -> cleanup.getState() == Thread.State.WAITING
                    && java.util.Arrays.stream(cleanup.getStackTrace()).anyMatch(f -> f.getMethodName().equals("settled")));
            copy.cancel(true); // the clip let go, as a window closing does
        });
        try {
            OwnPlayers.letGo(dir);
            assertTrue(ended.get(), "the copy was over before the cleanup was");
        } finally {
            canceller.interrupt();
            copy.cancel(true);
        }
    }

    /**
     * While the converter installs, the viewer's label says how far it got ("video.installingConverter"), with the
     * failure's own label style: a play wait took that for the failure screen and gave up while it still converted. The
     * viewer's own screen, its copy held at 40 % (no player plays the clip: straight to the copy); let go, the copy
     * fails and the failure screen is what the same check sees.
     */
    @Test
    void aViewerStillInstallingTheConverterHasNotGivenUp() throws Exception {
        Path clip = mp4();
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        MediaPlayers.refusing(f -> "MEDIA_UNSUPPORTED");
        PlayableCopy.convertingWith((video, installing) -> {
            installing.accept(0.4);
            held.await(); // let go below, or interrupted when the viewer closes
            throw new IOException("ffmpeg can't read it either");
        });
        Stage owner = window(fx(StackPane::new));
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            String installing = app.unichat.support.I18n.t("video.installingConverter", 40);
            await(() -> viewer.getScene().getRoot().lookupAll(".video-message").stream()
                    .anyMatch(n -> n instanceof javafx.scene.control.Label l && installing.equals(l.getText())), "the viewer says it installs the converter");
            assertFalse(fx(() -> OwnPlayers.gaveUp(viewer)), "still converting");
            held.countDown();
            await(() -> OwnPlayers.gaveUp(viewer), "the copy failed: now it gave up");
        } finally {
            held.countDown();
            MediaPlayers.refusing(f -> null);
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aWebmStickerPlaysConverted() throws Exception {
        Path ffmpeg = TestClips.ffmpeg();
        Path webm = dir.resolve("sticker.webm");
        Process make = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi",
                "-i", "testsrc=s=128x128:d=1:r=10,format=yuva420p", "-c:v", "libvpx-vp9", "-pix_fmt", "yuva420p", webm.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(make.waitFor() == 0, "can't make a WebM");
        GoodClipsPlay.Tries.expect("MEDIA_UNSUPPORTED"); // the WebM's, by the platform: the copy is what must play

        app.unichat.model.Message m = new app.unichat.model.Message("$1", "!c", "@a:s", "A", false, java.time.Instant.EPOCH);
        app.unichat.matrix.TestMessages.apply(m, "m.sticker", "{\"body\":\"s\",\"url\":\"mxc://s/1\",\"info\":{\"mimetype\":\"video/webm\",\"w\":128,\"h\":128}}");
        assertTrue(m.playsInline());
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(webm);
        StackPane root = fx(StackPane::new);
        Stage stage = window(root);
        Node node = fx(() -> {
            MessageMedia media = new MessageMedia(source, app.unichat.ui.NoTimeline.of(), s -> { }, s -> { }, stage::getScene, new AudioPlayback(source, s -> { }));
            Node n = media.inlineVideoNode(m);
            root.getChildren().add(n);
            return n;
        });
        await(() -> node.lookup(".image-view") instanceof javafx.scene.image.ImageView v && v.getImage() != null, "the converted sticker shows");
        FxWait.onFx(stage::close);
    }

    /** A real GIF: bridges deliver one for a sticker they still label video/webm. */
    private Path gif() throws IOException {
        Path f = dir.resolve("disfrazado.gif");
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        assertTrue(javax.imageio.ImageIO.write(img, "gif", f.toFile()));
        return f;
    }

    private static app.unichat.model.Message webmSticker() throws JsonProcessingException {
        app.unichat.model.Message m = new app.unichat.model.Message("$1", "!c", "@a:s", "A", false, java.time.Instant.EPOCH);
        app.unichat.matrix.TestMessages.apply(m, "m.sticker", "{\"body\":\"s\",\"url\":\"mxc://s/1\",\"info\":{\"mimetype\":\"video/webm\",\"w\":64,\"h\":64}}");
        return m;
    }

    /** A chat's video sticker only span, whatever had arrived: it fills like any other sticker, and a broken one is a file. */
    @Test
    void aVideoStickerInTheChatSaysHowMuchOfItIsHere() throws Exception {
        CompletableFuture<Path> coming = new CompletableFuture<>();
        MediaSource source = new MediaSource() {
            @Override public CompletableFuture<Path> media(@Nullable String url, int w, int h) { return coming; }
            @Override public CompletableFuture<Path> media(@Nullable String url, int w, int h, java.util.function.DoubleConsumer p) {
                p.accept(0.5);
                return coming;
            }
        };
        StackPane root = fx(StackPane::new);
        Stage stage = window(root);
        app.unichat.model.Message m = webmSticker();
        FxWait.onFx(() -> root.getChildren().add(new MessageMedia(source, app.unichat.ui.NoTimeline.of(), s -> { }, s -> { }, stage::getScene,
                new AudioPlayback(source, s -> { })).inlineVideoNode(m)));
        await(() -> root.lookup(".media-loading") instanceof ProgressRing r && String.valueOf(r.getAccessibleText()).contains("40"),
                "half the download is 40 % of the way: the frames are still to be read");
        coming.completeExceptionally(new IOException("gone"));
        await(() -> root.lookup(".file-chip") != null && root.lookup(".media-loading") == null && root.lookup(".media-retry") == null,
                "what can't be shown is a file, as before");
        FxWait.onFx(stage::close);
    }

    @Test
    void aStickerLabelledWebmThatIsReallyAGifShowsWithoutAnyConverter() throws Exception {
        Path file = gif();
        System.setProperty("unichat.ffmpeg", dir.resolve("no-existe").toString());
        try {
            MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(file);
            StackPane root = fx(StackPane::new);
            Stage stage = window(root);
            app.unichat.model.Message m = webmSticker();
            Node node = fx(() -> {
                MessageMedia media = new MessageMedia(source, app.unichat.ui.NoTimeline.of(), s -> { }, s -> { }, stage::getScene, new AudioPlayback(source, s -> { }));
                Node n = media.inlineVideoNode(m);
                root.getChildren().add(n);
                return n;
            });
            await(() -> node.lookup(".image-view") instanceof javafx.scene.image.ImageView v && v.getImage() != null, "the GIF shows");
            FxWait.onFx(stage::close);
        } finally {
            System.clearProperty("unichat.ffmpeg");
        }
    }

    @Test
    void theViewerShowsAPictureEvenIfItWasCalledAVideo() throws Exception {
        Path file = gif();
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(file), "s", null, p -> { }));
        await(() -> viewer.getScene().getRoot().lookup(".image-view") instanceof javafx.scene.image.ImageView v && v.getImage() != null, "shows it");
        assertTrue(fx(() -> viewer.getScene().getRoot().lookupAll(".primary-button").isEmpty()), "no format complaint");
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    /**
     * The viewer converts a clip JavaFX can't read (its MEDIA_UNSUPPORTED is the test's) and plays the copy. On CI's
     * Windows the platform failed every player of the copy now and then: the failure screen came and the wait for it to
     * play ran to JUnit's limit. That run ends then and goes again, as every test whose good clips must play.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aVideoJavaFxCantReadIsConvertedAndPlays() throws Exception {
        Path ffmpeg = TestClips.ffmpeg();
        Path webm = dir.resolve("video.webm");
        Process make = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=160x120:d=1:r=10",
                "-c:v", "libvpx-vp9", webm.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(make.waitFor() == 0, "can't make a WebM");
        GoodClipsPlay.Tries.expect("MEDIA_UNSUPPORTED"); // the WebM's, by the platform: the copy is what must play
        StackPane root = fx(StackPane::new);
        Stage owner = window(root);
        java.util.List<Path> elsewhere = new java.util.concurrent.CopyOnWriteArrayList<>();
        Stage viewer = fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(webm), "video", null, elsewhere::add));
        OwnPlayers.playing(viewer, "plays converted");
        // The person's own file goes to the system's player, never the viewer's converted stand-in for it.
        // Found and pressed in the turn it's seen: a player made again takes its bar down, and the one held would be gone.
        String open = app.unichat.support.I18n.t("video.openElsewhere");
        OwnPlayers.until(viewer, "\"" + open + "\" pressed", () -> viewer.getScene().getRoot().lookupAll(".button").stream()
                .filter(n -> n instanceof javafx.scene.control.Button && app.unichat.ui.PersonWindow.shown(n) && app.unichat.ui.PersonWindow.says(n, open))
                .findFirst().map(n -> {
                    ((javafx.scene.control.Button) n).fire();
                    return true;
                }).orElse(false));
        FxWait.until("handed to the system's player", () -> elsewhere.size() == 1);
        assertEquals(webm, elsewhere.getFirst(), "its own file, not the converted copy");
        FxWait.onFx(() -> {
            viewer.close();
            owner.close();
        });
    }

    private static boolean playing(InlineVideo v) {
        MediaPlayer p = v.player();
        return p != null && p.getStatus() == MediaPlayer.Status.PLAYING;
    }
}
