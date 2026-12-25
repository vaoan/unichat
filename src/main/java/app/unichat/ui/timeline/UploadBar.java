package app.unichat.ui.timeline;

import app.unichat.api.Bars.TaskAction;
import app.unichat.api.Bars.TaskLine;
import app.unichat.ui.Icons;
import app.unichat.ui.TaskBar;
import app.unichat.ui.media.AnimatedImage;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * On top of the window while a batch of files goes up, like the audio bar: which file (a preview, or its icon), where
 * to (a link to the chat), how far, and a way to drop what's left; then how it went. What it says, and when it goes,
 * is the core's ({@code service/Tasks}).
 */
public final class UploadBar extends TaskBar {
    private static final int THUMB = LEAD;

    private final ImageView preview = new ImageView();
    private @Nullable Path shownFile;

    public UploadBar() {
        super("upload-bar");
        preview.setFitWidth(THUMB);
        preview.setFitHeight(THUMB);
        preview.setPreserveRatio(true);
    }

    /** A cross, its words as its tip. */
    @Override
    protected Button button(TaskAction a) {
        return Icons.iconButton(Icons.CLOSE, a.label(), null);
    }

    /** The picture itself when one goes up and Unichat can read it; otherwise the icon of what it is. */
    @Override
    protected void lead(TaskLine line) {
        Path f = line.picture();
        if (f != null && f.equals(shownFile)) return;
        shownFile = f;
        lead.getChildren().setAll(Icons.icon(icon(line.icon()), 22));
        if (f == null) return;
        var _ = CompletableFuture.supplyAsync(() -> {
            try {
                Image img = AnimatedImage.still(f, THUMB * 2, THUMB * 2);
                return img.isError() ? null : img;
            } catch (Exception e) {
                return null;
            }
        }, AnimatedImage.DECODER).thenAccept(img -> Platform.runLater(() -> {
            if (img == null || !f.equals(shownFile)) return;
            preview.setImage(img);
            lead.getChildren().setAll(preview);
        }));
    }
}
