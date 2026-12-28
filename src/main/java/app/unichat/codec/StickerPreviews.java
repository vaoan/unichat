package app.unichat.codec;

import app.unichat.support.Folders;
import app.unichat.support.ImageHeaders;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Node;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * A very small picture of what a sticker or GIF really is, so a favourite shows at once and is always known even before
 * (or without) its whole copy: a GIF of at most {@link #SIDE} px and {@link #MAX_FRAMES} frames when it moves, a PNG when
 * it doesn't, never over {@link #MAX_BYTES}. The file is a stranger's: what its headers declare is checked before
 * anything is decoded ({@link #MAX_CANVAS_PIXELS}, {@link #MAX_SOURCE_PIXELS}, {@link #MAX_SOURCE_FRAMES},
 * {@link #MAX_SOURCE_BYTES}), and it's read only by the decoders the window uses (GifFrames, libwebp's anim_dump,
 * ffmpeg for video stickers, rlottie for Lottie). Stateless; blocking.
 */
public final class StickerPreviews {
    /** The longest side of a preview, in pixels. */
    public static final int SIDE = 64;
    /** Most frames a preview keeps: an animation's are sampled evenly, each staying for the ones dropped after it. */
    public static final int MAX_FRAMES = 12;
    /** Most bytes a preview takes: past it, it keeps fewer frames. */
    public static final long MAX_BYTES = 64L << 10;
    /** Most bytes of a file a preview is made of. */
    static final long MAX_SOURCE_BYTES = 32L << 20;
    /** Most pixels one frame of the file may declare. */
    static final long MAX_CANVAS_PIXELS = 4096L * 4096;
    /** Most pixels all its frames together may declare (a sticker: 512x512 by 120 frames is under half). */
    static final long MAX_SOURCE_PIXELS = 64L << 20;
    /** Most frames it may declare. */
    static final int MAX_SOURCE_FRAMES = 1000;
    /** How long a frame stays when its file says nothing (or less than browsers allow). */
    private static final int DEFAULT_MS = 100;

    /** How many files were handed to a decoder: what declares too much never is. Only counted, for the tests to see. */
    static final java.util.concurrent.atomic.AtomicInteger DECODES = new java.util.concurrent.atomic.AtomicInteger();

    private StickerPreviews() {}

    /**
     * Writes {@code file}'s preview beside {@code out} as {@code out + ".gif"} (it moves) or {@code out + ".png"} (it
     * doesn't), whole or not at all, and says which; null when none can be made (broken, too big, unknown, the tool
     * missing). Never throws.
     */
    public static @Nullable Path make(Path file, Path out) {
        try {
            Frames frames = frames(file);
            if (frames == null || frames.images.isEmpty()) return null;
            byte[] moving = frames.images.size() > 1 ? fitGif(frames) : null;
            boolean gif = moving != null && moving.length <= MAX_BYTES;
            byte[] bytes = gif ? moving : png(frames.images.getFirst());
            Path to = out.resolveSibling(out.getFileName() + (gif ? ".gif" : ".png"));
            Path tmp = out.resolveSibling(out.getFileName() + ".download");
            Files.write(tmp, bytes);
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
            return to;
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** Frames at preview size and how long each stays, sampled to {@link #MAX_FRAMES}. */
    record Frames(List<BufferedImage> images, List<Integer> delaysMs) {}

    /** Keeps every n-th of {@code count} frames, made small, so at most {@link #MAX_FRAMES} remain; each stays for those dropped. */
    private static final class Sampler {
        private final int step;
        private final List<BufferedImage> images = new ArrayList<>();
        private final List<Integer> delays = new ArrayList<>();
        private int seen;

        Sampler(int count) {
            step = Math.max(1, (count + MAX_FRAMES - 1) / MAX_FRAMES);
        }

        void take(BufferedImage image, int delayMs) {
            int ms = delayMs <= 10 ? DEFAULT_MS : delayMs;
            if (seen++ % step == 0 && images.size() < MAX_FRAMES) {
                images.add(Scaled.fit(image, SIDE, SIDE));
                delays.add(ms);
            } else if (!delays.isEmpty()) {
                delays.set(delays.size() - 1, delays.getLast() + ms);
            }
        }

        Frames frames() {
            return new Frames(List.copyOf(images), List.copyOf(delays));
        }
    }

    private static @Nullable Frames frames(Path file) throws IOException, InterruptedException {
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_SOURCE_BYTES) return null;
        if (LottieStickers.isLottie(file)) return lottie(file);
        if (ImageHeaders.isVideo(file)) return video(file);
        String mime = ImageHeaders.pictureMime(file);
        if (mime == null) return null;
        if ("image/gif".equals(mime)) return gif(file);
        int[] wh = "image/webp".equals(mime) ? WebpLayout.size(file) : ImageHeaders.size(file);
        if (wh == null || wh[0] <= 0 || wh[1] <= 0 || (long) wh[0] * wh[1] > MAX_CANVAS_PIXELS) return null;
        return "image/webp".equals(mime) ? webp(file, (long) wh[0] * wh[1]) : still(file);
    }

    /** A GIF within {@link GifFrames}' own caps (its canvas is its header's, not its first frame's) and {@link #MAX_SOURCE_FRAMES}. */
    private static @Nullable Frames gif(Path file) throws IOException {
        int count = GifFrames.declared(file).frames();
        if (count > MAX_SOURCE_FRAMES) return null;
        Sampler s = new Sampler(count);
        DECODES.incrementAndGet();
        GifFrames.read(file, f -> s.take(f.image(), f.delayMs()));
        return s.frames();
    }

    private static @Nullable Frames webp(Path file, long canvas) throws IOException {
        WebpLayout layout = WebpLayout.parse(Files.readAllBytes(file));
        int count = layout.frames().size();
        if (count == 0) return still(file);
        if (!fits(count, canvas)) return null;
        DECODES.incrementAndGet();
        List<BufferedImage> all = AnimDump.frames(file, f -> Scaled.fit(f, SIDE, SIDE));
        if (all == null || all.isEmpty()) return still(file); // no libwebp here: its first frame, read in Java
        Sampler s = new Sampler(all.size());
        for (int i = 0; i < all.size(); i++) s.take(all.get(i), i < count ? layout.frames().get(i).durationMs() : DEFAULT_MS);
        return s.frames();
    }

    private static boolean fits(int count, long canvas) {
        return count <= MAX_SOURCE_FRAMES && canvas * count <= MAX_SOURCE_PIXELS;
    }

    private static @Nullable Frames still(Path file) throws IOException {
        DECODES.incrementAndGet();
        BufferedImage img = ImageIO.read(file.toFile());
        if (img == null) return null;
        return new Frames(List.of(Scaled.fit(img, SIDE, SIDE)), List.of(0));
    }

    /** A video sticker (WebM) or a GIF sent as an MP4: its frames from ffmpeg at preview size, spread over its length. */
    private static @Nullable Frames video(Path file) throws IOException, InterruptedException {
        AnimatedWebp.Probe probe = VideoFrames.probe(file);
        if (probe.width() <= 0 || probe.height() <= 0 || (long) probe.width() * probe.height() > MAX_CANVAS_PIXELS) return null;
        double fit = Math.min(1.0, (double) SIDE / Math.max(probe.width(), probe.height()));
        int w = Math.max(2, (int) Math.round(probe.width() * fit));
        int h = Math.max(2, (int) Math.round(probe.height() * fit));
        List<BufferedImage> images = new ArrayList<>();
        DECODES.incrementAndGet();
        int ms = VideoFrames.read(file, probe, w, h, MAX_FRAMES, rgba -> images.add(fromRgba(rgba, w, h)));
        Sampler s = new Sampler(images.size());
        for (BufferedImage i : images) s.take(i, ms);
        return s.frames();
    }

    private static BufferedImage fromRgba(byte[] rgba, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, w, h, VideoFrames.argb(rgba, w * h), 0, w);
        return img;
    }

    /** A Lottie sticker (Telegram's .tgs) as rlottie draws it, through an animated WebP made in a folder of its own. */
    private static @Nullable Frames lottie(Path file) throws IOException, InterruptedException {
        Path dir = temp();
        try {
            Path webp = LottieStickers.toWebp(file, dir.resolve("p.webp"), p -> { });
            int[] wh = WebpLayout.size(webp);
            return wh == null ? null : webp(webp, (long) wh[0] * wh[1]);
        } finally {
            Folders.deleteQuietly(dir);
        }
    }

    /** A folder of its own for a conversion's files, swept at the next start if Unichat stops in its middle. */
    static Path temp() throws IOException {
        return AnimDump.tempFolder();
    }

    /** The animation as a looping GIF within {@link #MAX_BYTES}: one frame in two dropped until it fits. */
    private static byte[] fitGif(Frames f) throws IOException {
        Frames now = f;
        byte[] bytes = gif(now);
        while (bytes.length > MAX_BYTES && now.images.size() > 2) {
            Sampler s = new Sampler(MAX_FRAMES * 2); // keeps one of two
            for (int i = 0; i < now.images.size(); i++) s.take(now.images.get(i), now.delaysMs.get(i));
            now = s.frames();
            bytes = gif(now);
        }
        return bytes;
    }

    static byte[] gif(Frames f) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < f.images.size(); i++) {
                BufferedImage img = f.images.get(i);
                IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), null);
                frameMetadata(meta, f.delaysMs.get(i), i == 0);
                writer.writeToSequence(new IIOImage(img, null, meta), null);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Each frame replaces the last whole (they're whole canvases), stays {@code ms}; the first says it loops for ever. */
    private static void frameMetadata(IIOMetadata meta, int ms, boolean first) throws IOException {
        String format = meta.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
        IIOMetadataNode gce = child(root, "GraphicControlExtension");
        gce.setAttribute("disposalMethod", "restoreToBackgroundColor");
        gce.setAttribute("delayTime", Integer.toString(Math.clamp(ms / 10, 2, 65_535))); // a GIF's most: 655 s
        if (first) {
            IIOMetadataNode apps = child(root, "ApplicationExtensions");
            IIOMetadataNode app = new IIOMetadataNode("ApplicationExtension");
            app.setAttribute("applicationID", "NETSCAPE");
            app.setAttribute("authenticationCode", "2.0");
            app.setUserObject(new byte[]{1, 0, 0});
            apps.appendChild(app);
        }
        meta.setFromTree(format, root);
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name)) return (IIOMetadataNode) n;
        }
        IIOMetadataNode made = new IIOMetadataNode(name);
        root.appendChild(made);
        return made;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", bytes)) throw new IOException("no PNG writer");
        return bytes.toByteArray();
    }
}
