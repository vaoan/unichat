package app.unichat.codec;

import app.unichat.Present;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A favourite's very small picture of what it really is: moving when it moves, small whatever it's made of, none of a bad file. */
class StickerPreviewsTest {
    @TempDir Path dir;

    /** A GIF of {@code frames} frames {@code side} px, a square moving across (or noise, which squeezes badly). */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "PREDICTABLE_RANDOM", justification = "seeded test pictures, the same on every run on purpose; nothing secret")
    private Path gif(String name, int frames, int side, boolean noise) throws IOException {
        Random r = new Random(7);
        List<BufferedImage> images = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        for (int i = 0; i < frames; i++) {
            BufferedImage img = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
            if (noise) {
                for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) img.setRGB(x, y, 0xFF000000 | r.nextInt(0xFFFFFF));
            } else {
                Graphics2D g = img.createGraphics();
                g.setColor(Color.RED);
                g.fillRect(i * side / frames, side / 4, side / 4, side / 4);
                g.dispose();
            }
            images.add(img);
            delays.add(40);
        }
        return Files.write(dir.resolve(name), StickerPreviews.gif(new StickerPreviews.Frames(images, delays)));
    }

    private static int[] sizeOf(Path p) throws IOException {
        BufferedImage img = ImageIO.read(p.toFile());
        return new int[]{img.getWidth(), img.getHeight()};
    }

    @Test
    void anAnimatedStickersPreviewMovesTooAndIsSmall() throws Exception {
        Path made = StickerPreviews.make(gif("a.gif", 40, 300, false), dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".gif"), made.toString());
        int frames = GifFrames.count(made);
        assertTrue(frames > 1 && frames <= StickerPreviews.MAX_FRAMES, "frames: " + frames);
        int[] wh = sizeOf(made);
        assertTrue(wh[0] <= StickerPreviews.SIDE && wh[1] <= StickerPreviews.SIDE, wh[0] + "x" + wh[1]);
        int total = GifFrames.read(made).stream().mapToInt(GifFrames.Frame::delayMs).sum();
        assertEquals(40 * 40, total, 20, "as long as the sticker: each kept frame stays for those dropped");
        assertEquals(0, GifFrames.read(made).getFirst().image().getRGB(0, 0) >>> 24, "its transparency kept");
    }

    @Test
    void aStillStickersPreviewIsAStillPicture() throws Exception {
        BufferedImage img = new BufferedImage(512, 400, BufferedImage.TYPE_INT_ARGB);
        Path png = dir.resolve("s.png");
        ImageIO.write(img, "png", png.toFile());

        Path made = StickerPreviews.make(png, dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".png"), made.toString());
        assertEquals(64, sizeOf(made)[0]);
        assertEquals(50, sizeOf(made)[1]);
    }

    @Test
    void aStillWebpsPreviewIsAStillPicture() throws Exception {
        Path made = StickerPreviews.make(resource("/app/unichat/ui/still.webp", "s.webp"), dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".png"), made.toString());
    }

    @Test
    void anAnimatedWebpsPreviewMovesWithLibwebp() throws Exception {
        Path built = Path.of(System.getProperty("user.home"), "Library/Caches/unichat-build/anim_dump");
        if (System.getProperty("unichat.animDump") == null && Files.isExecutable(built)) System.setProperty("unichat.animDump", built.toString());
        Present.orSkip(AnimDump.find(), "no anim_dump");

        Path made = StickerPreviews.make(resource("/app/unichat/ui/anim.webp", "a.webp"), dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".gif"), made.toString());
        assertEquals(4, GifFrames.count(made));
    }

    @Test
    void aVideoStickersPreviewMoves() throws Exception {
        Path webm = webm();

        Path made = StickerPreviews.make(webm, dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".gif"), made.toString());
        int frames = GifFrames.count(made);
        assertTrue(frames > 1 && frames <= StickerPreviews.MAX_FRAMES, "frames: " + frames);
        assertTrue(sizeOf(made)[0] <= StickerPreviews.SIDE);
    }

    @Test
    void aPreviewNeverPassesItsSizeWhateverItsMadeOf() throws Exception {
        Path made = StickerPreviews.make(gif("noise.gif", 60, 256, true), dir.resolve("p"));

        assertNotNull(made);
        assertTrue(Files.size(made) <= StickerPreviews.MAX_BYTES, "bytes: " + Files.size(made));
        assertTrue(made.toString().endsWith(".gif"), "still moving, with fewer frames: " + made);
        int frames = GifFrames.count(made);
        assertTrue(frames > 1 && frames < StickerPreviews.MAX_FRAMES, "frames dropped to fit: " + frames);
        assertEquals(60 * 40, GifFrames.read(made).stream().mapToInt(GifFrames.Frame::delayMs).sum(), 30, "as long as before");
    }

    @Test
    void aBrokenFileHasNoPreviewAndNothingIsLeft() throws Exception {
        Path broken = Files.write(dir.resolve("b.gif"), "GIF89a garbage that is not a picture".getBytes(UTF_8));
        Path cut = dir.resolve("cut.gif");
        byte[] whole = Files.readAllBytes(gif("w.gif", 10, 128, false));
        Files.write(cut, java.util.Arrays.copyOf(whole, whole.length / 3));
        Path empty = Files.write(dir.resolve("e.webp"), new byte[0]);
        Path text = Files.write(dir.resolve("t.png"), "hello".getBytes(UTF_8));

        for (Path f : List.of(broken, empty, text)) assertNull(StickerPreviews.make(f, dir.resolve("p")), f.toString());
        var _ = StickerPreviews.make(cut, dir.resolve("q")); // what a cut GIF still holds, or nothing: never a throw
        try (var left = Files.list(dir)) {
            assertTrue(left.noneMatch(p -> p.toString().endsWith(".download")), "no half-written preview");
        }
    }

    @Test
    void aFileThatDeclaresAHugeSizeIsNeverDecoded() throws Exception {
        // A GIF header saying 30000x30000 in a few bytes, and a WebP saying 300 frames of 8000x8000.
        byte[] huge = {'G', 'I', 'F', '8', '9', 'a', (byte) 0x30, (byte) 0x75, (byte) 0x30, (byte) 0x75, 0, 0, 0, ';'};
        Path gif = Files.write(dir.resolve("huge.gif"), huge);
        Path webp = animatedWebp(8000, 8000, 300);
        Path tall = animatedWebp(512, 512, 2000);

        int before = StickerPreviews.DECODES.get();

        assertNull(StickerPreviews.make(gif, dir.resolve("p")));
        assertNull(StickerPreviews.make(webp, dir.resolve("p")));
        assertNull(StickerPreviews.make(tall, dir.resolve("p")), "too many frames");
        assertEquals(before, StickerPreviews.DECODES.get(), "none was handed to a decoder");
    }

    private Path resource(String name, String as) throws IOException {
        try (InputStream in = StickerPreviewsTest.class.getResourceAsStream(name)) {
            return Files.write(dir.resolve(as), in.readAllBytes());
        }
    }

    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs the ffmpeg found here with its own fixed arguments and a file in its temp folder; nothing from outside")
    private Path webm() throws IOException, InterruptedException {
        Path ffmpeg = Present.orSkip(Ffmpeg.find(), "no ffmpeg");
        Path webm = dir.resolve("s.webm");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i",
                "testsrc=s=256x256:d=2:r=30,format=yuva420p", "-c:v", "libvpx-vp9", "-pix_fmt", "yuva420p",
                webm.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make a WebM");
        return webm;
    }

    private Path animatedWebp(int w, int h, int frames) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes(UTF_8));
        out.writeBytes(new byte[4]);
        out.writeBytes("WEBPVP8X".getBytes(UTF_8));
        out.writeBytes(new byte[] {10, 0, 0, 0, 0x02, 0, 0, 0});
        int a = w - 1;
        int b = h - 1;
        out.writeBytes(new byte[] {(byte) a, (byte) (a >> 8), (byte) (a >> 16), (byte) b, (byte) (b >> 8), (byte) (b >> 16)});
        for (int i = 0; i < frames; i++) {
            out.writeBytes("ANMF".getBytes(UTF_8));
            out.writeBytes(new byte[] {16, 0, 0, 0});
            out.writeBytes(new byte[] {0, 0, 0, 0, 0, 0, (byte) a, (byte) (a >> 8), (byte) (a >> 16), (byte) b, (byte) (b >> 8),
                (byte) (b >> 16), 100, 0, 0, 0});
        }
        return Files.write(dir.resolve("anim" + w + "x" + frames + ".webp"), out.toByteArray());
    }

    /** What a conversion leaves in the temp folder when Unichat stops in its middle (a restart for memory) is swept at the next start. */
    @Test
    void aConversionsFolderIsOneTheNextStartSweeps() throws Exception {
        Path folder = StickerPreviews.temp();
        Files.createDirectories(folder.resolve("p.webp.frames.part"));
        AnimDump.sweep(Present.of(folder.getParent()), System.currentTimeMillis() + 2 * AnimDump.LEFT_MS);
        assertTrue(Files.notExists(folder), folder.toString());
    }

    /** A GIF's canvas is what its header says, not its first frame: 1000 frames of 1x1 on 4096x4096 are never read. */
    @Test
    void aLongGifOnABigCanvasHasNoPreviewAndIsNeverRead() throws Exception {
        List<BufferedImage> frames = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            frames.add(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
            delays.add(20);
        }
        byte[] gif = StickerPreviews.gif(new StickerPreviews.Frames(frames, delays));
        gif[6] = 0x00;
        gif[7] = 0x10;
        gif[8] = 0x00;
        gif[9] = 0x10;
        Path f = Files.write(dir.resolve("long.gif"), gif);
        int before = StickerPreviews.DECODES.get();
        assertNull(StickerPreviews.make(f, dir.resolve("p")));
        assertEquals(before, StickerPreviews.DECODES.get(), "never handed to a decoder");
    }

    /** A frame may say it stays hours (a WebP's 24 bits of milliseconds): the GIF says the most it can, never fails. */
    @Test
    void aFrameThatStaysVeryLongStillMakesAGif() throws Exception {
        List<BufferedImage> two = List.of(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB));
        Path f = Files.write(dir.resolve("long.gif"), StickerPreviews.gif(new StickerPreviews.Frames(two, List.of(1_000_000, 100))));
        assertEquals(2, GifFrames.count(f));
    }

    /** A file past the bytes a preview is made of is never read, whatever it starts like. */
    @Test
    void aFileOverTheSourceCapIsNeverRead() throws Exception {
        Path big = dir.resolve("big.gif");
        try (var f = new java.io.RandomAccessFile(big.toFile(), "rw")) {
            f.write(Files.readAllBytes(gif("small.gif", 2, 16, false)));
            f.setLength(StickerPreviews.MAX_SOURCE_BYTES + 1); // sparse: nothing written past the GIF
        }
        int before = StickerPreviews.DECODES.get();
        assertNull(StickerPreviews.make(big, dir.resolve("p")));
        assertEquals(before, StickerPreviews.DECODES.get());
    }

    /** Telegram's animated stickers (Lottie) get a moving preview too, through rlottie. */
    @Test
    void aLottieStickersPreviewMoves() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(LottieStickersTest.tool() != null, "no lottieconverter");
        org.junit.jupiter.api.Assumptions.assumeTrue(AnimatedWebp.img2webp() != null, "no img2webp");
        Path built = Path.of(System.getProperty("user.home"), "Library/Caches/unichat-build/anim_dump");
        if (System.getProperty("unichat.animDump") == null && Files.isExecutable(built)) System.setProperty("unichat.animDump", built.toString());
        Present.orSkip(AnimDump.find(), "no anim_dump");

        Path made = StickerPreviews.make(LottieStickersTest.tgs(dir, LottieStickersTest.json()), dir.resolve("p"));

        assertNotNull(made);
        assertTrue(made.toString().endsWith(".gif"), made.toString());
        assertTrue(GifFrames.count(made) > 1);
    }
}
