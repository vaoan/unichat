package app.unichat.service;

import app.unichat.model.LinkMedia;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Getting the file behind a media URL. */
@FunctionalInterface
public interface MediaSource {
    /**
     * Returns a local file for a media/avatar URL (mxc://, http(s)://, file:), downloading and
     * caching it if needed. Thumbnails: pass width/height > 0 to request a scaled version. No address (null): a
     * failed future, never a throw.
     */
    CompletableFuture<Path> media(@Nullable String url, int width, int height);

    /** The same, telling {@code progress} how much has arrived (0 to 1) while it downloads, when that's known. */
    default CompletableFuture<Path> media(@Nullable String url, int width, int height, java.util.function.DoubleConsumer progress) {
        return media(url, width, height);
    }

    /**
     * A sticker's file, kept in a room of its own (Ajustes → Privacidad: how many, how many MB), so photos and videos
     * never push the chats' stickers out and they don't load again and again.
     */
    default CompletableFuture<Path> sticker(@Nullable String url, java.util.function.DoubleConsumer progress) {
        return media(url, 0, 0, progress);
    }

    /**
     * Whether {@code error}, from {@link #media}, means the file will never come: deleted, expired, not an address it
     * can open. Otherwise (the network, the server for now) asking again later may work.
     */
    default boolean gone(Throwable error) {
        return false;
    }

    /** The video or audio a web link holds, by opening it; empty if it holds none or can't be opened. */
    default CompletableFuture<java.util.Optional<LinkMedia>> linkMedia(String url) {
        return CompletableFuture.completedFuture(java.util.Optional.empty());
    }

    /** What a web link is, for its card under the message (title, text, picture, video); empty if it can't be told. */
    default CompletableFuture<java.util.Optional<app.unichat.model.LinkPreview>> linkPreview(String url) {
        return CompletableFuture.completedFuture(java.util.Optional.empty());
    }

    /**
     * What {@code lm} (a web link's sound or video) is as a message of {@code chatId} would show it, {@code width} by
     * {@code height} (0: unknown), {@code gif} a video that plays by itself: the core's, so a window draws it as any
     * chat's media ({@link MediaStandIns#link}).
     */
    default app.unichat.model.Message linkMessage(LinkMedia lm, String chatId, int width, int height, boolean gif) {
        return MediaStandIns.link(lm, chatId, width, height, gif, WindowViews.CLOCK.instant());
    }

    /** The safe name {@code m}'s file is offered to be saved under, its date in the core's zone ({@link WindowViews#CLOCK}). */
    default String saveName(app.unichat.model.Message m) {
        return MediaStandIns.saveName(m, WindowViews.CLOCK.getZone());
    }

    /** The safe name the picture at {@code url} (in a message's HTML) is offered to be saved under, dated now in the core's zone. */
    default String pictureName(String url) {
        return MediaStandIns.pictureName(url, WindowViews.CLOCK.instant(), WindowViews.CLOCK.getZone());
    }

    /** Media that must stay on disk whatever the cache's limit: the person's saved stickers and GIFs. Replaces the last list. */
    default void keepCached(java.util.Collection<String> urls) { /* nothing by default */ }

    /** The person's favourites, which get a copy of their own in the data folder. Replaces the last list. */
    default void keepSaved(java.util.Collection<String> urls) { /* nothing by default */ }

    /**
     * The very small picture the core keeps of a favourite at {@code url} (a GIF of a few frames when it moves, a PNG
     * when not, at most 64 px): shown at once while its whole file loads. Failed while it has none.
     */
    default CompletableFuture<Path> preview(String url) {
        return CompletableFuture.failedFuture(new java.io.FileNotFoundException("no preview"));
    }
}
