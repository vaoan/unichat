package app.unichat.ui.media;

import app.unichat.codec.StickerPreviews;
import app.unichat.model.Message;
import app.unichat.service.MediaSource;
import app.unichat.support.Threads;
import javafx.application.Platform;
import javafx.scene.image.ImageView;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.DoubleConsumer;

/**
 * A tile whose picture the core keeps a very small preview of (a favourite, {@link MediaSource#preview}): the preview is
 * drawn at once, moving if the sticker moves, and the whole picture takes its place once it's read
 * ({@link MessageMedia#loadMedia}). Previews are read on a thread of their own, so a tab full of whole stickers being
 * decoded never holds them back; they're a few frames of 64 px, read as any animation ({@link AnimatedImage#decode},
 * its caches and budgets).
 */
public final class TilePreview {
    /** Reads the previews, one at a time: each is a few KB. */
    static final ExecutorService READER = Executors.newSingleThreadExecutor(Threads.daemon("tile-preview"));

    private TilePreview() {}

    /**
     * {@code m} in {@code view} at {@code pxW}x{@code pxH} as {@link MessageMedia#loadMedia} draws it, the core's preview
     * at {@code preview} first (null: none). Done once the whole picture is drawn.
     */
    public static CompletableFuture<Void> load(MediaSource svc, ImageView view, Message m, @Nullable String preview, int pxW, int pxH,
                                               DoubleConsumer progress) {
        CompletableFuture<Void> shown = MessageMedia.loadMedia(svc, view, m, pxW, pxH, progress);
        if (preview == null || drawn(shown)) return shown;
        var _ = svc.preview(preview).thenAcceptAsync(p -> show(view, p, pxW, pxH, shown), READER);
        return shown;
    }

    private static void show(ImageView view, Path preview, int pxW, int pxH, CompletableFuture<Void> shown) {
        if (drawn(shown)) return;
        AnimatedImage.Frames frames;
        try {
            // At its own size: a small lease of the decoding budget, so whole stickers being read never hold it back.
            frames = AnimatedImage.decode(preview, Math.min(pxW, StickerPreviews.SIDE), Math.min(pxH, StickerPreviews.SIDE));
        } catch (IOException | RuntimeException e) {
            return; // only a preview: the whole picture still comes
        }
        Platform.runLater(() -> {
            // Never over a sharper picture already there (the whole sticker's first frame, shown while its frames are read).
            if (!drawn(shown) && view.getImage() == null) AnimatedImage.play(view, frames);
        });
    }

    /** Whether the whole picture is drawn: one that couldn't be read leaves the preview there, under its retry button. */
    private static boolean drawn(CompletableFuture<Void> shown) {
        return shown.isDone() && !shown.isCompletedExceptionally();
    }
}
