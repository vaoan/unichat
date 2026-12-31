package app.unichat.ui.media;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Good clips for the players' tests: JCodec's H.264 MP4s, what WhatsApp's and Telegram's GIFs are. */
final class TestClips {
    private TestClips() {}

    /** {@code file}, {@code frames} frames of colour at 25 a second, {@code width} by {@code height}. */
    static Path mp4(Path file, int width, int height, int frames) throws IOException {
        var enc = org.jcodec.api.awt.AWTSequenceEncoder.createSequenceEncoder(file.toFile(), 25);
        for (int i = 0; i < frames; i++) {
            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = img.createGraphics();
            g.setColor(new Color(i * 5 % 256, 80, 160));
            g.fillRect(0, 0, width, height);
            g.dispose();
            enc.encodeImage(img);
        }
        enc.finish();
        return file;
    }
}
