package app.unichat.ui.media;

import app.unichat.service.MediaSource;
import app.unichat.ui.FxWait;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Good clips for the players' tests (JCodec's H.264 MP4s, what WhatsApp's and Telegram's GIFs are), and what plays them. */
final class TestClips { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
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

    /** A window showing a StackPane, for what's tested. */
    static Stage window() throws InterruptedException {
        return FxWait.fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(new StackPane(), 320, 240));
            s.show();
            return s;
        });
    }

    /** A chat's clip of {@code clip} in {@code stage} (from {@link #window}), {@code onFailure} in its place if it can't play. */
    static InlineVideo inline(Stage stage, Path clip, Supplier<Node> onFailure) throws InterruptedException {
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
        return FxWait.fx(() -> {
            InlineVideo v = new InlineVideo(source, "mxc://s/1", 160, 120, onFailure);
            ((StackPane) stage.getScene().getRoot()).getChildren().add(v);
            return v;
        });
    }

    /**
     * {@code p} paused: asked again while it still plays (Windows' player let a pause right after its PLAYING go
     * unheard now and then, and the test waited out JUnit's limit). Not the FX thread (the check runs on it).
     */
    static void pause(MediaPlayer p) {
        FxWait.until("paused", () -> {
            if (p.getStatus() == MediaPlayer.Status.PLAYING) p.pause();
            return p.getStatus() == MediaPlayer.Status.PAUSED;
        });
    }

    /** Whether {@code p} plays {@code file}. FX thread. */
    static boolean playing(@Nullable MediaPlayer p, Path file) {
        return p != null && p.getStatus() == MediaPlayer.Status.PLAYING && Path.of(URI.create(p.getMedia().getSource())).equals(file);
    }
}
