package app.unichat.ui.media;

import app.unichat.codec.VideoTranscoder;
import javafx.application.Platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/**
 * A copy of a video that JavaFX's players couldn't play, made by ffmpeg ({@link VideoTranscoder#toPlayable}) on a
 * thread of its own and answered on the FX thread: what a codec JavaFX can't read needs, and what's left when its
 * players kept failing a clip it can (Windows). The viewer and the chat's clips both come here; not on the thread that
 * reads what a file is ({@code WebmStickers.WORKER}), or opening a video would wait for every copy being made.
 */
final class PlayableCopy {
    /** What makes the copy: blocking, as long as the video takes. */
    @FunctionalInterface
    interface Converter {
        Path convert(Path video, DoubleConsumer installProgress) throws IOException, InterruptedException;
    }

    /** ffmpeg's, the one the app uses. */
    static final Converter FFMPEG = VideoTranscoder::toPlayable;

    private static volatile Converter converter = FFMPEG;

    /** Who's waiting for the copy: each its own thread, so a long video in the viewer holds up no clip in the chat. */
    static final class For {
        static final For VIEWER = new For("viewer");
        static final For CHAT = new For("chat");

        private final ExecutorService copying;

        private For(String who) {
            copying = Executors.newSingleThreadExecutor(app.unichat.support.Threads.daemon("video-copy-" + who));
        }
    }

    private PlayableCopy() {}

    /** What's on {@code who}'s thread done, a copy cancelled too (tests). */
    static void settled(For who) throws InterruptedException, java.util.concurrent.ExecutionException {
        var _ = who.copying.submit(() -> { }).get(); // the test waits for what was asked before (JUnit's limit)
    }

    /** Copies are made by {@code by} from now on (tests; {@link #FFMPEG} puts it back). */
    static void convertingWith(Converter by) { converter = by; }

    /**
     * {@code video}'s copy goes to {@code done}; ffmpeg's install, when it's being downloaded, to {@code installing}
     * (0 to 1). Failing however it fails (a converter's bug too: nothing may wait for good), it's said in the log
     * ({@code where}, {@code next} what comes of it) and {@code failed} runs. All three on the FX thread. Cancelling
     * what this returns stops ffmpeg (whoever let go of the video meanwhile), and nothing runs then, nor is logged.
     */
    static Future<?> make(For who, String where, Path video, DoubleConsumer installing, Consumer<Path> done, String next, Runnable failed) {
        long since = System.nanoTime();
        Converter by = converter;
        return who.copying.submit(() -> {
            try {
                Path copy = by.convert(video, d -> Platform.runLater(() -> installing.accept(d)));
                Platform.runLater(() -> done.accept(copy));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // cancelled: whoever asked let go of it
            } catch (IOException | RuntimeException e) {
                if (Thread.currentThread().isInterrupted()) return; // cancelled mid-way (ClosedByInterruptException): no failure
                MediaLog.failed(where, "not converted (" + e.getClass().getSimpleName() + ")", video, since, next);
                Platform.runLater(failed);
            }
        });
    }
}
