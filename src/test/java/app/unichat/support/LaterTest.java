package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The core's real timer runs what it's given on its own thread, and a job that fails doesn't stop the next. */
class LaterTest {
    @Test
    void theRealTimerRunsItsJobsAndOneFailingStopsNoOther() throws InterruptedException, ExecutionException {
        Later.REAL.after(0, () -> {
            throw new IllegalStateException("on purpose");
        });
        CompletableFuture<String> ran = new CompletableFuture<>();
        Later.REAL.after(0, () -> ran.complete(Thread.currentThread().getName()));
        assertEquals("core-later", ran.get());
    }
}
