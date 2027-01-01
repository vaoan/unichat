package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.TestPictures;
import app.unichat.codec.Ffmpeg;
import app.unichat.codec.WebmStickers;
import app.unichat.model.Message;
import app.unichat.service.MediaSource;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GIFs and video stickers drawn frame by frame, looping, never by JavaFX's player, which on the person's Windows PC ended
 * or failed about half the time on the same MP4 GIF; the players clips still use, tried twice and let go without racing.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MovingPictureUiTest {
    @TempDir Path dir;
    private final List<String> logged = new CopyOnWriteArrayList<>();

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

    /** Every player the test made let go before its folder is deleted: one still open holds its file on Windows. */
    @AfterEach
    void letGo() throws Exception {
        MediaLog.sendTo(System.err::println);
        MediaPlayers.beforeDisposing(p -> { });
        PlayableCopy.convertingWith(PlayableCopy.FFMPEG);
        OwnPlayers.letGo(dir);
    }

    /** A JCodec MP4 of {@code frames} at 25 a second: what WhatsApp's and Telegram's GIFs are (H.264). */
    private Path mp4(String name, int frames) throws IOException {
        return TestClips.mp4(dir.resolve(name), 160, 120, frames);
    }

    /** A GIF as WhatsApp and Telegram send it: a silent H.264 MP4, made by ffmpeg (skipped without one). */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own ffmpeg with its own fixed arguments; nothing from outside")
    private Path gifMp4() throws IOException, InterruptedException {
        Path ffmpeg = Present.orSkip(Ffmpeg.find(), "no ffmpeg");
        Path mp4 = dir.resolve("gif.mp4");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=160x120:d=1:r=10",
                "-pix_fmt", "yuv420p", "-an", mp4.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make an MP4");
        return mp4;
    }

    private static Message whatsappGif() throws com.fasterxml.jackson.core.JsonProcessingException {
        Message m = new Message("$g", "!c", "@a:s", "A", false, Instant.EPOCH);
        app.unichat.matrix.TestMessages.apply(m, "m.video", "{\"body\":\"gif.mp4\",\"url\":\"mxc://media-whatsapp.localhost/g\","
                + "\"info\":{\"mimetype\":\"video/mp4\",\"fi.mau.gif\":true,\"w\":160,\"h\":120}}");
        return m;
    }

    private Stage window(StackPane root) throws InterruptedException {
        return FxWait.fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(root, 320, 240));
            s.show();
            return s;
        });
    }

    /** Whether {@code v}'s player, another than {@code not}, plays. */
    private static boolean playing(InlineVideo v, @org.jspecify.annotations.Nullable MediaPlayer not) {
        MediaPlayer p = v.player();
        return p != null && p != not && p.getStatus() == MediaPlayer.Status.PLAYING;
    }

    private static boolean has(Node n, Class<?> type) {
        if (type.isInstance(n)) return true;
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) if (has(c, type)) return true;
        return false;
    }

    private static MessageMedia media(MediaSource source, Stage stage) throws IOException {
        return new MessageMedia(source, app.unichat.ui.NoTimeline.of(), s -> { }, s -> { }, stage::getScene,
                new AudioPlayback(source, s -> { }));
    }

    @Test
    void aGifThatCameAsAnMp4LoopsInTheChatDrawnFrameByFrameWithNoPlayer() throws Exception {
        Path clip = gifMp4();
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        Message m = whatsappGif();
        Node node = FxWait.fx(() -> {
            Node n = media(source, stage).inlineVideoNode(m);
            root.getChildren().add(n);
            return n;
        });
        try {
            FxWait.until("drawn, played by a player or a file", () -> has(node, MediaView.class) || node.lookup(".file-chip") != null
                    || (node.lookup(".image-view") instanceof ImageView v && AnimatedImage.moving(v)));
            assertNull(FxWait.fx(() -> node.lookup(".file-chip")), "drawn, not a file");
            assertFalse(FxWait.fx(() -> has(node, MediaView.class) || has(node, InlineVideo.class)), "no native player for a GIF");
            assertEquals(0, MediaPlayers.holding(dir), "no player made");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    @Test
    void aGifOpensInTheViewerLoopingWithNoVideoControls() throws Exception {
        Path clip = gifMp4();
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        Message m = whatsappGif();
        FxWait.onFx(() -> MediaOpening.video(owner, source, m, "el gif", null, s -> { }));
        Stage viewer = FxWait.fx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage s && "el gif".equals(s.getTitle()))
                .map(Stage.class::cast).findFirst().orElseThrow());
        try {
            FxWait.until("drawn, played by a player or failed", () -> viewer.getProperties().get(VideoViewer.PLAYER) != null
                    || viewer.getScene().getRoot().lookup(".video-message") != null
                    || (viewer.getScene().getRoot().lookup(".image-view") instanceof ImageView v && AnimatedImage.moving(v)));
            assertNull(FxWait.fx(() -> viewer.getScene().getRoot().lookup(".video-message")), "drawn, not failed: " + logged);
            assertNull(FxWait.fx(() -> viewer.getProperties().get(VideoViewer.PLAYER)), "no native player");
            Node bottom = FxWait.fx(() -> ((BorderPane) viewer.getScene().getRoot()).getBottom());
            assertTrue(bottom != null && FxWait.fx(() -> bottom.lookup(".video-position") == null), "no video controls");
            assertTrue(FxWait.fx(() -> bottom.lookupAll(".button").stream()
                    .anyMatch(b -> app.unichat.support.I18n.t("video.save").equals(b.getAccessibleText()))), "but it can be saved");
            assertEquals(0, MediaPlayers.holding(dir), "no player made");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** At the chat's cap a 512x512 GIF of 40 frames became 389 px, soft in the viewer: there it keeps its own size. */
    @Test
    void theViewerKeepsAGifsOwnSize() throws Exception {
        Path gif = TestPictures.gif(dir.resolve("grande.gif"), 512, 512, 40);
        AnimatedImage.Frames chat = AnimatedImage.decode(gif, 1600, 1600);
        assertTrue(chat.images().getFirst().getWidth() < 512, "the chat's cap makes it smaller: " + chat.images().getFirst().getWidth());
        long cached = AnimatedImage.decodedBytes();
        AnimatedImage.Frames viewer = AnimatedImage.decodeForViewer(gif);
        assertEquals(cached, AnimatedImage.decodedBytes(), "a viewer's frames don't push the chat's out of the decoded cache");
        assertEquals(512, viewer.images().getFirst().getWidth());
        assertEquals(40, viewer.images().size(), "every frame too");
        assertTrue(viewer.bytes() <= AnimatedImage.VIEWER_BYTES);
    }

    /** One that would never fit is still bounded: smaller first, then fewer frames, within the viewer's memory. */
    @Test
    void theViewersMemoryIsStillBounded() throws Exception {
        Path gif = TestPictures.gif(dir.resolve("enorme.gif"), 1200, 1200, 30);
        AnimatedImage.Frames viewer = AnimatedImage.decodeForViewer(gif);
        assertTrue(viewer.bytes() <= AnimatedImage.VIEWER_BYTES, "within the viewer's memory: " + viewer.bytes());
    }

    /**
     * A GIF message's file is drawn whatever its bytes: a PNG of 20000x20000 (a few bytes saying so) reached JavaFX,
     * which holds all of it before scaling (the security review). Its header is read first; it's made smaller elsewhere.
     */
    @Test
    void aGifWhoseBytesAreAHugePictureIsMadeSmallerElsewhereFirst() throws Exception {
        byte[] header = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R',
                0, 0, 0x4E, 0x20, 0, 0, 0x4E, 0x20, 8, 6, 0, 0, 0, 0, 0, 0, 0};
        Path bomb = Files.write(dir.resolve("bomba.mp4"), header);
        assertTrue(AnimatedImage.tooBigToDecode(bomb), "20000x20000 by its header");
        boolean auto = Ffmpeg.autoInstall();
        System.setProperty("unichat.ffmpeg", dir.resolve("no-existe").toString()); // nothing downloaded for it
        Ffmpeg.setAutoInstall(false);
        int before = AnimatedImage.SHRUNK.get();
        try {
            assertThrows(IOException.class, () -> AnimatedImage.decode(bomb, 320, 240), "nothing here reads it whole");
            assertEquals(before + 1, AnimatedImage.SHRUNK.get(), "made smaller in another process first");
        } finally {
            Ffmpeg.setAutoInstall(auto);
            System.clearProperty("unichat.ffmpeg");
        }
    }

    /** A file no player reads: then a copy ffmpeg makes (which fails here), then the file, each failure logged. */
    @Test
    void aClipNoPlayerReadsIsCopiedThenItsFileAndEachFailureIsLogged() throws Exception {
        Path bad = Files.writeString(dir.resolve("roto.mp4"), "esto no es un video");
        PlayableCopy.convertingWith((video, installing) -> {
            throw new IOException("ffmpeg can't read it either");
        });
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(bad);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        Node fallback = FxWait.fx(StackPane::new);
        InlineVideo video = FxWait.fx(() -> {
            InlineVideo v = new InlineVideo(source, "mxc://s/1", 160, 120, () -> fallback);
            root.getChildren().add(v);
            return v;
        });
        try {
            FxWait.until("fallback shown", () -> video.getChildren().contains(fallback));
            // How many players it got depends on what JavaFX called it (PlayerTries.hopeless): PlayerTriesUiTest counts them.
            assertTrue(logged.size() >= 2 && logged.getFirst().contains("inline video"), logged.toString());
            assertTrue(logged.get(logged.size() - 2).endsWith("converting it"), logged.toString());
            assertTrue(logged.getLast().contains("not converted (IOException)") && logged.getLast().endsWith("file chip"), logged.toString());
            for (String line : logged) {
                assertTrue(line.contains(".mp4") && line.contains(" ms"), line);
                assertFalse(line.contains(dir.toString()) || line.contains("roto"), "never the file's path or name: " + line);
            }
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /**
     * A loop that came before half the clip was seen to play (Windows: "end" every 30 ms, the picture still): a fresh
     * player ({@code PlayerTriesUiTest}: how many, then what).
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipThatEndsEarlyGetsANewPlayer() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        Node fallback = FxWait.fx(StackPane::new);
        InlineVideo video = FxWait.fx(() -> {
            InlineVideo v = new InlineVideo(source, "mxc://s/1", 160, 120, () -> fallback);
            root.getChildren().add(v);
            return v;
        });
        try {
            FxWait.until("plays", () -> playing(video, null));
            MediaPlayer first = Present.of(FxWait.fx(video::player));
            FxWait.onFx(() -> GoodClipsPlay.Tries.forced(Present.of(first.getOnRepeat())));
            FxWait.until("a new player plays", () -> playing(video, first));
            assertEquals(1, logged.size(), logged.toString());
            assertTrue(logged.getFirst().contains("ended early") && logged.getFirst().endsWith("trying a new player in " + Math.round(PlayerTries.FIRST_WAIT.toMillis()) + " ms"), logged.toString());
            assertFalse(FxWait.fx(() -> video.getChildren().contains(fallback)));
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theViewersPlayerThatEndsEarlyIsMadeAgain() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> viewer.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p
                    && p.getStatus() == MediaPlayer.Status.PLAYING);
            MediaPlayer first = Present.of(FxWait.fx(() -> (MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER)));
            VideoControls firstBar = FxWait.fx(() -> (VideoControls) ((BorderPane) viewer.getScene().getRoot()).getBottom());
            FxWait.onFx(() -> GoodClipsPlay.Tries.forced(Present.of(first.getOnEndOfMedia())));
            FxWait.until("a new player plays", () -> viewer.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p
                    && p != first && p.getStatus() == MediaPlayer.Status.PLAYING);
            assertNotSame(first, FxWait.fx(() -> viewer.getProperties().get(VideoViewer.PLAYER)));
            assertTrue(logged.getFirst().contains("video viewer") && logged.getFirst().contains("ended early"), logged.toString());
            assertTrue(FxWait.fx(() -> viewer.getScene().getRoot().lookup(".video-replay") == null), "no \"watch again\" for an early end");
            assertFalse(FxWait.fx(firstBar::listening), "the first player's bar no longer follows the window");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /**
     * While a player that ended early is let go and the next is made a moment later ({@link PlayerTries#FIRST_WAIT}), its
     * bar and picture were still up, their buttons pressable on a player going away: the viewer shows "preparing"
     * instead, at once.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aPlayerBeingLetGoLeavesNothingOfItToPress() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> OwnPlayers.plays(viewer));
            MediaPlayer first = FxWait.fx(() -> OwnPlayers.current(viewer));
            List<String> left = FxWait.fx(() -> {
                BorderPane frame = (BorderPane) viewer.getScene().getRoot();
                Node bar = frame.getBottom();
                GoodClipsPlay.Tries.forced(Present.of(first.getOnEndOfMedia())); // ended far too early: let go, another to come
                List<String> still = new java.util.ArrayList<>();
                if (bar != null && frame.getBottom() == bar) still.add("its bar");
                if (has(frame, MediaView.class)) still.add("its picture");
                return still;
            });
            assertEquals(List.of(), left, "nothing of the player being let go is left to press");
            FxWait.until("a new player plays", () -> OwnPlayers.plays(viewer) && OwnPlayers.current(viewer) != first);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** "Repeat" chosen, then the player made again (it looped far too early): the new one repeats too, and says so. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aPlayerMadeAgainKeepsTheRepeatChosen() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> OwnPlayers.plays(viewer));
            MediaPlayer first = FxWait.fx(() -> OwnPlayers.current(viewer));
            FxWait.onFx(() -> repeatButton(viewer, "video.repeat").fire());
            assertEquals(MediaPlayer.INDEFINITE, (int) FxWait.fx(first::getCycleCount), "repeats");
            FxWait.onFx(() -> GoodClipsPlay.Tries.forced(Present.of(first.getOnRepeat()))); // looped far too early: made again
            FxWait.until("a new player plays", () -> OwnPlayers.plays(viewer) && OwnPlayers.current(viewer) != first);
            MediaPlayer now = FxWait.fx(() -> OwnPlayers.current(viewer));
            assertEquals(MediaPlayer.INDEFINITE, (int) FxWait.fx(now::getCycleCount), "the new one repeats too");
            assertNotNull(FxWait.fx(() -> repeatButton(viewer, "video.repeatOff")), "and its button says so");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    private static javafx.scene.control.Button repeatButton(Stage viewer, String key) {
        return (javafx.scene.control.Button) viewer.getScene().getRoot().lookupAll(".button").stream()
                .filter(n -> app.unichat.support.I18n.t(key).equals(n.getAccessibleText())).findFirst().orElseThrow();
    }

    /**
     * Disposed off the FX thread while JavaFX's timer still updated its time there, a player threw "this.gstMedia is
     * null" on the FX thread (the person's Windows log): it's stopped, and heard stopped, before it's disposed.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void aPlayerIsStoppedBeforeItsDisposedAndOnlyLetGoFromTheFxThread() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        InlineVideo video = FxWait.fx(() -> {
            InlineVideo v = new InlineVideo(source, "mxc://s/1", 160, 120, StackPane::new);
            root.getChildren().add(v);
            return v;
        });
        List<MediaPlayer.Status> atDispose = new CopyOnWriteArrayList<>();
        try {
            FxWait.until("plays", () -> playing(video, null));
            MediaPlayer p = Present.of(FxWait.fx(video::player));
            GoodClipsPlay.Tries.holding();
            assertThrows(IllegalStateException.class, () -> MediaPlayers.letGo(p), "never from another thread");
            MediaPlayers.beforeDisposing(d -> atDispose.add(d.getStatus()));
            FxWait.onFx(() -> root.getChildren().remove(video));
            FxWait.until("disposed", () -> p.getStatus() == MediaPlayer.Status.DISPOSED);
            assertEquals(List.of(MediaPlayer.Status.STOPPED), atDispose);
            assertFalse(MediaPlayers.unheard(p), "heard stopped, not disposed at the limit");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /**
     * A player let go before it was ready (scrolled past while loading, a voice note changed) was disposed at once, then
     * started at READY by its autoplay, or by its opener's "play when ready" (AudioPlayback's, the second review). It's
     * let go at READY: on Linux a player stopped before it played never says STOPPED, and this test, waiting for it with
     * no limit, hung CI's ui-headless for 45 minutes (every later test then waited for its player to go).
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoBeforeItsReadyNeverStarts() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        List<MediaPlayer.Status> atDispose = new CopyOnWriteArrayList<>();
        List<MediaPlayer.Status> heard = new CopyOnWriteArrayList<>();
        MediaPlayers.beforeDisposing(d -> atDispose.add(d.getStatus()));
        MediaPlayer p = FxWait.fx(() -> {
            MediaPlayer made = Present.of(MediaPlayers.open(clip, why -> { }));
            made.statusProperty().addListener((o, a, st) -> heard.add(st)); // lesson-ok: player-status-heard-off-fx, it only records
            made.setAutoPlay(true);
            made.setOnReady(made::play);
            MediaPlayers.letGo(made);
            return made;
        });
        FxWait.until("disposed", () -> p.getStatus() == MediaPlayer.Status.DISPOSED);
        FxWait.settled();
        assertEquals(List.of(MediaPlayer.Status.READY), atDispose, "let go once ready, never having played");
        assertFalse(heard.contains(MediaPlayer.Status.PLAYING), "never playing: " + heard);
        assertFalse(MediaPlayers.unheard(p), "let go at READY, not at the limit (Linux never says STOPPED then)");
    }

    /**
     * A player let go ready and never played (a clip opened, then scrolled past or closed before it started) waited out
     * the whole 5 s limit on Linux, whose player says nothing when one that never played is stopped (macOS says STOPPED;
     * on CI's Linux this failed at the limit before the fix). Stopped, its time updates are off and nothing plays it
     * again: it's handed to be disposed there and then, before letGo returns.
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoReadyIsDisposedAtOnce() throws Exception {
        MediaPlayer p = ready();
        assertTrue(handedAtOnce(() -> MediaPlayers.letGo(p), new CopyOnWriteArrayList<>()), "handed to be disposed at once");
        staysDisposed(p);
    }

    /**
     * Disposed, it says so for good: a stop sent with it was answered (JavaFX's STOPPED, on the FX thread) after
     * dispose's DISPOSED and overwrote it, a player gone saying it was only stopped (the Mac, one run in five).
     */
    private static void staysDisposed(MediaPlayer p) throws InterruptedException, java.util.concurrent.ExecutionException {
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its dispose has run)
        List<String> after = new CopyOnWriteArrayList<>();
        FxWait.onFx(() -> p.statusProperty().addListener((o, a, st) -> after.add(String.valueOf(st)))); // lesson-ok: player-status-heard-off-fx, it only records
        FxWait.settled();
        assertEquals(MediaPlayer.Status.DISPOSED, FxWait.fx(p::getStatus), "said after it was disposed: " + after);
        assertFalse(MediaPlayers.unheard(p), "disposed at once, not at the limit");
    }

    /**
     * One whose error was said before it got ready (Windows: "UNKNOWN ERROR_MEDIA_INVALID") is disposed at once, not
     * after the 5 s limit: the next try, the conversion or the failure screen came that much later. Its error is said
     * through the handler {@link MediaPlayers#open} gave it, as JavaFX would.
     */
    @Test
    void aPlayerThatFailedBeforeItWasReadyIsDisposedAtOnce() throws Exception {
        Path clip = mp4("clip.mp4", 25);
        List<String> why = new CopyOnWriteArrayList<>();
        MediaPlayer p = FxWait.fx(() -> {
            MediaPlayer made = Present.of(MediaPlayers.open(clip, why::add));
            Present.of(made.getOnError()).run(); // its error, said before it's ready
            return made;
        });
        assertEquals(1, why.size(), "its failure said: " + why);
        assertTrue(handedAtOnce(() -> MediaPlayers.letGo(p), new CopyOnWriteArrayList<>()), "handed to be disposed at once, not at the 5 s limit");
        staysDisposed(p);
    }

    /** The same for one paused (a voice note paused, then another played): its play was heard, none is on its way. */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoPausedIsDisposedAtOnce() throws Exception {
        MediaPlayer p = paused();
        assertTrue(handedAtOnce(() -> MediaPlayers.letGo(p), new CopyOnWriteArrayList<>()), "handed to be disposed at once");
        staysDisposed(p);
    }

    /**
     * Let go paused right as it's asked to play (a voice note played, then scrolled away at once), its PLAYING may still
     * be on its way: disposed then, that PLAYING would start JavaFX's timer on a player gone ("this.gstMedia is null").
     * It isn't disposed at once, and if it's heard playing, it's heard stopped before it's disposed.
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoWithAPlayOnItsWayIsNotDisposedAtOnce() throws Exception {
        MediaPlayer p = paused();
        List<String> seen = new CopyOnWriteArrayList<>();
        FxWait.onFx(() -> p.statusProperty().addListener((o, a, st) -> seen.add(String.valueOf(st)))); // lesson-ok: player-status-heard-off-fx, it only records
        assertFalse(handedAtOnce(() -> {
            MediaPlayers.play(p);
            MediaPlayers.letGo(p);
        }, seen), "not disposed while its PLAYING may still come");
        FxWait.until("disposed", () -> p.getStatus() == MediaPlayer.Status.DISPOSED);
        int played = seen.lastIndexOf("PLAYING");
        int disposing = seen.indexOf("disposing");
        assertTrue(played < 0 || (played < disposing && seen.subList(played, disposing).contains("STOPPED")),
                "heard playing, it's heard stopped before it's disposed: " + seen);
    }

    /** The same for one ready as it's asked to play (a voice note plays at READY, AudioPlayback's, the viewer's clip). */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoReadyAsItsAskedToPlayIsNotDisposedAtOnce() throws Exception {
        MediaPlayer p = ready();
        assertFalse(handedAtOnce(() -> {
            MediaPlayers.play(p);
            MediaPlayers.letGo(p);
        }, new CopyOnWriteArrayList<>()), "not disposed while its PLAYING may still come");
        FxWait.until("disposed", () -> p.getStatus() == MediaPlayer.Status.DISPOSED);
    }

    /** A player of a 10 s clip of this test's, ready and never played (a test using it is {@link GoodClipsPlay}). */
    private MediaPlayer ready() throws IOException, InterruptedException {
        Path clip = mp4("clip.mp4", 250);
        MediaPlayer p = FxWait.fx(() -> Present.of(MediaPlayers.open(clip, why -> { })));
        FxWait.until("ready", () -> p.getStatus() == MediaPlayer.Status.READY);
        return p;
    }

    /** That player, played (heard playing) and paused. */
    private MediaPlayer paused() throws IOException, InterruptedException {
        MediaPlayer p = ready();
        FxWait.onFx(() -> MediaPlayers.play(p));
        FxWait.until("plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
        TestClips.pause(p);
        return p;
    }

    /**
     * Whether {@code letGo}, run on the FX thread, handed its player to be disposed before it returned: what it handed
     * over is on the let-go thread's queue ahead of the mark put there in the same go, and anything later behind it.
     * Each player about to be disposed adds "disposing" to {@code seen}.
     */
    private static boolean handedAtOnce(Runnable letGo, List<String> seen) throws InterruptedException, java.util.concurrent.ExecutionException {
        MediaPlayers.beforeDisposing(d -> seen.add("disposing"));
        return FxWait.fx(() -> {
            letGo.run();
            return MediaPlayers.LET_GO.submit(() -> seen.contains("disposing"));
        }).get(); // lesson-ok: test-future-join (the mark, behind whatever letGo handed over)
    }

    /** A bar replaced (its player made again) or closed stops following the window and its screen. */
    @Test
    void aBarLetGoLeavesTheWindowAndItsScreen() throws Exception {
        Path clip = mp4("clip.mp4", 25);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        MediaPlayer p = FxWait.fx(() -> Present.of(MediaPlayers.open(clip, why -> { })));
        StackPane screen = FxWait.fx(StackPane::new);
        try {
            VideoControls bar = FxWait.fx(() -> new VideoControls(p, stage, new MediaView(p), screen, null, () -> { }));
            assertNotNull(FxWait.fx(screen::getOnMouseMoved));
            FxWait.onFx(bar::dispose);
            assertNull(FxWait.fx(screen::getOnMouseMoved), "the screen's mouse no longer wakes it");
            assertFalse(FxWait.fx(bar::listening), "nor does the window's full screen");
        } finally {
            FxWait.onFx(() -> {
                MediaPlayers.letGo(p);
                stage.close();
            });
        }
    }

    /**
     * A viewer closed while its file was being looked at (is it a GIF?: the info panel's test closed it then) made its
     * player after: never let go, it held its file and kept the count of players up for good.
     */
    @Test
    void aViewerClosedBeforeItsPlayerMakesNone() throws Exception {
        Path clip = mp4("clip.mp4", 25);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        CompletableFuture<Path> file = new CompletableFuture<>();
        var held = new java.util.concurrent.CountDownLatch(1);
        WebmStickers.WORKER.execute(() -> { // its file is read there: held until the viewer is closed
            try {
                held.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, file, "clip", null, p -> { }));
            FxWait.onFx(() -> file.complete(clip));
            FxWait.settled(); // it's looking at the file now (behind the held worker)
            FxWait.onFx(viewer::close);
        } finally {
            held.countDown();
        }
        var _ = WebmStickers.WORKER.submit(() -> { }).get(); // lesson-ok: test-future-join (what it read, done)
        FxWait.settled(); // and what that handed the FX thread
        assertEquals(0, MediaPlayers.holding(dir), "no player made for a closed viewer");
        FxWait.onFx(owner::close);
    }

    /** A seek before it's ready (no length yet) or "watch again" after one to the end leaves early ends still caught. */
    @Test
    void whereItWasSeekedToIsForgottenWhenItStartsOver() {
        MediaPlayers.Reached r = new MediaPlayers.Reached();
        r.seekedTo(javafx.util.Duration.UNKNOWN);
        assertEquals(0, r.most(), "not ready: nothing known");
        r.seekedTo(javafx.util.Duration.seconds(5));
        assertEquals(5000, r.most());
        r.restarted();
        assertEquals(0, r.most(), "watch again: a new time round");
    }

    /** The End key, then the end: no early end, the same player, "watch again" (JavaFX's time isn't told of a seek). */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true) // until it holds the player playing
    void aSeekToTheEndIsNoEarlyEnd() throws Exception {
        Path clip = mp4("clip.mp4", 250);
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> viewer.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p
                    && p.getStatus() == MediaPlayer.Status.PLAYING);
            MediaPlayer first = Present.of(FxWait.fx(() -> (MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER)));
            GoodClipsPlay.Tries.holding();
            logged.clear(); // what the app got past before
            VideoControls bar = FxWait.fx(() -> (VideoControls) ((BorderPane) viewer.getScene().getRoot()).getBottom());
            FxWait.onFx(() -> {
                bar.seekTo(1);
                GoodClipsPlay.Tries.forced(Present.of(first.getOnEndOfMedia()));
            });
            FxWait.until("watch again", () -> viewer.getScene().getRoot().lookup(".video-replay") != null);
            assertEquals(first, FxWait.fx(() -> viewer.getProperties().get(VideoViewer.PLAYER)));
            assertEquals(List.of(), logged);
            FxWait.onFx(() -> {
                bar.replay(); // watch again: an end now, before half, is early again
                GoodClipsPlay.Tries.forced(Present.of(first.getOnEndOfMedia()));
            });
            FxWait.until("made again", () -> viewer.getProperties().get(VideoViewer.PLAYER) != first);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** Without ffmpeg (none found, none to download) an MP4 GIF still plays, with the player it had, never a file. */
    @Test
    void withoutFfmpegAGifStillPlays() throws Exception {
        gifPlaysWith(dir.resolve("no-existe"), false);
    }

    /**
     * An ffmpeg that fails (one downloaded broken, offline with the setting on: a plain IOException, not "no
     * converter") leaves an MP4 GIF its player too (the second review).
     */
    @Test
    void whenFfmpegFailsAGifStillPlays() throws Exception {
        boolean win = app.unichat.support.Os.windows();
        Path broken = Files.writeString(dir.resolve(win ? "ffmpeg.cmd" : "ffmpeg"), win ? "@exit /b 1\r\n" : "#!/bin/sh\nexit 1\n");
        assertTrue(broken.toFile().setExecutable(true));
        gifPlaysWith(broken, true);
    }

    /** A video sticker (WebM) whose frames fail isn't given players JavaFX can't play: a failure, not "unsupported". */
    @Test
    void aWebmWhoseFramesFailIsNoPlayersJob() throws Exception {
        boolean win = app.unichat.support.Os.windows();
        Path broken = Files.writeString(dir.resolve(win ? "ffmpeg.cmd" : "ffmpeg"), win ? "@exit /b 1\r\n" : "#!/bin/sh\nexit 1\n");
        assertTrue(broken.toFile().setExecutable(true));
        Path webm = Files.write(dir.resolve("sticker.webm"), new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0});
        StackPane root = FxWait.fx(StackPane::new);
        Stage owner = window(root);
        System.setProperty("unichat.ffmpeg", broken.toString());
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(webm), "sticker", null, p -> { }, true));
        try {
            FxWait.until("a failure", () -> viewer.getScene().getRoot().lookup(".video-message") != null
                    && logged.stream().anyMatch(l -> l.startsWith("Media not shown (video viewer)")));
            assertEquals(1, logged.size(), "no player tried: " + logged);
            assertTrue(logged.getFirst().endsWith("; failure screen"), logged.getFirst());
            assertNull(FxWait.fx(() -> viewer.getProperties().get(VideoViewer.PLAYER)));
        } finally {
            System.clearProperty("unichat.ffmpeg");
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    private void gifPlaysWith(Path ffmpeg, boolean autoInstall) throws IOException, InterruptedException {
        Path clip = mp4("gif.mp4", 25);
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = window(root);
        boolean auto = Ffmpeg.autoInstall();
        System.setProperty("unichat.ffmpeg", ffmpeg.toString());
        Ffmpeg.setAutoInstall(autoInstall);
        Message m = whatsappGif();
        Stage[] viewer = {null};
        try {
            Node node = FxWait.fx(() -> {
                Node n = media(source, stage).inlineVideoNode(m);
                root.getChildren().add(n);
                return n;
            });
            FxWait.until("a player or a file", () -> has(node, InlineVideo.class) || node.lookup(".file-chip") != null);
            assertTrue(FxWait.fx(() -> has(node, InlineVideo.class)), "played, not a file: " + logged);
            FxWait.onFx(() -> MediaOpening.video(stage, source, m, "sin ffmpeg", null, s -> { }));
            viewer[0] = FxWait.fx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage s && "sin ffmpeg".equals(s.getTitle()))
                    .map(Stage.class::cast).findFirst().orElseThrow());
            FxWait.until("a player or a failure", () -> viewer[0].getProperties().get(VideoViewer.PLAYER) != null
                    || viewer[0].getScene().getRoot().lookup(".video-message") != null);
            assertTrue(FxWait.fx(() -> viewer[0].getProperties().get(VideoViewer.PLAYER) != null), "played: " + logged);
        } finally {
            Ffmpeg.setAutoInstall(auto);
            System.clearProperty("unichat.ffmpeg");
            FxWait.onFx(() -> {
                if (viewer[0] != null) viewer[0].close();
                stage.close();
            });
        }
    }

    /** A player let go twice (failed, then its viewer closed) is disposed once, and counted once. */
    @Test
    void aPlayerLetGoTwiceIsDisposedOnce() throws Exception {
        Path clip = mp4("clip.mp4", 25);
        List<MediaPlayer> disposed = new CopyOnWriteArrayList<>();
        MediaPlayers.beforeDisposing(disposed::add);
        MediaPlayer p = FxWait.fx(() -> Present.of(MediaPlayers.open(clip, why -> { })));
        assertEquals(1, MediaPlayers.holding(dir));
        FxWait.onFx(() -> {
            MediaPlayers.letGo(p);
            MediaPlayers.letGo(p);
        });
        FxWait.until("disposed", () -> p.getStatus() == MediaPlayer.Status.DISPOSED);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
        assertEquals(List.of(p), disposed);
        assertEquals(0, MediaPlayers.holding(dir));
    }

    @Test
    void anEndIsEarlyOnlyBeforeHalfOfAKnownLengthATickAtItsSpeedCounted() {
        javafx.util.Duration six = javafx.util.Duration.seconds(6);
        assertTrue(MediaPlayers.early(900, six, 1));
        assertFalse(MediaPlayers.early(3000, six, 1));
        assertFalse(MediaPlayers.early(0, javafx.util.Duration.UNKNOWN, 1));
        assertFalse(MediaPlayers.early(0, javafx.util.Duration.INDEFINITE, 1));
        assertFalse(MediaPlayers.early(0, null, 1));
        javafx.util.Duration two = javafx.util.Duration.seconds(2); // a tick after 0.84 s heard: 0.94 s at 1x, 1.04 s at 2x
        assertTrue(MediaPlayers.early(840, two, 1));
        assertFalse(MediaPlayers.early(840, two, 2));
    }
}
