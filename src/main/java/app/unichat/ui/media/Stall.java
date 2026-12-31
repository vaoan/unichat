package app.unichat.ui.media;

/**
 * Whether a player that says PLAYING has its time standing still: JavaFX's on Windows froze now and then on a good clip,
 * the picture still and the status PLAYING (a loop that never started over among them). Told its time at each check
 * ({@link MediaPlayers#STALL_CHECK}); a time it still had at {@link #CHECKS} checks after the one that first heard it
 * is a stall.
 */
final class Stall {
    /** Checks after the first with its time unchanged that make a stall: three seconds, more than any frame takes. */
    static final int CHECKS = 3;

    private double last = Double.NaN;
    private int still;

    /** Its time at a check, in ms: true at the {@link #CHECKS}-th check in a row after one at the same time. */
    boolean stillAt(double ms) {
        still = Double.compare(ms, last) == 0 ? still + 1 : 0;
        last = ms;
        return still == CHECKS;
    }

    /** It plays again (after a pause, say): nothing heard yet. */
    void reset() {
        last = Double.NaN;
        still = 0;
    }
}
