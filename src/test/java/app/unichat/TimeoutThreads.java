package app.unichat;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;

import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * A test that ran out of JUnit's time prints every thread's stack (registered for all, `META-INF/services`): "timed out
 * after 3 minutes" alone never said what held it (CI's Windows UI job: every wait on the UI thread to the limit). It runs
 * once the interrupted test has unwound, so the test's own thread shows this handler, not its wait (the timeout's
 * suppressed trace says that); the UI thread and the others show what they were doing. JUnit 5.10's own
 * {@code timeout.threaddump} does nothing.
 */
public final class TimeoutThreads implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {
    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    /** {@code thrown}, given back as it was, once every thread's stack is on stderr if it's JUnit's timeout. */
    static Throwable said(String test, Throwable thrown) {
        if (thrown instanceof TimeoutException) System.err.println(dump(test));
        return thrown;
    }

    /** Every live thread's name, state and stack, as text. */
    static String dump(String test) {
        StringBuilder out = new StringBuilder("TimeoutThreads: every thread as ").append(test).append(" ran out of time\n");
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            out.append('"').append(t.getName()).append("\" ").append(t.getState()).append('\n');
            for (StackTraceElement s : e.getValue()) out.append("\tat ").append(s).append('\n');
        }
        return out.toString();
    }
}
