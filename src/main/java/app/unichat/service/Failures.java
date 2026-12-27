package app.unichat.service;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

/**
 * Runs each of several listeners whatever the ones before threw, and throws after: the first failure, with the others
 * it hid; an {@link Error} before any exception, so a caller catching exceptions never swallows it.
 */
final class Failures {
    private @Nullable RuntimeException exception;
    private @Nullable Error error;

    /** Runs {@code r}, keeping what it throws for {@link #rethrow}. */
    void run(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            if (exception == null) exception = e;
            else exception.addSuppressed(e);
        } catch (Error e) {
            if (error == null) error = e;
            else error.addSuppressed(e);
        }
    }

    /** Throws what was kept, if anything: the Error first, with the exceptions as suppressed. */
    @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_RUNTIMEEXCEPTION", justification = "what a listener threw is thrown again once every listener was told")
    void rethrow() {
        Error e = error;
        RuntimeException x = exception;
        if (e != null) {
            if (x != null) e.addSuppressed(x);
            throw e;
        }
        if (x != null) throw x;
    }
}
