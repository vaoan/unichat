package app.unichat.codec;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A WebP's RIFF container as its headers say: the canvas and, when animated, each frame's place (ANMF chunks). Read
 * before anything is decoded, so what a stranger's file declares is checked first. Pure but for reading the file.
 *
 * @param canvasWidth  the canvas's width (0 for a still WebP without VP8X)
 * @param canvasHeight the canvas's height
 * @param frames       the frames, empty for a still WebP
 */
public record WebpLayout(int canvasWidth, int canvasHeight, List<Frame> frames) {
    /** One ANMF chunk: where its patch goes, how long it stays, and how it's drawn over the last. */
    public record Frame(int x, int y, int width, int height, int durationMs, boolean noBlend, boolean disposeToBackground) {}

    /** Reads the RIFF chunk list. Pure function of the bytes. */
    public static WebpLayout parse(byte[] d) {
        int canvasW = 0;
        int canvasH = 0;
        List<Frame> frames = new ArrayList<>();
        int i = 12;
        while (i + 8 <= d.length) {
            String type = new String(d, i, 4, StandardCharsets.US_ASCII);
            int size = ByteBuffer.wrap(d, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            int p = i + 8;
            if (type.equals("VP8X") && p + 10 <= d.length) {
                canvasW = u24(d, p + 4) + 1;
                canvasH = u24(d, p + 7) + 1;
            } else if (type.equals("ANMF") && p + 16 <= d.length) {
                int flags = d[p + 15] & 0xFF;
                frames.add(new Frame(u24(d, p) * 2, u24(d, p + 3) * 2, u24(d, p + 6) + 1, u24(d, p + 9) + 1,
                        u24(d, p + 12), (flags & 0x02) != 0, (flags & 0x01) != 0));
            }
            if (size < 0) break;
            i = p + size + (size & 1);
        }
        return new WebpLayout(canvasW, canvasH, List.copyOf(frames));
    }

    /** Width and height from a WebP's first chunk (VP8X, VP8 or VP8L), or null if it isn't one. */
    public static int @Nullable [] size(Path file) throws IOException {
        byte[] d;
        try (InputStream in = Files.newInputStream(file)) {
            d = in.readNBytes(30);
        }
        if (d.length < 30 || d[0] != 'R' || d[1] != 'I' || d[8] != 'W' || d[9] != 'E') return null;
        String chunk = new String(d, 12, 4, StandardCharsets.US_ASCII);
        return switch (chunk) {
            case "VP8X" -> new int[]{1 + u24(d, 24), 1 + u24(d, 27)};
            case "VP8 " -> new int[]{((d[26] & 0xFF) | (d[27] & 0xFF) << 8) & 0x3FFF, ((d[28] & 0xFF) | (d[29] & 0xFF) << 8) & 0x3FFF};
            case "VP8L" -> new int[]{1 + (((d[22] & 0x3F) << 8) | (d[21] & 0xFF)),
                    1 + (((d[24] & 0x0F) << 10) | ((d[23] & 0xFF) << 2) | ((d[22] & 0xC0) >> 6))};
            default -> null;
        };
    }

    /** The animation flag of a VP8X header. */
    public static boolean animated(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] d = in.readNBytes(21);
            return d.length == 21 && d[12] == 'V' && d[15] == 'X' && (d[20] & 0x02) != 0;
        }
    }

    private static int u24(byte[] d, int p) {
        return (d[p] & 0xFF) | (d[p + 1] & 0xFF) << 8 | (d[p + 2] & 0xFF) << 16;
    }
}
