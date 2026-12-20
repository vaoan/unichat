package app.unichat.ui.media;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.ui.FxWait;
import app.unichat.codec.Ffmpeg;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.application.Platform;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import app.unichat.Present;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A favourite or a set's sticker that is a WebM (Telegram's video stickers) never loaded in the panel: its tile handed the
 * WebM to the picture decoder ("Invalid image") and offered to try again for ever. It's converted first, as in the chat.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebmStickerTileUiTest {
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

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aWebmStickerLoadsAsAMovingPicture() throws Exception {
        Path ffmpeg = Present.orSkip(Ffmpeg.find(), "no ffmpeg");
        Path webm = dir.resolve("s.webm");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-c:v", "libvpx-vp9", webm.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assumeTrue(p.waitFor() == 0, "this ffmpeg can't make a WebM");
        Message m = new Message("$w", "!c:demo", "@a:demo", "A", false, java.time.Instant.now());
        m.setType(MessageType.STICKER);
        m.setMediaUrl("mxc://demo/webm-" + System.nanoTime());
        m.setMimeType("video/webm");
        m.setSize(64, 64);
        ImageView view = FxWait.fx(ImageView::new);
        MessageMedia.loadMedia((url, w, h) -> CompletableFuture.completedFuture(webm), view, m, 128, 128).get();
        assertNotNull(FxWait.fx(view::getImage), "the sticker shows");
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aFavouriteGifThatIsAnMp4LoadsAsAMovingPicture() throws Exception {
        // Telegram's and WhatsApp's GIFs are MP4s: saved as favourites, their tile is one too.
        Path ffmpeg = Present.orSkip(Ffmpeg.find(), "no ffmpeg");
        Path mp4 = dir.resolve("g.mp4");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-pix_fmt", "yuv420p", "-an", mp4.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assumeTrue(p.waitFor() == 0, "this ffmpeg can't make an MP4");
        assertTrue(AnimatedImage.decode(mp4, 64, 64).animated(), "its frames, as a GIF's");
        Message m = new Message("$g", "!c:demo", "@a:demo", "A", false, java.time.Instant.now());
        m.setType(MessageType.IMAGE); // as a saved GIF's tile asks for it (MediaItems.message)
        m.setMediaUrl("mxc://demo/mp4-" + System.nanoTime());
        m.setMimeType("video/mp4");
        m.setSize(64, 64);
        ImageView view = FxWait.fx(ImageView::new);
        MessageMedia.loadMedia((url, w, h) -> CompletableFuture.completedFuture(mp4), view, m, 128, 128).get();
        assertNotNull(FxWait.fx(view::getImage), "the GIF shows");
    }

    /** How far a sticker of {@code file} said it was, from its download to its last frame. */
    private static java.util.List<Double> progressOf(Path file, boolean here) throws java.util.concurrent.ExecutionException, InterruptedException {
        Message m = new Message("$p", "!c:demo", "@a:demo", "A", false, java.time.Instant.now());
        m.setType(MessageType.STICKER);
        m.setMediaUrl("mxc://demo/progress-" + System.nanoTime());
        m.setSize(64, 64);
        java.util.List<Double> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        ImageView view = FxWait.fx(ImageView::new);
        CompletableFuture<Path> coming = new CompletableFuture<>();
        if (here) coming.complete(file);
        app.unichat.service.MediaSource source = new app.unichat.service.MediaSource() {
            @Override public CompletableFuture<Path> media(@org.jspecify.annotations.Nullable String url, int w, int h) { return coming; }
            @Override public CompletableFuture<Path> sticker(@org.jspecify.annotations.Nullable String url, java.util.function.DoubleConsumer p) {
                if (!here) {
                    p.accept(0.5);
                    p.accept(1);
                }
                return coming;
            }
        };
        CompletableFuture<Void> shown = MessageMedia.loadMedia(source, view, m, 128, 128, told::add);
        coming.complete(file);
        shown.get();
        return told;
    }

    /** The ring filled with the download and then stood there full, or span, while the frames were read. */
    @Test
    void theProgressGoesOnWhileTheFramesAreRead() throws Exception {
        java.util.List<Double> told = progressOf(app.unichat.TestPictures.gif(dir.resolve("p.gif"), 64, 64, 10), false);
        assertEquals(told.stream().sorted().toList(), told, "it never goes back: " + told);
        assertTrue(told.get(1) < 1, "all of it here isn't all of it ready: " + told);
        assertTrue(told.size() >= 10, "each frame counts: " + told);
        assertEquals(1, told.getLast(), 1e-9);
        java.util.List<Double> kept = progressOf(app.unichat.TestPictures.gif(dir.resolve("q.gif"), 64, 64, 10), true);
        assertEquals(0.1, kept.getFirst(), 1e-9, "already here, the frames are all there is to wait for: " + kept);
        assertEquals(1, kept.getLast(), 1e-9);
    }

    @Test
    void aWebpAndAVideoStickerTellTheirFramesToo() throws Exception {
        Path webp = Path.of("src/test/resources/app/unichat/ui/anim.webp");
        java.util.List<Double> told = progressOf(webp, true);
        assertTrue(told.size() > 1, "a WebP's frames: " + told);
        assertEquals(1, told.getLast(), 1e-9);
        Path ffmpeg = Present.orSkip(Ffmpeg.find(), "no ffmpeg");
        told = progressOf(video(ffmpeg), true);
        assertTrue(told.size() > 5, "a video's frames: " + told);
        assertTrue(told.getLast() <= 1 && told.getLast() > 0.8, "up to the end: " + told);
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg) with its own fixed arguments; nothing from outside")
    private Path video(Path ffmpeg) throws java.io.IOException, InterruptedException {
        Path webm = dir.resolve("v.webm");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-c:v", "libvpx-vp9", webm.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assumeTrue(p.waitFor() == 0, "this ffmpeg can't make a WebM");
        return webm;
    }

    /**
     * A Telegram animated sticker (Lottie, .tgs) in the recents showed only the button to try again: nothing in Unichat
     * read Lottie ("Invalid image"), and the bridge sends it as it is without LottieConverter. It's drawn as an animated
     * WebP now.
     */
    @Test
    void aLottieStickerLoadsAsAMovingPicture() throws Exception {
        assumeTrue(app.unichat.codec.LottieStickersTest.tool() != null, "no lottieconverter");
        assumeTrue(app.unichat.codec.AnimatedWebp.img2webp() != null, "no img2webp");
        Path tgs = app.unichat.codec.LottieStickersTest.tgs(dir, app.unichat.codec.LottieStickersTest.json());
        assertTrue(AnimatedImage.decode(tgs, 64, 64).animated(), "all its frames");
        Message m = new Message("$l", "!c:demo", "@a:demo", "A", false, java.time.Instant.now());
        m.setType(MessageType.STICKER);
        m.setMediaUrl("mxc://demo/tgs-" + System.nanoTime());
        m.setMimeType("application/x-tgsticker");
        m.setSize(64, 64);
        ImageView view = FxWait.fx(ImageView::new);
        MessageMedia.loadMedia((url, w, h) -> CompletableFuture.completedFuture(tgs), view, m, 128, 128).get();
        assertNotNull(FxWait.fx(view::getImage), "the sticker shows");
    }
}
