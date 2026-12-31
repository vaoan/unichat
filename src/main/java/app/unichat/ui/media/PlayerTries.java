package app.unichat.ui.media;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.nio.file.Path;

/**
 * A video's players: when one fails, ends far too early or stalls ({@link MediaPlayers#endsEarlyOrStalls}), a fresh one
 * is made a moment later, the wait doubling each time, up to {@link #TRIES} players; then the fallback (a copy ffmpeg
 * made, a file chip, the failure screen). Each failure is said in the log ({@link MediaLog}). JavaFX's player on Windows
 * fails about one good clip in ten, several in a row now and then (CI: one clip three times running), and plays the
 * same file the next time: a race in it, not the file. One more player wasn't enough.
 */
final class PlayerTries {
    /** Players made for one file before its fallback. */
    static final int TRIES = 4;
    /** The wait before the second player; each after it waits twice the one before. */
    static final Duration FIRST_WAIT = Duration.millis(150);

    private final String where;
    private final Path file;
    private final long since = System.nanoTime();
    private int failures;

    PlayerTries(String where, Path file) {
        this.where = where;
        this.file = file;
    }

    /**
     * The player failed because of {@code why}: {@code again} (a fresh player) runs after {@link #waitAfter} its
     * failures, or, at the last, {@code fallBack} runs now, called {@code fallback} in the log. Whoever let go meanwhile
     * ignores its {@code again}. FX thread.
     */
    void failed(String why, String fallback, Runnable again, Runnable fallBack) {
        failures++;
        if (failures >= TRIES) {
            MediaLog.failed(where, why, file, since, fallback);
            fallBack.run();
            return;
        }
        Duration wait = waitAfter(failures);
        MediaLog.failed(where, why, file, since, "trying a new player in " + Math.round(wait.toMillis()) + " ms");
        PauseTransition pause = new PauseTransition(wait);
        pause.setOnFinished(e -> again.run());
        pause.play();
    }

    /** How long after its {@code failures}-th failure the next player is made: {@link #FIRST_WAIT}, doubled each time. */
    static Duration waitAfter(int failures) {
        return FIRST_WAIT.multiply((double) (1 << Math.max(0, failures - 1)));
    }
}
