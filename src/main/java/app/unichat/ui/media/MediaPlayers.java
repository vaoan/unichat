package app.unichat.ui.media;

import javafx.animation.PauseTransition;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;

/** Makes a player for a file and says so when it can't play: a damaged file may report nothing and just never get ready. */
final class MediaPlayers {
    private static final Duration READY_WITHIN = Duration.seconds(5);

    /** Letting players go: never on the FX thread, which waited on a native player's end with every frame. */
    static final java.util.concurrent.ExecutorService LET_GO =
            java.util.concurrent.Executors.newSingleThreadExecutor(app.unichat.support.Threads.daemon("media-let-go"));

    private MediaPlayers() {}

    /** {@code p} is let go, off the FX thread: a native player's end can take its time (the sound device). */
    static void letGo(MediaPlayer p) {
        LET_GO.execute(p::dispose); // lesson-ok: player-dispose-on-fx, this is the thread it's for
    }

    /**
     * {@code heard} is told each status {@code p} reaches, but not its last: let go off the FX thread
     * ({@link #letGo}), a player says DISPOSED on that thread, where nothing on screen may be touched.
     */
    static void onStatus(MediaPlayer p, java.util.function.Consumer<MediaPlayer.Status> heard) {
        p.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, the one that filters it
            if (st != MediaPlayer.Status.DISPOSED) heard.accept(st);
        });
    }

    /** Returns the player, or null after calling {@code onFailure} (which may also run later, on the FX thread). */
    static @Nullable MediaPlayer open(Path file, Runnable onFailure) {
        Media media;
        MediaPlayer player;
        try {
            media = new Media(file.toUri().toString());
            player = new MediaPlayer(media);
        } catch (MediaException | IllegalArgumentException e) {
            onFailure.run();
            return null;
        }
        boolean[] told = {false};
        Runnable once = () -> {
            if (told[0]) return;
            told[0] = true;
            onFailure.run();
        };
        media.setOnError(once);
        player.setOnError(once);
        PauseTransition ready = new PauseTransition(READY_WITHIN);
        ready.setOnFinished(e -> {
            MediaPlayer.Status st = player.getStatus();
            // Null, not UNKNOWN, is what a damaged file leaves it at.
            if (st == null || st == MediaPlayer.Status.UNKNOWN) once.run();
        });
        ready.play();
        return player;
    }
}
