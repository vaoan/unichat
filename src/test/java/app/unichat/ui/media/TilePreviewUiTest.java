package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MediaSource;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A favourite's tile and the core's preview of it: when it's drawn, and when it isn't. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TilePreviewUiTest {
    /** A preview is drawn at its own size at most; a whole picture at the tile's (152 px here). */
    private static final int PREVIEW = app.unichat.codec.StickerPreviews.SIDE;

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

    private Path png(String name, int side) throws IOException {
        Path p = dir.resolve(name);
        ImageIO.write(new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB), "png", p.toFile());
        return p;
    }

    private static Message sticker() {
        Message m = new Message("$s", "!c:demo", "@a:demo", "A", false, java.time.Instant.now());
        m.setType(MessageType.STICKER);
        m.setMediaUrl("mxc://demo/fav-" + System.nanoTime());
        m.setMimeType("image/png");
        m.setSize(120, 120);
        return m;
    }

    /** Whole pictures from {@code whole}, previews from {@code preview}; which previews were asked. */
    private static MediaSource source(CompletableFuture<Path> whole, CompletableFuture<Path> preview, List<String> asked) {
        return new MediaSource() {
            @Override
            public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
                return whole;
            }

            @Override
            public CompletableFuture<Path> preview(String url) {
                asked.add(url);
                return preview;
            }
        };
    }

    /** Waits until the previews read so far are drawn (their thread, then the FX thread, are done with them). */
    private static void previewsRead() throws java.util.concurrent.ExecutionException, InterruptedException {
        TilePreview.READER.submit(() -> { }).get();
        FxWait.onFx(() -> { });
    }

    @Test
    void withoutAPreviewNothingIsDrawnUntilTheWholePicture() throws Exception {
        ImageView view = FxWait.fx(ImageView::new);
        CompletableFuture<Path> whole = new CompletableFuture<>();
        Message m = sticker();
        var shown = TilePreview.load(source(whole, CompletableFuture.failedFuture(new java.io.FileNotFoundException()), new CopyOnWriteArrayList<>()),
                view, m, m.mediaUrl(), 152, 152, p -> { });
        previewsRead();
        assertNull(FxWait.fx(view::getImage), "no preview, nothing yet");
        whole.complete(png("whole.png", 120));
        shown.get();
        assertTrue(Present.of(FxWait.fx(view::getImage)).getWidth() > PREVIEW, "the whole picture");
    }

    @Test
    void aWholePictureThatCantBeReadLeavesThePreview() throws Exception {
        ImageView view = FxWait.fx(ImageView::new);
        Message m = sticker();
        var shown = TilePreview.load(source(CompletableFuture.failedFuture(new IOException("gone")),
                CompletableFuture.completedFuture(png("preview.png", 40)), new CopyOnWriteArrayList<>()), view, m, m.mediaUrl(), 152, 152, p -> { });
        assertTrue(shown.isCompletedExceptionally());
        previewsRead();
        assertTrue(Present.of(FxWait.fx(view::getImage)).getWidth() <= PREVIEW, "what it is, under the retry button");
    }

    @Test
    void aWholePictureAlreadyDrawnAsksForNoPreview() throws Exception {
        Path file = png("drawn.png", 120);
        Message m = sticker();
        List<String> asked = new CopyOnWriteArrayList<>();
        MediaSource svc = source(CompletableFuture.completedFuture(file), CompletableFuture.completedFuture(png("preview.png", 40)), asked);
        ImageView first = FxWait.fx(ImageView::new);
        TilePreview.load(svc, first, m, null, 152, 152, p -> { }).get(); // read once: its frames are kept
        asked.clear();
        ImageView again = FxWait.fx(ImageView::new);
        FxWait.onFx(() -> {
            var _ = TilePreview.load(svc, again, m, m.mediaUrl(), 152, 152, p -> { });
        });
        previewsRead();
        assertEquals(List.of(), asked);
        assertTrue(Present.of(FxWait.fx(again::getImage)).getWidth() > PREVIEW, "the whole picture");
    }

    @Test
    void aSharperPictureAlreadyInTheTileIsNeverReplacedByThePreview() throws Exception {
        Image sharp = FxWait.fx(() -> new WritableImage(120, 120));
        ImageView view = FxWait.fx(() -> new ImageView(sharp));
        Message m = sticker();
        var _ = TilePreview.load(source(new CompletableFuture<>(), CompletableFuture.completedFuture(png("preview.png", 40)), new CopyOnWriteArrayList<>()),
                view, m, m.mediaUrl(), 152, 152, p -> { });
        previewsRead();
        assertSame(sharp, FxWait.fx(view::getImage));
    }

    @Test
    void aMovingPreviewGivesWayToTheWholeSticker() throws Exception {
        Path gif = dir.resolve("preview.gif");
        javax.imageio.ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
        try (var out = ImageIO.createImageOutputStream(gif.toFile())) {
            w.setOutput(out);
            w.prepareWriteSequence(null);
            for (int i = 0; i < 3; i++) w.writeToSequence(new javax.imageio.IIOImage(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), null, null), null);
            w.endWriteSequence();
        } finally {
            w.dispose();
        }
        assertTrue(AnimatedImage.decode(gif, 64, 64).animated(), "a moving preview");
        ImageView view = FxWait.fx(ImageView::new);
        CompletableFuture<Path> whole = new CompletableFuture<>();
        Message m = sticker();
        var shown = TilePreview.load(source(whole, CompletableFuture.completedFuture(gif), new CopyOnWriteArrayList<>()), view, m, m.mediaUrl(),
                152, 152, p -> { });
        previewsRead();
        assertTrue(Present.of(FxWait.fx(view::getImage)).getWidth() <= PREVIEW, "the preview, moving");
        whole.complete(png("whole.png", 120));
        shown.get();
        assertTrue(Present.of(FxWait.fx(view::getImage)).getWidth() > PREVIEW, "the whole sticker in its place");
    }
}
