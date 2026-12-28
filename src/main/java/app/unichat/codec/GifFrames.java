package app.unichat.codec;

import app.unichat.support.I18n;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The frames of an animated GIF as whole pictures: GIF frames are patches drawn over the previous one (with a
 * position and a "disposal" rule), so each is composited onto the canvas before it's handed out.
 */
public final class GifFrames {
    /** {@code delayMs}: how long the frame stays on screen. */
    public record Frame(BufferedImage image, int delayMs) {}

    /**
     * Most pixels a GIF's canvas or one of its frames may declare: a few bytes of header can say 20000x20000 behind a
     * first frame of 8x8, and the canvas was made that big (1.6 GB) before anything was checked. No real GIF comes near.
     */
    static final long MAX_PIXELS = 4096L * 4096;
    /**
     * Most pixels all its frames may cover together, each drawn on the whole canvas and copied: 1000 frames of 1x1 on a
     * canvas of 4096x4096 were 64 GB of work from a file of a few KB. A long real GIF (480x270, 1000 frames) is half.
     */
    static final long MAX_TOTAL_PIXELS = 256L << 20;

    /** A GIF's canvas and frame count as its headers declare them, checked against the caps; nothing is decoded. */
    public record Declared(int width, int height, int frames) {}

    /** Browsers show frames that ask for 0–10 ms for 100 ms; so do we. */
    private static final int DEFAULT_DELAY_MS = 100;

    private GifFrames() {}

    public static List<Frame> read(Path gif) throws IOException {
        List<Frame> out = new ArrayList<>();
        read(gif, out::add);
        return out;
    }

    /** Frame count without decoding any frame. */
    public static int count(Path gif) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(gif.toFile())) {
            if (in == null) throw new IOException(I18n.t("gif.unreadable"));
            ImageReader r = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                r.setInput(in, false);
                return r.getNumImages(true);
            } finally {
                r.dispose();
            }
        }
    }

    /**
     * Hands each composited frame to {@code each} as soon as it's ready (a private copy), so a caller that scales
     * them down never holds every full-size frame at once.
     */
    public static void read(Path gif, java.util.function.Consumer<Frame> each) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(gif.toFile())) {
            if (in == null) throw new IOException(I18n.t("gif.unreadable"));
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) throw new IOException(I18n.t("gif.noReader"));
            ImageReader r = readers.next();
            try {
                r.setInput(in, false);
                Declared d = declared(r);
                int count = d.frames();
                int w = d.width();
                int h = d.height();
                BufferedImage first = r.read(0);
                BufferedImage canvas = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < count; i++) {
                    BufferedImage patch = i == 0 ? first : r.read(i);
                    Node meta = tree(r.getImageMetadata(i));
                    Node desc = child(meta, "ImageDescriptor");
                    Node gce = child(meta, "GraphicControlExtension");
                    int x = desc == null ? 0 : intAttr(desc, "imageLeftPosition", 0);
                    int y = desc == null ? 0 : intAttr(desc, "imageTopPosition", 0);
                    int delay = gce == null ? 0 : intAttr(gce, "delayTime", 0) * 10;
                    String disposal = gce == null ? "none" : attr(gce, "disposalMethod", "none");

                    BufferedImage before = "restoreToPrevious".equals(disposal) ? copy(canvas) : null;
                    Graphics2D g = canvas.createGraphics();
                    g.drawImage(patch, x, y, null);
                    g.dispose();
                    each.accept(new Frame(copy(canvas), delay <= 10 ? DEFAULT_DELAY_MS : delay));

                    if ("restoreToBackgroundColor".equals(disposal)) {
                        Graphics2D c = canvas.createGraphics();
                        c.setComposite(java.awt.AlphaComposite.Clear);
                        c.fillRect(x, y, patch.getWidth(), patch.getHeight());
                        c.dispose();
                    } else if (before != null) {
                        canvas = before;
                    }
                }
            } finally {
                r.dispose();
            }
        }
    }

    /** {@code gif}'s canvas and frames as declared, or an IOException when they pass the caps or it isn't a GIF. */
    public static Declared declared(Path gif) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(gif.toFile())) {
            if (in == null) throw new IOException(I18n.t("gif.unreadable"));
            ImageReader r = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                r.setInput(in, false);
                return declared(r);
            } finally {
                r.dispose();
            }
        }
    }

    /**
     * The canvas (the logical screen, else the first frame) and the frames, refused past {@link #MAX_PIXELS} for the
     * canvas, with a frame outside it, or past {@link #MAX_TOTAL_PIXELS} for all of them: before anything that big is made.
     */
    private static Declared declared(ImageReader r) throws IOException {
        int count = r.getNumImages(true);
        if (count <= 0) throw new IOException(I18n.t("gif.unreadable"));
        int w = 0;
        int h = 0;
        IIOMetadata stream = r.getStreamMetadata();
        Node screen = child(stream == null ? null : tree(stream), "LogicalScreenDescriptor");
        if (screen != null) {
            w = intAttr(screen, "logicalScreenWidth", 0);
            h = intAttr(screen, "logicalScreenHeight", 0);
        }
        for (int i = 0; i < count; i++) {
            Node d = child(tree(r.getImageMetadata(i)), "ImageDescriptor");
            int x = d == null ? 0 : intAttr(d, "imageLeftPosition", 0);
            int y = d == null ? 0 : intAttr(d, "imageTopPosition", 0);
            int fw = d == null ? 0 : intAttr(d, "imageWidth", 0);
            int fh = d == null ? 0 : intAttr(d, "imageHeight", 0);
            if (w <= 0 || h <= 0) { // no screen: the first frame's size is the canvas
                w = x + fw;
                h = y + fh;
            }
            if ((long) w * h > MAX_PIXELS || x + fw > w || y + fh > h) throw new IOException(I18n.t("gif.unreadable"));
        }
        if ((long) w * h * count > MAX_TOTAL_PIXELS) throw new IOException(I18n.t("gif.unreadable"));
        return new Declared(w, h, count);
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage c = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = c.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return c;
    }

    private static Node tree(IIOMetadata m) {
        return m.getAsTree(m.getNativeMetadataFormatName());
    }

    private static @Nullable Node child(@Nullable Node parent, String name) {
        if (parent == null) return null;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (name.equals(n.getNodeName())) return n;
        }
        return null;
    }

    private static String attr(Node n, String name, String fallback) {
        org.w3c.dom.NamedNodeMap all = n.getAttributes();
        Node a = all == null ? null : all.getNamedItem(name);
        return a == null ? fallback : a.getNodeValue();
    }

    private static int intAttr(Node n, String name, int fallback) {
        try {
            return Integer.parseInt(attr(n, name, Integer.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
