package app.unichat.ui.media;

import app.unichat.ui.FxWait;

import java.util.concurrent.Callable;

/** A wait that, never met, says what it saw last: what a test needs to tell a wrong value from a late one. */
final class Waits {
    private Waits() {}

    /** Until {@code condition}; at JUnit's limit, the failure says {@code seen} as it is then. */
    static void until(String what, Callable<Boolean> condition, Callable<String> seen) throws InterruptedException {
        try {
            FxWait.until(what, condition);
        } catch (AssertionError timedOut) {
            Thread.interrupted(); // so the window can still be asked what it shows
            String now;
            try {
                now = FxWait.fx(seen::call);
            } catch (Exception e) { // NOPMD: AvoidCatchingGenericException, what was seen is only said
                now = "(couldn't look: " + e + ")";
            }
            throw new AssertionError(timedOut.getMessage() + "; seen: " + now, timedOut);
        }
    }
}
