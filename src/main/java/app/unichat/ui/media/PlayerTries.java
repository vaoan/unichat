package app.unichat.ui.media;

import java.nio.file.Path;

/**
 * A video's players: when one fails or ends far too early ({@link MediaPlayers#endsEarly}), one more is made before the
 * fallback (a file chip, the failure screen), each failure logged ({@link MediaLog}). JavaFX's player on Windows failed
 * about half the time on the same MP4 that played the next time: a race in it, not the file.
 */
final class PlayerTries {
    /** Players made for one file before giving up. */
    static final int TRIES = 2;

    private final String where;
    private final Path file;
    private final long since = System.nanoTime();
    private int failures;

    PlayerTries(String where, Path file) {
        this.where = where;
        this.file = file;
    }

    /** The player failed because of {@code why}: true when another may be made, said in the log either way. */
    boolean failed(String why, String fallback) {
        failures++;
        boolean again = failures < TRIES;
        MediaLog.failed(where, why, file, since, again ? "trying a new player" : fallback);
        return again;
    }
}
