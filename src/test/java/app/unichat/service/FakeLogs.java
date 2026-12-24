package app.unichat.service;

import app.unichat.api.AppLogs;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/** Logs that write down what's asked of them; clearing says it began and waits for {@link #letClear}. */
public final class FakeLogs implements AppLogs {
    private final List<Duration> deleted = new CopyOnWriteArrayList<>();
    private final CompletableFuture<Void> clearing = new CompletableFuture<>();
    private final CompletableFuture<Void> cleared = new CompletableFuture<>();

    /** The ages deleted, in order. */
    public List<Duration> deleted() { return List.copyOf(deleted); }

    /** Done once clearing began. */
    public CompletableFuture<Void> clearing() { return clearing; }

    /** Lets clearing end. */
    public void letClear() { cleared.complete(null); }

    @Override public void deleteOlderThan(Duration age) { deleted.add(age); }

    @Override public void clearAll() {
        clearing.complete(null);
        cleared.join(); // lesson-ok: test-future-join, the core's thread waits for the test to let it end
    }
}
