package app.unichat.codec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A GIF's frames are drawn on a canvas as big as its header says (its "logical screen"), which a stranger's few bytes can
 * make 20000x20000 behind a first frame of 8x8: 1.6 GB before anything was checked (the preview maker's security
 * review). What the header and each frame declare is checked before anything is made that big.
 */
class GifFramesTest {
    @TempDir Path dir;

    private static byte[] smallGif() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "gif", out);
        return out.toByteArray();
    }

    @Test
    void aGifWhoseScreenIsHugeIsRefusedBeforeItsCanvasIsMade() throws Exception {
        byte[] gif = smallGif();
        gif[6] = 0x20; // logical screen: 20000 x 20000 (little-endian 0x4E20)
        gif[7] = 0x4E;
        gif[8] = 0x20;
        gif[9] = 0x4E;
        Path f = Files.write(dir.resolve("huge.gif"), gif);
        List<GifFrames.Frame> got = new ArrayList<>();
        assertThrows(IOException.class, () -> GifFrames.read(f, got::add));
        assertEquals(List.of(), got);
    }

    @Test
    void anOrdinaryGifIsReadAsBefore() throws Exception {
        Path f = Files.write(dir.resolve("small.gif"), smallGif());
        assertEquals(1, GifFrames.read(f).size());
    }

    /**
     * A GIF of a few KB: a canvas of 4096x4096 with 1000 frames of 1x1. Each was drawn on the whole canvas and copied
     * (64 MB a frame, 64 GB in all) on the media thread with no end in sight (security review): refused at once.
     */
    @Test
    void aLongGifOnABigCanvasIsRefusedBeforeItsFramesAreDrawn() throws Exception {
        List<BufferedImage> frames = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            frames.add(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
            delays.add(20);
        }
        byte[] gif = StickerPreviews.gif(new StickerPreviews.Frames(frames, delays));
        gif[6] = 0x00; // logical screen: 4096 x 4096
        gif[7] = 0x10;
        gif[8] = 0x00;
        gif[9] = 0x10;
        Path f = Files.write(dir.resolve("long.gif"), gif);
        List<GifFrames.Frame> got = new ArrayList<>();
        assertThrows(IOException.class, () -> GifFrames.read(f, got::add));
        assertEquals(List.of(), got);
    }

    /** A frame outside the screen its header gives (a 1x1 screen, a frame of 64x64; 4096x4096 a thousand times in an attack): refused. */
    @Test
    void aGifWhoseFramesLieOutsideItsScreenIsRefused() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "gif", out);
        byte[] gif = out.toByteArray();
        gif[6] = 1; // logical screen: 1 x 1
        gif[7] = 0;
        gif[8] = 1;
        gif[9] = 0;
        Path f = Files.write(dir.resolve("outside.gif"), gif);
        assertThrows(IOException.class, () -> GifFrames.read(f, frame -> { }));
    }
}
