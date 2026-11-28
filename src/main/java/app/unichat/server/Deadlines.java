package app.unichat.server;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** When a wait is up: in real time in the app ({@link #inRealTime}), when the test says so in tests. */
@FunctionalInterface
interface Deadlines {
    /** Done once {@code wait} is over. */
    CompletableFuture<?> after(Duration wait);

    static CompletableFuture<?> inRealTime(Duration wait) {
        return CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(wait.toMillis(), TimeUnit.MILLISECONDS));
    }

    /** Waits until {@code done} or {@code bound} is over, whichever comes first; true when {@code done} came. */
    default boolean waitFor(CompletableFuture<?> done, Duration bound) throws InterruptedException {
        try {
            CompletableFuture.anyOf(done, after(bound)).get();
        } catch (ExecutionException e) {
            // ended badly is still ended
        }
        return done.isDone();
    }
}
