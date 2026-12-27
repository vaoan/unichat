package app.unichat.ui.timeline;

import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What this window reads of what was copied, for the core to decide (its rule: {@code service/compose/AttachingTest}). */
class PastingTest {
    @Test
    void aCopiedPictureGoesAsTheSamePixelsInAPng() throws Exception {
        WritableImage copied = new WritableImage(40, 30);
        copied.getPixelWriter().setColor(5, 7, Color.RED);
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(Pasting.png(copied)));
        assertEquals(40, read.getWidth());
        assertEquals(30, read.getHeight());
        assertEquals(0xFFFF0000, read.getRGB(5, 7), "the same pixels");
    }

    @Test
    void whatWasCopiedIsReadAsTheCoreAsks() {
        Pasting.Copied finder = new Pasting.Copied(List.of(java.nio.file.Path.of("a.pdf").toFile()), "a.pdf", new WritableImage(8, 8));
        assertTrue(finder.hasFiles() && finder.hasText() && finder.hasImage());
        Pasting.Copied nothing = new Pasting.Copied(List.of(), "", null);
        assertFalse(nothing.hasFiles() || nothing.hasText() || nothing.hasImage(), "an empty text is no text");
    }
}
