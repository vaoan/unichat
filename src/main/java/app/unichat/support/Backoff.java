package app.unichat.support;

import java.time.Duration;

/**
 * How long to wait before trying again what failed: {@code first} after the first failure, doubling at each one after,
 * never past {@code max}. The one formula of every retry (the sync, the server and the bridges, the cloud's uploads),
 * each with its own numbers.
 */
public final class Backoff {
    /** Doublings past this would only overflow: any {@code max} is reached long before. */
    private static final int MOST_DOUBLINGS = 30;

    private Backoff() {}

    /** The wait after {@code failures} failures in a row (the first is 1; less counts as 1). */
    public static Duration delay(Duration first, Duration max, int failures) {
        Duration wait = first.multipliedBy(1L << Math.clamp(failures - 1L, 0, MOST_DOUBLINGS)); // lesson-ok: backoff-by-hand (the one place)
        return wait.compareTo(max) > 0 ? max : wait;
    }
}
