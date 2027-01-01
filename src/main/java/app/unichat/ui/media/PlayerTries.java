package app.unichat.ui.media;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.nio.file.Path;

/**
 * A video's players: when one fails, ends far too early or stalls ({@link MediaPlayers#endsEarlyOrStalls}), a fresh one
 * is made a moment later, the wait doubling each time, up to {@link #TRIES} players; then the fallback (a copy ffmpeg
 * made, a file chip, the failure screen). Each failure is said in the log ({@link MediaLog}). JavaFX's player on Windows
 * fails about one good clip in ten, several in a row now and then (CI: one clip three times running), and plays the
 * same file the next time: a race in it, not the file. One more player wasn't enough, nor four within a second: its
 * failures come in bursts of seconds (CI, 2027-01-01: half of all fresh players, every one for several seconds), so
 * the tries are spread over about 8 s ({@link #waitAfter}), the video and the chat's tile saying "preparing the video…"
 * meanwhile.
 */
final class PlayerTries {
    /** Players made for one file before its fallback. */
    static final int TRIES = 6;
    /** The wait before the second player; each after it waits twice the one before: 7.75 s from the first to the last. */
    static final Duration FIRST_WAIT = Duration.millis(250);

    /** How a wait is waited: {@code then} runs on the FX thread once it's over. */
    @FunctionalInterface
    interface Waiter {
        void after(Duration wait, Runnable then);
    }

    /** The app's: a {@code PauseTransition}, never a sleep. */
    static final Waiter PAUSE = (wait, then) -> {
        PauseTransition pause = new PauseTransition(wait);
        pause.setOnFinished(e -> then.run());
        pause.play();
    };

    private static volatile Waiter waiter = PAUSE;
    /** Told why, each time no more players are made and the fallback comes (tests). */
    private static volatile java.util.function.Consumer<String> fallingBack = why -> { };

    private final String where;
    private final Path file;
    private final long since = System.nanoTime();
    private int failures;

    PlayerTries(String where, Path file) {
        this.where = where;
        this.file = file;
    }

    /** Waits are waited by {@code by} from now on (tests; {@link #PAUSE} puts it back). */
    static void waitingWith(Waiter by) { waiter = by; }

    /** {@code hook} is told why each time the fallback comes in place of a new player (tests). */
    static void whenFallingBack(java.util.function.Consumer<String> hook) { fallingBack = hook; }

    /**
     * The player failed because of {@code why}: {@code again} (a fresh player) runs after {@link #waitAfter} its
     * failures, or, at the last or when no player would play it ({@link #hopeless}), {@code fallBack} runs now, called
     * {@code fallback} in the log. Whoever let go meanwhile ignores its {@code again}. FX thread.
     */
    void failed(String why, String fallback, Runnable again, Runnable fallBack) {
        failures++;
        if (failures >= TRIES || hopeless(why)) {
            MediaLog.failed(where, why, file, since, fallback);
            fallingBack.accept(why);
            fallBack.run();
            return;
        }
        Duration wait = waitAfter(failures);
        MediaLog.failed(where, why, file, since, "trying a new player in " + Math.round(wait.toMillis()) + " ms");
        waiter.after(wait, again);
    }

    /**
     * A failure no other player of the same file gets past: JavaFX has no codec for it (HEVC, VP9…). Windows' race shows
     * as ERROR_MEDIA_INVALID, MEDIA_CORRUPTED, an unknown error, never ready, an early end or a stall instead.
     */
    static boolean hopeless(String why) {
        return "MEDIA_UNSUPPORTED".equals(why);
    }

    /** How long after its {@code failures}-th failure the next player is made: {@link #FIRST_WAIT}, doubled each time. */
    static Duration waitAfter(int failures) {
        return FIRST_WAIT.multiply((double) (1 << Math.max(0, failures - 1)));
    }
}
