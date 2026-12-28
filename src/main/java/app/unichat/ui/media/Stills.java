package app.unichat.ui.media;

import javafx.scene.image.Image;
import org.jspecify.annotations.Nullable;

/**
 * Pictures already decoded, by address and size: a row built again (the timeline rebuilds its bubbles when its width
 * changes) shows its photo at once instead of blank until decoded again, which made every photo blink. A few chats'
 * worth, by the memory they take ({@link #BYTES}): 300 of them by soft reference kept every photo of the last few hundred
 * (G1 never clears them with a 1 GB heap), each with its texture.
 */
final class Stills {
    /** About 45 photos decoded at twice their size on screen (a 320x210 bubble on a Retina screen is ~1 MB). */
    static final long BYTES = 48L << 20;
    private static final PixelLru<Image> CACHE = new PixelLru<>(BYTES, PixelLru::bytesOf);

    private Stills() {}

    /** The picture of {@code url} decoded at that size, or null. */
    static @Nullable Image get(@Nullable String url, int w, int h) {
        return CACHE.get(key(url, w, h));
    }

    static void put(@Nullable String url, int w, int h, @Nullable Image img) {
        if (url != null && img != null && !img.isError()) CACHE.put(key(url, w, h), img);
    }

    /** All let go (the window let go while closed). */
    static void forget() {
        CACHE.clear();
    }

    private static String key(@Nullable String url, int w, int h) {
        return url + "|" + w + "x" + h;
    }
}
