package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Pasting in the message box when it isn't text, as this window reads its clipboard: files copied in Finder or Explorer,
 * or a picture copied from a web page or an app (which only exists in the clipboard, so it goes as PNG bytes). What is
 * sent, and how, is the core's ({@link MessageBox#paste}).
 */
final class Pasting {
    /** What was copied: files, plain text and a picture, each possibly missing. */
    record Copied(List<File> files, @Nullable String text, @Nullable Image image) {
        static Copied from(Clipboard c) {
            return new Copied(c.hasFiles() ? c.getFiles() : List.of(), c.hasString() ? c.getString() : null,
                    c.hasImage() ? c.getImage() : null);
        }

        boolean hasFiles() { return !files.isEmpty(); }

        boolean hasText() { return text != null && !text.isEmpty(); }

        boolean hasImage() { return image != null && !image.isError(); }
    }

    private Pasting() {}

    /**
     * Sends what was copied, as the core says it goes: files as dropped, a picture as a photo. False when it's text, for
     * the box to paste.
     */
    static boolean send(MessageBox box, String chatId, Copied c) throws IOException {
        String what = box.paste(c.hasFiles(), c.hasText(), c.hasImage());
        if ("files".equals(what)) {
            var _ = box.attach(chatId, "file", c.files().stream().map(File::toPath).toList());
            return true;
        }
        Image image = c.image();
        if (!"image".equals(what) || image == null) return false;
        var _ = box.pasteImage(chatId, png(image));
        return true;
    }

    /** {@code image} as PNG bytes. */
    static byte[] png(Image image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", out)) throw new IOException("no PNG writer");
        return out.toByteArray();
    }

    /** The paths of {@code files}. */
    static List<Path> paths(List<File> files) {
        return files.stream().map(File::toPath).toList();
    }
}
