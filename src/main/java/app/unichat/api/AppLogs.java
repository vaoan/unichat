package app.unichat.api;

import java.time.Duration;

/** Unichat's own logs (never personal data): how long they're kept, and clearing them. */
@CoreOnly
public interface AppLogs {
    /** No logs: until the app sets the real one, and in tests. */
    AppLogs NONE = new AppLogs() {
        @Override public void deleteOlderThan(Duration age) { /* none */ }
        @Override public void clearAll() { /* none */ }
    };

    /** Deletes the logs older than {@code age} now; blocking. */
    void deleteOlderThan(Duration age);

    /** Deletes every log; blocking. */
    void clearAll();
}
