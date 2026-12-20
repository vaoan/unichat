package app.unichat.service;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangesTest {
    /**
     * A wait on a task being done ends once it is, whenever it looks: a change said inside the task comes before its
     * future is done, and a wait that looked between the two never woke (SupervisorTest hung on CI's Linux).
     */
    @Test
    void aWaitOnATaskEndsOnceItIsDone() throws Exception {
        Changes changes = new Changes();
        CompletableFuture<Void> task = changes.whenDone(new CompletableFuture<>());
        CompletableFuture<Void> waited = CompletableFuture.runAsync(() -> {
            try {
                changes.until(task::isDone);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        changes.changed(); // what the task said before it was done: the wait looks, and waits again
        task.complete(null);
        waited.get();
        assertTrue(task.isDone());
    }
}
