package app.unichat.ui.media;

import app.unichat.ui.Showing;
import app.unichat.ui.Theme;
import app.unichat.support.I18n;
import app.unichat.support.Threads;
import app.unichat.codec.GifFrames;
import app.unichat.codec.Scaled;
import app.unichat.codec.WebpLayout;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * Animated stickers/GIFs, decoded here and played by {@link #play}, which stops when the view leaves the screen.
 * GIFs don't use JavaFX's own animation: it keeps every frame of every GIF ever shown alive until the app quits
 * (its timeline never stops and holds the Image), which filled the heap. WebP (WhatsApp stickers) JavaFX can't read
 * at all: its frames are patches placed on a canvas (ANMF chunks: offset, duration, blend, dispose), composited here.
 * Frames are scaled to the display size, capped per animation, and the cache is capped in bytes.
 */
public final class AnimatedImage {
    private AnimatedImage() {}

    /** Decoding happens here, off the FX thread; two at a time is plenty for a chat screen. */
    public static final java.util.concurrent.ExecutorService DECODER = java.util.concurrent.Executors.newFixedThreadPool(2, Threads.daemon("image-decoder"));

    /** Decoded animation: equal-size frames and how long each one stays, in ms. */
    public record Frames(List<Image> images, List<Integer> durationsMs, @Nullable Source source) {
        public Frames(List<Image> images, List<Integer> durationsMs) {
            this(images, durationsMs, null);
        }

        public boolean animated() { return images.size() > 1; }

        /** Pixel memory (4 bytes per pixel). */
        long bytes() {
            long b = 0;
            for (Image i : images) b += PixelLru.bytesOf(i);
            return b;
        }
    }

    /** The file, size and memory frames were decoded from, so they can be let go and read again from disk. */
    public record Source(Path file, int maxW, int maxH, long maxBytes) {
        public Source(Path file, int maxW, int maxH) {
            this(file, maxW, maxH, MAX_ANIMATION_BYTES);
        }

        Frames decode() throws IOException {
            return AnimatedImage.decode(file, maxW, maxH, maxBytes, p -> { });
        }

        boolean is(Path f, int w, int h, long bytes) { return file.equals(f) && maxW == w && maxH == h && maxBytes == bytes; }
    }

    /** How many times an animation's frames were read again from its file (tests). */
    static final java.util.concurrent.atomic.AtomicInteger RELOADS = new java.util.concurrent.atomic.AtomicInteger();
    /** How many times an animation's frames were read from its file for a first look, nothing decoded holding them. */
    private static final java.util.concurrent.atomic.AtomicInteger DECODES = new java.util.concurrent.atomic.AtomicInteger();

    /** How many times any animation's frames were read from a file (tests). */
    public static int framesRead() { return DECODES.get() + RELOADS.get(); }

    private static final String TIMELINE = "unichat.animation";
    private static final String COVER = "unichat.cover";
    /** Animations that can be seen now, to look again when a sheet covers their window or leaves. */
    static final java.util.Set<Playing> SHOWN = new java.util.HashSet<>();

    /**
     * {@code over} (the window's overlay with a sheet in it) covers {@code scene}, or nothing does (null): what's behind
     * stands still meanwhile, dimmed anyway. Each of its frames made JavaFX draw the card's shadow again over it, and on
     * the Mac stickers behind a sheet flashed black.
     */
    public static void cover(javafx.scene.@Nullable Scene scene, javafx.scene.@Nullable Node over) {
        if (scene == null) return;
        if (over == null) scene.getProperties().remove(COVER);
        else scene.getProperties().put(COVER, over);
        for (Playing p : List.copyOf(SHOWN)) if (p.inScene(scene)) p.look();
        for (Runnable r : List.copyOf(COVER_WATCHERS)) r.run();
    }

    /** What else stops behind a sheet (the inline videos' players), told when one opens or closes. FX thread. */
    private static final java.util.Set<Runnable> COVER_WATCHERS = new java.util.LinkedHashSet<>();

    static void watchCover(Runnable r) { COVER_WATCHERS.add(r); }

    static void unwatchCover(Runnable r) { COVER_WATCHERS.remove(r); }

    /** Whether {@code n} can be seen now: on screen ({@link #onScreen}) and not behind a sheet ({@link #cover}). */
    static boolean seen(javafx.scene.Node n) {
        return onScreen(n) && !covered(n);
    }

    /** Behind what covers its window ({@link #cover}). */
    private static boolean covered(javafx.scene.Node n) {
        javafx.scene.Scene sc = n.getScene();
        if (sc == null || !(sc.getProperties().get(COVER) instanceof javafx.scene.Node over)) return false;
        for (javafx.scene.Node p = n; p != null; p = p.getParent()) if (p == over) return false;
        return true;
    }

    /** Whether {@code n} can be seen now: {@link Showing#seen its window}, every ancestor visible, inside the window. */
    public static boolean onScreen(javafx.scene.Node n) {
        javafx.scene.Scene sc = n.getScene();
        if (sc == null) return false;
        if (!Showing.seen(sc.getWindow())) return false;
        for (javafx.scene.Node p = n; p != null; p = p.getParent()) if (!p.isVisible() || p.getOpacity() == 0) return false;
        javafx.geometry.Bounds b = n.localToScene(n.getBoundsInLocal());
        if (!(b.getMaxX() > 0 && b.getMaxY() > 0 && b.getMinX() < sc.getWidth() && b.getMinY() < sc.getHeight())) return false;
        // Inside the window but clipped away: scrolled out of a ScrollPane's or list's viewport.
        for (javafx.scene.Node p = n.getParent(); p != null; p = p.getParent()) {
            if (p.getClip() != null && !p.localToScene(p.getClip().getBoundsInParent()).intersects(b)) return false;
        }
        return true;
    }

    /** Most frames kept of one animation; longer ones keep every n-th frame (same total duration). */
    static final int MAX_FRAMES = 120;
    /** Most pixel memory for one animation: big or long ones drop frames until they fit. */
    static final long MAX_ANIMATION_BYTES = 24L << 20;
    /**
     * Most pixel memory for the one animation a viewer shows, enlarged: at the chat's cap a 512x512 GIF became 264 px and
     * a 640x556 one 320x278, soft when enlarged. A 512x512 one of 120 frames fits whole. Viewers share their own
     * {@link AnimationBudget#VIEWERS}, so the chat's animations and the viewers' never take each other's room.
     */
    static final long VIEWER_BYTES = 128L << 20;
    /** The largest side a viewer decodes an animation at. */
    static final int VIEWER_SIDE = 1600;
    /** Every decoded animation together; the least recently used go first. */
    static final long CACHE_BYTES = 64L << 20;

    private static final PixelLru<Frames> CACHE = new PixelLru<>(CACHE_BYTES, Frames::bytes);

    /**
     * What's already decoded for this file at this size, or null: shown at once, with no blank moment. On the FX thread
     * also what a view still holds: a row built again (the side panel opening or closing changes the chat's width) asks
     * for the frames its old row plays, which the decoded cache may have let go meanwhile.
     */
    static @Nullable Frames decoded(Path file, int maxW, int maxH) {
        return decoded(file, maxW, maxH, MAX_ANIMATION_BYTES);
    }

    private static @Nullable Frames decoded(Path file, int maxW, int maxH, long maxBytes) {
        Frames f = cached(key(file, maxW, maxH, maxBytes));
        if (f != null || !javafx.application.Platform.isFxApplicationThread()) return f;
        return Playing.held(file, maxW, maxH, maxBytes);
    }

    /** Where frames of {@code file} decoded so are remembered: a viewer's, with more memory, apart from the chat's. */
    private static String key(Path file, int maxW, int maxH, long maxBytes) {
        return file + "|" + maxW + "x" + maxH + (maxBytes == MAX_ANIMATION_BYTES ? "" : "|" + maxBytes);
    }

    /**
     * A video sticker (WebM, which JavaFX can't play): its frames straight from ffmpeg at the size shown, transparency kept
     * ({@code video/VideoFrames}), within the same caps as a GIF's. No file in between: each was made a GIF first, up to
     * 21 MB and seconds each. Blocking.
     */
    private static Frames decodeVideo(Path file, int maxW, int maxH, long maxBytes, DoubleConsumer progress) throws IOException {
        Frames hit = decoded(file, maxW, maxH, maxBytes);
        if (hit != null) return hit;
        return remember(key(file, maxW, maxH, maxBytes), video(file, maxW, maxH, MAX_FRAMES, maxBytes, progress));
    }

    private static Frames video(Path file, int maxW, int maxH, int maxFrames, long maxBytes, DoubleConsumer progress) throws IOException {
        try {
            app.unichat.codec.AnimatedWebp.Probe probe = app.unichat.codec.VideoFrames.probe(file);
            if (probe.width() <= 0 || probe.height() <= 0) throw new IOException(I18n.t("image.invalid"));
            double fit = Math.min(1.0, Math.min((double) maxW / probe.width(), (double) maxH / probe.height()));
            int count = probe.seconds() > 0 ? (int) Math.min(maxFrames, Math.ceil(probe.seconds() * (probe.fps() > 0 ? probe.fps() : 30))) : maxFrames;
            double s = fit * shrinkToKeep(count, (int) Math.round(probe.width() * fit), (int) Math.round(probe.height() * fit), maxBytes);
            int w = Math.max(1, (int) Math.round(probe.width() * s));
            int h = Math.max(1, (int) Math.round(probe.height() * s));
            List<Image> images = new ArrayList<>();
            // Capped by bytes too: the probe is what ffmpeg read of the file, and a file can say less than it holds.
            int frames = (int) Math.max(1, Math.min(maxFrames, maxBytes / ((long) w * h * 4)));
            int ms = app.unichat.codec.VideoFrames.read(file, probe, w, h, frames, rgba -> {
                images.add(fromRgba(rgba, w, h));
                progress.accept(Math.min(1, (double) images.size() / Math.min(count, frames)));
            });
            return new Frames(List.copyOf(images), java.util.Collections.nCopies(images.size(), ms), new Source(file, maxW, maxH, maxBytes));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(I18n.t("image.invalid"), e);
        }
    }

    /** RGBA bytes as an image (straight, not premultiplied, alpha). */
    private static Image fromRgba(byte[] rgba, int w, int h) {
        int[] argb = app.unichat.codec.VideoFrames.argb(rgba, w * h);
        javafx.scene.image.WritableImage img = new javafx.scene.image.WritableImage(w, h);
        img.getPixelWriter().setPixels(0, 0, w, h, javafx.scene.image.PixelFormat.getIntArgbInstance(), argb, 0, w);
        return img;
    }

    /**
     * A plain picture (a PNG sticker, say), remembered like an animation; one whose header claims more than
     * {@link #MAX_STILL_PIXELS} made smaller in another process first, as {@link #still} does: JavaFX holds the whole of
     * it before scaling, and a GIF message whose bytes are a PNG of 20000x20000 came here. Blocking.
     */
    public static Frames decodePlain(Path file, int maxW, int maxH) throws IOException {
        Frames hit = decoded(file, maxW, maxH);
        if (hit != null) return hit;
        Path readable = tooBigToDecode(file) ? shrunk(file) : file;
        Image img = new Image(readable.toUri().toString(), maxW, maxH, true, true, false);
        if (img.isError()) throw new IOException(I18n.t("image.invalid"));
        return remember(file + "|" + maxW + "x" + maxH, new Frames(List.of(img), List.of(0), new Source(file, maxW, maxH)));
    }

    private static @Nullable Frames cached(String key) {
        return CACHE.get(key);
    }

    /** Every decoded animation let go (the window let go while closed): what plays keeps its own frames. */
    static void forget() {
        CACHE.clear();
    }

    /** Bytes the decoded cache holds (package-visible for tests). */
    static long decodedBytes() {
        return CACHE.bytes();
    }

    /**
     * {@code f} kept in the decoded cache, unless decoded for a viewer ({@link #VIEWER_BYTES}): up to 128 MB of it pushed
     * every chat's animation out and stayed after the viewer closed (the security review); the viewer's own
     * {@link Playing} holds it while it shows.
     */
    private static Frames remember(String key, Frames f) {
        Source s = f.source();
        if (s == null || s.maxBytes() <= MAX_ANIMATION_BYTES) CACHE.put(key, f);
        return f;
    }

    /**
     * How much smaller frames of {@code w}x{@code h} (decoded at twice their size on screen) are made so {@code count} of
     * them fit {@link #MAX_ANIMATION_BYTES}: never below half, their size on screen. Dropping frames made a sticker play at
     * half its frame rate; a little less sharpness keeps its motion.
     */
    static double shrinkToKeep(int count, int w, int h) {
        return shrinkToKeep(count, w, h, MAX_ANIMATION_BYTES);
    }

    /** The same within {@code maxBytes}. */
    static double shrinkToKeep(int count, int w, int h, long maxBytes) {
        double bytes = (double) count * Math.max(1, w) * Math.max(1, h) * 4;
        if (bytes <= maxBytes) return 1.0;
        return Math.max(0.5, Math.sqrt(maxBytes / bytes) * 0.98); // a margin: rounding sizes up mustn't go over
    }

    /** Keep 1 of every {@code step} frames so an animation of {@code count} frames of {@code w}x{@code h} fits the caps. */
    static int step(int count, int w, int h) {
        return step(count, w, h, MAX_ANIMATION_BYTES);
    }

    /** The same within {@code maxBytes}. */
    static int step(int count, int w, int h, long maxBytes) {
        long perFrame = Math.max(1L, (long) w * h * 4);
        int byBytes = (int) Math.max(1, maxBytes / perFrame);
        int keep = Math.max(1, Math.min(MAX_FRAMES, byBytes));
        return Math.max(1, (count + keep - 1) / keep);
    }

    /**
     * Durations of the frames kept when only every {@code step}-th one is shown: each kept frame also stays for the
     * ones dropped after it, so the animation lasts as long as before.
     */
    static List<Integer> sample(List<Integer> delays, int step) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < delays.size(); i++) {
            if (i % step == 0) out.add(delays.get(i));
            else out.set(out.size() - 1, out.get(out.size() - 1) + delays.get(i));
        }
        return List.copyOf(out);
    }

    /** Decodes an animated (or still) GIF scaled to fit {@code maxW}x{@code maxH}. Blocking: call off the FX thread. */
    private static Frames decodeGif(Path file, int maxW, int maxH, long maxBytes, DoubleConsumer progress) throws IOException {
        String key = key(file, maxW, maxH, maxBytes);
        Frames hit = cached(key);
        if (hit != null) return hit;
        int count = GifFrames.count(file);
        List<Image> images = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        int[] step = {1};
        int[] fit = {maxW, maxH};
        GifFrames.read(file, f -> {
            int i = delays.size();
            delays.add(f.delayMs());
            BufferedImage scaled = i % step[0] == 0 ? Scaled.fit(f.image(), fit[0], fit[1]) : null;
            if (i == 0 && scaled != null) { // the first frame is always kept
                double s = shrinkToKeep(count, scaled.getWidth(), scaled.getHeight(), maxBytes); // keep the frames, lose a little sharpness
                if (s < 1) {
                    fit[0] = (int) Math.round(scaled.getWidth() * s);
                    fit[1] = (int) Math.round(scaled.getHeight() * s);
                    scaled = Scaled.fit(scaled, fit[0], fit[1]);
                }
                step[0] = step(count, scaled.getWidth(), scaled.getHeight(), maxBytes);
            }
            if (scaled != null) images.add(toFx(scaled));
            progress.accept(Math.min(1, (double) delays.size() / count));
        });
        if (images.isEmpty()) throw new IOException(I18n.t("image.gifEmpty"));
        return remember(key, new Frames(List.copyOf(images), sample(delays, step[0]), new Source(file, maxW, maxH, maxBytes)));
    }

    /**
     * All the frames of an animated WebP, GIF, video sticker (WebM), GIF sent as an MP4 or Lottie sticker (as the
     * animated WebP made of it once), or the one of a plain picture, whatever the file claims to be. Blocking.
     */
    public static Frames decode(Path given, int maxW, int maxH) throws IOException {
        return decode(given, maxW, maxH, p -> { });
    }

    /** The same, telling {@code progress} how many of its frames are read (0 to 1), on the calling thread. */
    static Frames decode(Path given, int maxW, int maxH, DoubleConsumer progress) throws IOException {
        return decode(given, maxW, maxH, MAX_ANIMATION_BYTES, progress);
    }

    /**
     * For a viewer: its frames kept at their own size up to {@link #VIEWER_SIDE} and {@link #VIEWER_BYTES}, played by
     * {@link #playInViewer}. Blocking.
     */
    static Frames decodeForViewer(Path file) throws IOException {
        return decode(file, VIEWER_SIDE, VIEWER_SIDE, VIEWER_BYTES, p -> { });
    }

    /** The same within {@code maxBytes} of frames. */
    static Frames decode(Path given, int maxW, int maxH, long maxBytes, DoubleConsumer progress) throws IOException {
        Path file = drawable(given);
        boolean webm = app.unichat.support.ImageHeaders.isVideo(file);
        boolean webp = !webm && isWebp(file);
        boolean gif = !webm && !webp && isGif(file);
        if (!webm && !webp && !gif) return decodePlain(file, maxW, maxH);
        Frames hit = decoded(file, maxW, maxH, maxBytes);
        if (hit != null) return hit;
        // What it may hold while it's decoded: its frames (capped) and the raw ones they're made from.
        long need = 2 * Math.min((long) maxW * maxH * 4 * MAX_FRAMES, maxBytes);
        DECODES.incrementAndGet();
        try (DecodeBudget.Lease _ = DecodeBudget.SHARED.take(need)) {
            if (webm) return decodeVideo(file, maxW, maxH, maxBytes, progress);
            return webp ? decodeWebp(file, maxW, maxH, maxBytes, progress) : decodeGif(file, maxW, maxH, maxBytes, progress);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(I18n.t("image.invalid"), e);
        }
    }

    /**
     * A still picture of {@code file} fitting {@code maxW}x{@code maxH}: a GIF shows its first frame (never JavaFX's
     * own animation, which leaks). For thumbnails and avatars; blocking, call off the FX thread.
     */
    public static Image still(Path given, int maxW, int maxH) throws IOException {
        Path file = drawable(given);
        if (app.unichat.support.ImageHeaders.isVideo(file)) return video(file, maxW, maxH, 1, MAX_ANIMATION_BYTES, p -> { }).images().getFirst();
        if (isBigWebp(file) || tooBigToDecode(file)) return new Image(shrunk(file).toUri().toString(), maxW, maxH, true, true, false);
        if (isGif(file) || isWebp(file)) { // JavaFX can't read WebP; ImageIO can (TwelveMonkeys), its first frame if animated
            BufferedImage first;
            try {
                first = ImageIO.read(file.toFile());
            } catch (IOException e) { // a WebP TwelveMonkeys can't read: libwebp can (composeWebp)
                if (!isWebp(file)) throw e;
                first = composeWebp(file, maxW, maxH).images().getFirst();
            }
            if (first == null) throw new IOException(I18n.t("image.gifEmpty"));
            return toFx(Scaled.fit(first, maxW, maxH));
        }
        return new Image(file.toUri().toString(), maxW, maxH, true, true, false);
    }

    /** A Lottie sticker (Telegram's .tgs), which nothing here reads, as the animated WebP made of it; anything else as it is. */
    private static Path drawable(Path file) throws IOException {
        if (!app.unichat.codec.LottieStickers.isLottie(file)) return file;
        try {
            return app.unichat.codec.LottieStickers.asWebp(file);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(I18n.t("image.invalid"), e);
        }
    }

    /**
     * Above this a WebP is decoded in another process: TwelveMonkeys takes about 25 bytes per pixel (600 MB for a
     * 24-megapixel photo), against Unichat's 1 GB. Stickers and ordinary pictures are far below.
     */
    static final long MAX_WEBP_PIXELS = 3_000_000;

    /**
     * Above this a still picture is made smaller in another process before it's read here: a GIF of 800 bytes from any
     * web page can declare 30000x30000, and ImageIO holds the whole of it (900 MB, against Unichat's 1 GB) before
     * scaling. A phone's photo (12 to 48 megapixels) is the most that's ever real.
     */
    static final long MAX_STILL_PIXELS = 50_000_000;

    /** What a picture's header says it is, past {@link #MAX_STILL_PIXELS}; nothing is decoded. */
    static boolean tooBigToDecode(Path file) {
        int[] wh = app.unichat.support.ImageHeaders.size(file);
        return (long) wh[0] * wh[1] > MAX_STILL_PIXELS;
    }

    /**
     * Canvas pixels times frames an animation may have to be decoded here: every frame is held whole (anim_dump writes
     * each to disk first), about 4 bytes a pixel. A sticker (512x512, 120 frames) is half of it.
     */
    static final long MAX_ANIMATION_PIXELS = 64L << 20;

    /**
     * A WebP too big to decode here: a still one past {@link #MAX_WEBP_PIXELS}, or an animated one past
     * {@link #MAX_ANIMATION_PIXELS} (a few hundred bytes from anyone can declare 300 frames of 8000x8000), or, on a
     * sticker's canvas, past twice that (135 KB can declare 3000 frames of 1x1 patches on 740x740, each written whole by
     * anim_dump and held before frames are dropped: the security review). Sizes come from the headers, nothing is decoded.
     */
    static boolean isBigWebp(Path file) throws IOException {
        return isBigWebp(file, null);
    }

    /** The same, its frames counted in {@code known} when it was read already. */
    private static boolean isBigWebp(Path file, @Nullable WebpLayout known) throws IOException {
        int[] wh = WebpLayout.size(file);
        if (wh == null) return false;
        long pixels = (long) wh[0] * wh[1];
        if (!WebpLayout.animated(file)) return pixels > MAX_WEBP_PIXELS;
        long total = pixels * (known != null ? known : WebpLayout.parse(Files.readAllBytes(file))).frames().size();
        // A sticker's canvas may be longer: a 512x512 one of 300 frames is real.
        return total > (pixels > MAX_ANIMATION_PIXELS / MAX_FRAMES ? MAX_ANIMATION_PIXELS : 2 * MAX_ANIMATION_PIXELS);
    }

    /** How many pictures were made smaller elsewhere before being read here (tests). */
    static final java.util.concurrent.atomic.AtomicInteger SHRUNK = new java.util.concurrent.atomic.AtomicInteger();

    private static Path shrunk(Path file) throws IOException {
        SHRUNK.incrementAndGet();
        try {
            return app.unichat.codec.BigPictures.shrunk(file);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    public static boolean isGif(Path file) throws IOException {
        return "image/gif".equals(app.unichat.support.ImageHeaders.pictureMime(file));
    }

    public static boolean isWebp(Path file) throws IOException {
        return "image/webp".equals(app.unichat.support.ImageHeaders.pictureMime(file));
    }

    /** Composited frames before conversion to JavaFX images (unit-tested without a display). */
    record RawFrames(List<BufferedImage> images, List<Integer> durationsMs) {}

    /** Decodes a WebP (still or animated) scaled to fit {@code maxW}x{@code maxH}. Blocking: call off the FX thread. */
    private static Frames decodeWebp(Path file, int maxW, int maxH, long maxBytes, DoubleConsumer progress) throws IOException {
        String key = key(file, maxW, maxH, maxBytes);
        Frames hit = cached(key);
        if (hit != null) return hit;
        RawFrames raw = composeWebp(file, maxW, maxH, JAVA_WEBP, progress);
        List<Image> images = new ArrayList<>();
        int count = raw.images().size();
        int w = count == 0 ? 1 : raw.images().get(0).getWidth();
        int h = count == 0 ? 1 : raw.images().get(0).getHeight();
        double s = shrinkToKeep(count, w, h, maxBytes);
        int sw = (int) Math.round(w * s);
        int sh = (int) Math.round(h * s);
        int step = count == 0 ? 1 : step(count, sw, sh, maxBytes);
        for (int i = 0; i < count; i += step) images.add(toFx(s < 1 ? Scaled.fit(raw.images().get(i), sw, sh) : raw.images().get(i)));
        return remember(key, new Frames(List.copyOf(images), sample(raw.durationsMs(), step), new Source(file, maxW, maxH, maxBytes)));
    }

    static RawFrames composeWebp(Path file, int maxW, int maxH) throws IOException {
        return composeWebp(file, maxW, maxH, JAVA_WEBP, p -> { });
    }

    /** {@link #composeWebp} with {@code decoder} as the Java decoder; when it fails, libwebp's anim_dump reads the file. */
    static RawFrames composeWebp(Path file, int maxW, int maxH, WebpOpener decoder, DoubleConsumer progress) throws IOException {
        try {
            return composeWithJava(file, maxW, maxH, decoder, progress);
        } catch (IOException e) {
            // TwelveMonkeys' VP8 decoder runs out of data on some files libwebp reads fine (Discord's link previews):
            // nothing showed at all. libwebp's anim_dump reads them, still ones too.
            List<BufferedImage> images = app.unichat.codec.AnimDump.frames(file, f -> Scaled.fit(f, maxW, maxH));
            if (images == null || images.isEmpty()) throw e;
            int ms = images.size() > 1 ? 100 : 0;
            return new RawFrames(List.copyOf(images), java.util.Collections.nCopies(images.size(), ms));
        }
    }

    /** A WebP's frames read in Java (TwelveMonkeys), one reader for the whole file; a test hands one that fails as it did. */
    interface WebpReader extends AutoCloseable {
        BufferedImage read(int i) throws IOException;

        @Override
        void close() throws IOException;
    }

    /** Opens a {@link WebpReader} on a file. */
    @FunctionalInterface
    interface WebpOpener {
        WebpReader open(Path file) throws IOException;
    }

    private static final WebpOpener JAVA_WEBP = file -> {
        ImageReader reader = new WebPImageReaderSpi().createReaderInstance();
        ImageInputStream in = ImageIO.createImageInputStream(file.toFile());
        reader.setInput(in);
        return new WebpReader() {
            @Override
            public BufferedImage read(int i) throws IOException {
                return reader.read(i);
            }

            @Override
            public void close() throws IOException {
                reader.dispose();
                in.close();
            }
        };
    };

    private static RawFrames composeWithJava(Path file, int maxW, int maxH, WebpOpener decoder, DoubleConsumer progress)
            throws IOException {
        WebpLayout layout = WebpLayout.parse(Files.readAllBytes(file)); // read once: counted, then composed
        if (isBigWebp(file, layout)) { // a phone's photo, not a sticker: never decoded here (see BigPictures)
            BufferedImage small = ImageIO.read(shrunk(file).toFile());
            if (small == null) throw new IOException(I18n.t("image.invalid"));
            return new RawFrames(List.of(Scaled.fit(small, maxW, maxH)), List.of(0));
        }
        int count = Math.max(1, layout.frames().size());
        int[] read = {0};
        java.util.function.UnaryOperator<BufferedImage> sized = f -> {
            progress.accept(Math.min(1, (double) ++read[0] / count));
            return Scaled.fit(f, maxW, maxH);
        };
        if (!layout.frames().isEmpty()) {
            // libwebp composites it as a browser does; the Java decoder below gets some lossy frames' colours wrong (black
            // blotches over a sticker). It's only the fallback when anim_dump is missing or fails.
            List<BufferedImage> libwebp = app.unichat.codec.AnimDump.frames(file, sized);
            if (libwebp != null && libwebp.size() == layout.frames().size()) {
                List<BufferedImage> images = new ArrayList<>();
                List<Integer> durations = new ArrayList<>();
                for (int i = 0; i < libwebp.size(); i++) {
                    images.add(libwebp.get(i));
                    int ms = layout.frames().get(i).durationMs();
                    durations.add(ms <= 10 ? 100 : ms); // like browsers: very short/zero durations play at 100 ms
                }
                return new RawFrames(List.copyOf(images), List.copyOf(durations));
            }
        }
        try (WebpReader reader = decoder.open(file)) {
            List<BufferedImage> images = new ArrayList<>();
            List<Integer> durations = new ArrayList<>();
            if (layout.frames().isEmpty()) {
                images.add(sized.apply(reader.read(0)));
                durations.add(0);
            } else {
                BufferedImage canvas = new BufferedImage(layout.canvasWidth(), layout.canvasHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = canvas.createGraphics();
                WebpLayout.Frame previous = null;
                for (int i = 0; i < layout.frames().size(); i++) {
                    if (previous != null && previous.disposeToBackground()) clear(g, previous);
                    WebpLayout.Frame f = layout.frames().get(i);
                    BufferedImage patch = reader.read(i);
                    if (f.noBlend()) clear(g, f);
                    g.setComposite(AlphaComposite.SrcOver);
                    g.drawImage(patch, f.x(), f.y(), null);
                    images.add(sized.apply(canvas));
                    // Like browsers: very short/zero durations play at 100 ms.
                    durations.add(f.durationMs() <= 10 ? 100 : f.durationMs());
                    previous = f;
                }
                g.dispose();
            }
            return new RawFrames(List.copyOf(images), List.copyOf(durations));
        }
    }

    private static void clear(Graphics2D g, WebpLayout.Frame f) {
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(f.x(), f.y(), f.width(), f.height());
    }


    private static Image toFx(BufferedImage img) {
        return SwingFXUtils.toFXImage(img, null);
    }

    /**
     * Shows {@code frames} in {@code view}, moving only while it's on screen and fits {@link AnimationBudget}. Frames
     * read from a file ({@link Frames#source}) are let go while it doesn't move (scrolled away, hidden, past the budget),
     * keeping the picture it shows, and read again (the cache, else the disk) when it comes back: a sticker set kept
     * every tile's frames, still or not, and ran a 1 GB heap out.
     */
    public static void play(ImageView view, Frames frames) {
        play(view, frames, AnimationBudget.SHARED);
    }

    /** {@link #play} in a viewer, with the viewers' own budget ({@link #decodeForViewer}'s frames are bigger). */
    static void playInViewer(ImageView view, Frames frames) {
        play(view, frames, AnimationBudget.VIEWERS);
    }

    private static void play(ImageView view, Frames frames, AnimationBudget budget) {
        // A view that gets a new animation (cell reused, thumbnail then original) stops the previous one.
        if (view.getProperties().remove(TIMELINE) instanceof Playing old) old.end();
        view.setImage(frames.images().get(0));
        if (!frames.animated() || Theme.reduceMotion()) return;
        view.getProperties().put(TIMELINE, Playing.start(view, frames, budget));
    }

    /** Whether {@code view} holds an animation's frames now (moving, or one that can't be read again). */
    static boolean holdsFrames(ImageView view) {
        return view.getProperties().get(TIMELINE) instanceof Playing p && p.holds();
    }

    /** Whether {@code view}'s animation is moving now. */
    static boolean moving(ImageView view) {
        return view.getProperties().get(TIMELINE) instanceof Playing p && p.moving();
    }
}
