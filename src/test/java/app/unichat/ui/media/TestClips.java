package app.unichat.ui.media;

import app.unichat.service.MediaSource;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import app.unichat.ui.FxWait;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import javafx.util.Duration;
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

    /** An ffmpeg, or the test skipped: CI's Windows has none, and there it's the app's own pinned build, downloaded as the person's is ({@code -Dunichat.downloadTools}). */
    static Path ffmpeg() throws IOException, InterruptedException {
        return app.unichat.Present.orSkip(Boolean.getBoolean("unichat.downloadTools")
                ? app.unichat.codec.Ffmpeg.install(p -> { }) : app.unichat.codec.Ffmpeg.find(), "no ffmpeg");
    }

    /**
     * {@code file}, {@code seconds} of ffmpeg's test picture at 25 a second with a key frame every 2 s (JCodec's clips
     * make every frame one): a paused seek on macOS lands on the key frame before, up to 2 s back. Skipped with no ffmpeg.
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own ffmpeg with its own fixed arguments; nothing from outside")
    static Path sparseKeyFrames(Path file, int seconds) throws IOException, InterruptedException {
        Process make = new ProcessBuilder(ffmpeg().toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=160x120:r=25:d=" + seconds,
                "-c:v", "libx264", "-g", "50", "-keyint_min", "50", "-sc_threshold", "0", "-pix_fmt", "yuv420p", file.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(make.waitFor() == 0, "ffmpeg couldn't make the clip");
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
     * unheard now and then, and the test waited out JUnit's limit). One that {@link #finished} (the platform ending a
     * fresh player at once, Windows' bursts) still says PLAYING, and GStreamer (Windows, Linux) never pauses a finished
     * player: that's the platform failing the clip ({@link GoodClipsPlay.PlatformFailed}, the run goes again), never a
     * pause to wait for (it waited out JUnit's limit). Not the FX thread (the check runs on it).
     */
    static void pause(MediaPlayer p) {
        java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();
        FxWait.until("paused, or finished", () -> {
            if (finished(p)) {
                ended.set(true);
                return true;
            }
            if (p.getStatus() == MediaPlayer.Status.PLAYING) p.pause();
            return p.getStatus() == MediaPlayer.Status.PAUSED;
        });
        if (ended.get()) throw new GoodClipsPlay.PlatformFailed("it finished at once, before its pause was heard");
    }

    /**
     * Whether {@code p} finished and still says PLAYING, as JavaFX leaves one at its end: its time then is its end (its
     * stop time, or its length if shorter), however soon the platform ended it. FX thread.
     */
    static boolean finished(MediaPlayer p) {
        Duration stop = p.getStopTime();
        Duration length = p.getMedia().getDuration();
        if (!known(stop) || !known(length)) return false;
        Duration end = stop.lessThan(length) ? stop : length;
        return p.getStatus() == MediaPlayer.Status.PLAYING && !p.getCurrentTime().lessThan(end);
    }

    private static boolean known(@Nullable Duration d) {
        return d != null && !d.isUnknown() && !d.isIndefinite();
    }

    /** Whether {@code p} plays {@code file}. FX thread. */
    static boolean playing(@Nullable MediaPlayer p, Path file) {
        return p != null && p.getStatus() == MediaPlayer.Status.PLAYING && Path.of(URI.create(p.getMedia().getSource())).equals(file);
    }
}
