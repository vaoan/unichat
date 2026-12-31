package app.unichat;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;

import java.io.PrintStream;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * Every test (registered for all, `META-INF/services`): one that reached its time limit prints every thread first, what
 * each waits on, then fails as it would. The limit runs each test on a thread of its own
 * ({@code junit-platform.properties}), so one stuck where an interrupt can't reach is still there to be seen, and the
 * run goes on: on the person's PC a cloud test was still running after 9 minutes with nothing said (2026-12-31).
 */
public final class TimeoutDump implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {
    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw dumped(context, thrown, System.err);
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw dumped(context, thrown, System.err);
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw dumped(context, thrown, System.err);
    }

    @Override
    public void handleBeforeAllMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw dumped(context, thrown, System.err);
    }

    @Override
    public void handleAfterAllMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw dumped(context, thrown, System.err);
    }

    /** {@code thrown}, after every thread was printed to {@code out} when it's the time limit's. */
    static Throwable dumped(ExtensionContext context, Throwable thrown, PrintStream out) {
        // the limit's own: a TimeoutException, or assertTimeoutPreemptively's failure ("... timed out after 3 minutes")
        if (!(thrown instanceof TimeoutException) && !String.valueOf(thrown.getMessage()).contains("timed out after")) return thrown;
        StringBuilder b = new StringBuilder("Out of time: ").append(context.getDisplayName()).append(" (").append(thrown.getMessage())
                .append("). Every thread:\n");
        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            b.append('"').append(t.getKey().getName()).append("\" ").append(t.getKey().getState()).append('\n');
            for (StackTraceElement e : t.getValue()) b.append("    at ").append(e).append('\n');
        }
        out.print(b);
        out.flush();
        return thrown;
    }
}
